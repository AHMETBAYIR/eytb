package dev.eytb

import java.util.concurrent.Executor

/**
 * Açılışın durumu.
 *
 * **`Loading` değer taşımaz.** Tip düzeyinde taşımıyor: `StartupState<Nothing>`, yani
 * "yükleniyorken bütçeyi oku" diye bir kod yazılamaz — okunacak bir grafik yok.
 * Bu bilinçli: geri yükleme bitmeden defter boştur, boş defter "bugün 0 dakika kullandın"
 * değil "bilinmiyor" demektir. İkisini aynı ekranda göstermek, çocuğa yanlış sayı söylemek
 * olurdu (bütçe 0 görünüp bir saniye sonra 47'ye sıçrardı).
 */
internal sealed interface StartupState<out T> {
    /** Disk okuması sürüyor: arayüz **çizilebilir**, ama sayı gösteremez. */
    data object Loading : StartupState<Nothing>

    /** Geri yükleme bitti; [container] diske yazılmış ne varsa onu taşıyor. */
    data class Ready<T>(val container: T) : StartupState<T>

    /** Geri yükleme düştü. Arayüz bunu **söyler**; sessizce boş defterle devam etmez. */
    data class Failed(val error: Throwable) : StartupState<Nothing>
}

/**
 * **Açılış kapısı** — süreç ömürlü grafiğin ([T]) disk işlerinden sonra yayınlanması.
 *
 * ## Neden var
 *
 * `AppContainer` kurulurken disk okuyor: `ParentStore` göçü (senkron `commit()`),
 * `SqliteBudgetJournal.read()` (ilk açılışta `onUpgrade`), `SqliteDenialLog.load()` (bütün
 * denetim tablosu), `WatchStore.hydrate()` ve indirme kütüphanesinin kurtarması. Hepsi
 * `Application.onCreate` içinde, yani ana iş parçacığında çalışıyordu: denetim
 * `persistence.md` #6 ve `library.md` #1/#2'nin ortak kökü buydu.
 *
 * Çözüm "`runCatching {}` ile sarmala" ya da "ateşle-unut" değil: kutu **tek bir iş
 * parçacığında** kurulup, bittiğinde **tek bir yayınla** main thread'e geçiyor. Arada
 * arayüz yükleme karesi çiziyor — diski beklemiyor, kilitlenmiyor.
 *
 * ## Sıra garantisi
 *
 * 1. [start] yalnızca [Executor.execute] çağırır; kendisi **hiçbir disk işi yapmaz**, yani
 *    çağıran (main) thread'de disk okuması olmaz.
 * 2. `build` (bütün geri yükleme) yürütücüde **tek parça** koşar: göç → defter → denetim →
 *    geçmiş → indirme. Parçalara bölünmüş olsaydı, arada bir yayın yapılıp kısmen
 *    yüklenmiş bir grafik görülebilirdi.
 * 3. Yayın ([deliver], üretimde `Handler(Looper.getMainLooper())::post`) `build` bittikten
 *    **sonra** sıraya girer; durum `Ready`'ye orada geçer. Dolayısıyla `Ready` gördüğünde
 *    defter gerçekten doludur.
 * 4. Bütçe defteri **geri yükleme bittiğinde** aynı yayında uygulanıyor (`persister.restore`,
 *    `AppContainer.init`): yanlış bir ara durum hiçbir okuyucunun eline geçmiyor.
 *
 * ## Hata yolu
 *
 * `build` fırlatırsa durum [StartupState.Failed] olur ve arayüz gerekçeyi yazar. Sessiz
 * boş defterle devam etmek, "bugün hiç izlemedin" diyen bir uygulama olurdu — fail-closed.
 *
 * Neden `:app`'te ama Android tipi yok: bu dosya `Executor`/`Executor` dışında hiçbir şeye
 * bağlı değil, dolayısıyla emülatörsüz test ediliyor (`AppStartupTest`).
 */
internal class AppStartup<T : Any>(
    /** Geri yüklemenin koşacağı yürütücü. Üretimde tek iş parçacıklı `eytb-startup`. */
    private val worker: Executor,
    /** Yayın: üretimde `mainHandler::post`, testte doğrudan. */
    private val deliver: (Runnable) -> Unit,
) {

    @Volatile
    private var state: StartupState<T> = StartupState.Loading

    fun state(): StartupState<T> = state

    /**
     * Arayüzün okuyabileceği grafik; **geri yükleme bitmeden `null`**.
     *
     * `null` dönmesi "0 dakika" demek değil: bütçe çipinin `remainingMinutes = null` hâli
     * hiç çizilmiyor (`EytbChrome.EytbBudgetChip`), yani yanlış sayı gösterilmiyor.
     */
    fun value(): T? = (state as? StartupState.Ready<T>)?.container

    fun start(
        build: () -> T,
        onState: (StartupState<T>) -> Unit = {},
    ) {
        worker.execute {
            val outcome = runCatching(build)
            deliver {
                val next = outcome.fold(
                    onSuccess = { StartupState.Ready(it) },
                    onFailure = { StartupState.Failed(it) },
                )
                state = next
                onState(next)
            }
        }
    }
}
