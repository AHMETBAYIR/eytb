package dev.eytb

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import java.util.concurrent.Executors

/**
 * Süreç ömürlü bağımlılık grafiği.
 *
 * `PlaybackService` sistem tarafından kurulduğu için ona kurucu argüman geçilemez;
 * servis içerik kaynağını `PlaybackRuntime` üzerinden okur. `Application.onCreate`
 * her süreçte, servisten **önce** çalışır, dolayısıyla kurulum sırası garantidir.
 *
 * ## Neden `ProcessLifecycleOwner`, `Activity` geri çağrıları değil
 *
 * **Ebeveyn modu**'nun yeniden kilitlenmesi "uygulama arka plana düştü mü" sorusuna
 * dayanır. `ProcessLifecycleOwner` **etkinliklerin** bileşimidir: arka planda çalan
 * oynatma servisi `ON_STOP`'u geciktirmez, dolayısıyla müzik devam ederken arayüz
 * ebeveyn modunda açık kalamaz (ticket-04 §4).
 *
 * Süreç öldürülürse buradaki hiçbir şey gerekmez: kilit durumu diske yazılmıyor,
 * doğuştan kilitli.
 *
 * ## Süre muhasebesi de buradan başlar
 *
 * [AppContainer] açılışta defteri ve saat çıpasını diskten kurar; önplan kenarları
 * ([ProcessLifecycleOwner]) sayımı başlatır. Arka planda çalan ses de sayıldığı için
 * `ON_STOP` sayımı **durdurmaz**: servis yaşıyorsa süreç yaşıyordur.
 *
 * ## Açılış artık **kapılı** (parite #15)
 *
 * Eskiden grafik `onCreate` içinde kuruluyordu, yani `ParentStore`'un prefs göçü
 * (`commit()`), `SqliteBudgetJournal.read()` (ilk açılışta `onUpgrade`), `SqliteDenialLog`
 * tablosunun tamamı, geçmiş hidratlaması ve indirme kütüphanesinin kurtarması **ana iş
 * parçacığında** koşuyordu — ANR riski ve düşen kare (denetim `persistence.md` #6,
 * `library.md` #1/#2).
 *
 * Şimdi grafik tek iş parçacıklı `eytb-startup` yürütücüsünde kuruluyor ve bitince main
 * thread'e **tek yayınla** geçiyor ([AppStartup]). Arayüz bu arada çiziliyor: [container]
 * `null` iken yükleme karesi var, sayı yok. Sıralama garantisi `StartupGate.kt` KDoc'unda.
 */
class EytbApplication : Application() {

    private val mainHandler = Handler(Looper.getMainLooper())

    /** Açılış kapısı: disk işi `eytb-startup`'ta, yayın main thread'de. */
    private val startup =
        AppStartup<AppContainer>(
            worker = Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "eytb-startup").apply { isDaemon = true }
            },
            deliver = mainHandler::post,
        )

    /**
     * Arayüzün gördüğü grafik. **Compose durumu**: geri yükleme bitince arayüz
     * kendiliğinden tazelenir, "bir saniye sonra düzelir" diye ikinci bir yol yok.
     *
     * `null` = [StartupState.Loading] (ya da düştü): okuyacak defter **yok**. Bütçe bu
     * durumda `0` değil **bilinmiyor** — ve `0` göstermek yeni bir bug olurdu.
     */
    var container: AppContainer? by mutableStateOf(null)
        private set

    /** Açılış geri yüklemesi düştüyse gerekçesi; arayüz bunu yazar (fail-closed). */
    var startupFailure: Throwable? by mutableStateOf(null)
        private set

    /**
     * Önplan bayrağı — kutu hazır olmadan gelen yaşam döngüsü kenarı **kaybolmaz**.
     *
     * `ProcessLifecycleOwner.ON_START` soğuk açılışta geri yüklemeden önce gelebilir; o an
     * `container` yoktur. Kenar yalnız burada tutulur ve geri yükleme bittiğinde oynatılır,
     * yoksa süpervizör hiç "önplan" görmez ve sayım başlamazdı.
     */
    @Volatile
    private var foregroundNow = false

    override fun onCreate() {
        super.onCreate()

        // **Debug'da StrictMode**: disk işinin gerçekten ana thread'den çıktığının ölçüsü.
        // Release'te bu nesnenin gövdesi boş (`app/src/release/.../DebugStrictMode.kt`).
        DebugStrictMode.enable()

        // Çökme kaydı (ticket 73 · 74) — `onCreate`'in **en başında**: geç yüklenirse süreç
        // açılışta çökerse hiç dosya olmaz. Hiçbir şey yüklemez, hiçbir şeye bağlanmaz;
        // yalnız varsayılan handler'ı sarar. Yazma diske senkron, tek seferlik (§8.5).
        CrashRecorder.install(this)

        val startedAtMs = android.os.SystemClock.uptimeMillis()

        startup.start(
            build = {
                // **`ApplicationExitInfo`** (ticket 75) — native çökme, ANR ve OOM kendi
                // handler'ımıza hiç uğramaz. Okuma **burada**: `eytb-startup` thread'i, yani
                // ana thread'de disk/`ActivityManager` yok. API < 30'da yol kapalı
                // (`ExitInfoPath`) — ne okuma ne uydurma var.
                Log.i(TAG, ExitInfoReader.importOnStartup(this))

                // **Ana thread'de disk yok**: göç, defter, denetim kaydı, geçmiş ve indirme
                // kütüphanesi bu tek iş parçacığında kurulur.
                val built = AppContainer(this)

                // **Tam indeks taraması** (ticket 29): açılışta arka planda bir geçiş ister.
                // Grafik kurulduktan sonra çağrılıyor: `init` içinden çağırmak `sweeper`
                // alanının `by lazy` temsilcisi henüz atanmamışken NPE veriyordu (cihazda
                // ölçüldü). Burada da çağrı IO'da: `sweeper` ilk erişimde Room dosyasını
                // açıyor, o da disk.
                built.startIndexOnLaunch()
                built
            },
            onState = { state ->
                when (state) {
                    is StartupState.Ready -> {
                        container = state.container
                        // Ölçü: "geri yükleme şu kadar sürdü" — cihaz kanıtı sayı ister.
                        Log.i(
                            TAG,
                            "açılış geri yüklemesi bitti: ${android.os.SystemClock.uptimeMillis() - startedAtMs} ms " +
                                "(disk işi eytb-startup thread'inde)",
                        )
                        // Geri yükleme bitmeden gelen önplan kenarı burada oynatılır.
                        if (foregroundNow) {
                            state.container.session.onProcessStart()
                            state.container.onForegroundChanged(true)
                        }
                        // **Günlük güncelleme denetimi** (2026-12-16): günde en fazla bir kez,
                        // arka plan iş parçacığında; yeni sürüm varsa EytbRoot popup gösterir.
                        state.container.startDailyUpdateCheck()
                        // Anonim kullanım sayacı (ADR-0041): günde en fazla bir kez, anahtar açıksa.
                        state.container.startUsagePing()
                    }
                    is StartupState.Failed -> {
                        startupFailure = state.error
                        Log.e(TAG, "açılış geri yüklemesi düştü", state.error)
                    }
                    StartupState.Loading -> Unit
                }
            },
        )

        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    foregroundNow = true
                    container?.session?.onProcessStart()
                    // Süre sayımı önplanda başlar; kilit kararı da bu kenarda tazelenir.
                    container?.onForegroundChanged(true)
                    // Yeni güne geçildiyse güncelleme denetimi (günde bir kez; saklanan güne bakar).
                    container?.startDailyUpdateCheck()
                    container?.startUsagePing()
                }

                override fun onStop(owner: LifecycleOwner) {
                    foregroundNow = false
                    container?.session?.onProcessStop()
                    container?.onForegroundChanged(false)
                    // Varsayılan: uygulamadan çıkılınca ses **durur**. Oynatıcıdaki "Arka
                    // planda oynat" düğmesi açıksa (ticket 84, ADR-0013: yalnız ses,
                    // oynatma başına) bu çağrı oynatmayı durdurmaz; süre bütçeye sayılmaya
                    // devam eder ve süpervizör arka planda da döner.
                    container?.stopPlaybackIfBackgroundDisallowed()
                }
            },
        )
    }

    private companion object {
        const val TAG = "EytbApp"
    }
}
