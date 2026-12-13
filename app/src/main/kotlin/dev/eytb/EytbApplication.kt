package dev.eytb

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner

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
 */
class EytbApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)

        // **Tam indeks taraması** (ticket 29): açılışta arka planda bir geçiş ister.
        // Grafik kurulduktan sonra çağrılıyor: `init` içinden çağırmak `sweeper` alanının
        // `by lazy` temsilcisi henüz atanmamışken NPE veriyordu (cihazda ölçüldü).
        container.startIndexOnLaunch()

        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    container.session.onProcessStart()
                    // Süre sayımı önplanda başlar; kilit kararı da bu kenarda tazelenir.
                    container.onForegroundChanged(true)
                }

                override fun onStop(owner: LifecycleOwner) {
                    container.session.onProcessStop()
                    container.onForegroundChanged(false)
                    // Ürün kararı: uygulamadan çıkılınca ses **durur**. İleride "arka planda
                    // oynat" düğmesi gelince bu çağrı bayrağa bağlanır.
                    container.stopPlaybackIfBackgroundDisallowed()
                }
            },
        )
    }
}
