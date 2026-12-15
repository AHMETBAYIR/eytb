package dev.eytb.playback

import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `Playback.Connection.stopAndRelease` — **ana thread'i asla beklemez** (denetim P0, ANR).
 *
 * Sınanan değişmezler ([StopSequence] sözleşmesi):
 * - denetleyici henüz bağlanmamışsa (`onDispose` hızlı Geri / kilit ekranı / yavaş servis
 *   bağlanması) gövde **beklemeden döner**; dizi bağlanınca koşar, bağlantı hatalı biterse
 *   yalnız bırakılır,
 * - dizi sıralıdır: komut **bırakmadan önce** gönderilir, bırakma komutun future'ı bitince,
 * - istemci oynatıcıyı durdurmaz (`stop` olayı yok) — o, servisin hunisinin işi
 *   ([StopFunnelTest]); aksi hâlde her çıkışta ≤10 sn konum kaybı (P1).
 *
 * Eski gövdeyi JVM'de kurmak olanaksızdı (`MediaController` `final`): bu yüzden davranış
 * dikişe ([ControllerFuture]/[ControllerLink]) taşındı ve test üretimde koşan sınıfın aynısını
 * çağırıyor. Sahte future, bitmemişken okumayı gerçek adaptörün yapacağı gibi "bekleme"
 * olarak modeller; ilk test onu ayrı iş parçacığında süreyle çağırır.
 */
class StopSequenceTest {

    private val direct = MoreExecutors.directExecutor()

    @Test
    fun `baglanmamis denetleyici beklenmez`() {
        val events = CopyOnWriteArrayList<String>()
        val future = FakeControllerFuture(events)
        val sequence = StopSequence(future, direct)

        // `onDispose` bu gövdeyi ana looper'da koşar. Future henüz bitmemiş; tamamlanması da
        // aynı looper'a gelecek, yani bekleyen gerçek ANR burada takılma olarak görünürdü.
        val main = Executors.newSingleThreadExecutor()
        try {
            main.submit { sequence.run() }.get(2, TimeUnit.SECONDS)
        } finally {
            main.shutdownNow()
        }

        assertEquals(emptyList<String>(), events, "bağlanmadan komut gönderilmez, bırakma da yapılmaz")
    }

    @Test
    fun `baglaninca dizi kosar ve komut bittikten sonra birakir`() {
        val events = CopyOnWriteArrayList<String>()
        val future = FakeControllerFuture(events)
        StopSequence(future, direct).run()
        val link = FakeControllerLink(events)
        future.complete(link)

        assertEquals(listOf("sendStop"), events, "bağlanınca önce komut")
        assertEquals(0, future.releases.get(), "komut servise ulaşmadan denetleyici bırakılmaz")

        link.completeCommand()

        assertEquals(listOf("sendStop", "release"), events, "bırakma, komutun future'ı bitince")
        assertEquals(1, future.releases.get())
    }

    @Test
    fun `gec baglanma hatayla biterse yalniz birakilir`() {
        val events = CopyOnWriteArrayList<String>()
        val future = FakeControllerFuture(events)
        StopSequence(future, direct).run()
        future.fail()

        assertEquals(listOf("release"), events, "denetleyici yok: durdurulacak şey de yok")
    }

    @Test
    fun `hazir denetleyici bugunku yolu izler`() {
        val events = CopyOnWriteArrayList<String>()
        val future = FakeControllerFuture(events)
        val link = FakeControllerLink(events)
        future.complete(link)

        StopSequence(future, direct).run()

        assertEquals(listOf("sendStop"), events)
        link.completeCommand()
        assertEquals(listOf("sendStop", "release"), events)
    }

    @Test
    fun `komut gonderilemezse denetleyici yalniz birakilir`() {
        val events = CopyOnWriteArrayList<String>()
        val future = FakeControllerFuture(events)
        future.complete(FakeControllerLink(events, failSend = true))

        StopSequence(future, direct).run()

        assertEquals(listOf("sendStopFailed", "release"), events, "başarısız komut sonrası sızan denetleyici kalmasın")
    }
}
