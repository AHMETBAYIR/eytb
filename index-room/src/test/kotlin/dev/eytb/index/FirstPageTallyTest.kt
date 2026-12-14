package dev.eytb.index

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * #60 — ilk sayfanın aşama hesabı, **cihazsız**.
 *
 * Cihazda ölçülen şey damgalar (`Log.i EytbIndex`); buradaki test onların
 * *aritmetiğini* kilitliyor: toplam ölçülen pencereye yakınsıyor mu, ağ payı parse'tan
 * gerçekten düşülüyor mu, ölçüm ilk sayfadan sonra kapanıyor mu. Sahte saat sayesinde
 * test gerçek zaman beklemiyor.
 */
class FirstPageTallyTest {

    /**
     * `SystemClock.uptimeMillis()` yerine sahte sayacağız: damgalar saniyenin altında
     * oynadığı için gerçek saatle test etmek ölçümü değil zamanlamayı test ederdi.
     */
    private class FakeTime(var now: Long = 0L) {
        fun at(ms: Long): FakeTime = apply { now = ms }
        fun read(): Long = now
    }

    /**
     * Cihazdaki akış: süreç doğdu → geri yükleme → Room açılışı → hazırlık → sayfa isteği
     * (ağ) → yazma.
     *
     * Sayılar `docs/research/architecture-options.md` §2'deki `≈4 600 ms` ile aynı
     * büyüklükte: startup 470, db 410, hazırlık 320, ağ 3 000, parse 100, upsert 80.
     */
    @Test
    fun `ilk sayfa asamalari toplami olculen sureye yakinsar`() {
        val time = FakeTime()
        var network = 0L
        val tally = FirstPageTally(
            processStartMs = 0L,
            clock = time::read,
            networkMs = { network },
        )

        time.at(470)
        tally.begin()
        time.at(880)
        tally.toPreparation()
        time.at(1200)
        network = 90 // hazırlıktaki RSS isteği: ağ payına **karışmamalı**
        tally.toFetch()
        time.at(4300)
        network += 3000 // kanal künyesi + videolar sekmesi
        tally.toUpsert()
        time.at(4380)

        val phases = tally.stop() ?: error("ilk sayfa bitti ama aşamalar yok")
        val observed = tally.observedMs()

        assertEquals(470L, phases.startupMs)
        assertEquals(410L, phases.dbMs)
        assertEquals(320L, phases.prepareMs)
        // 90 ms'lik RSS ağı fetch damgasından **önce**: ağ payına girmiyor.
        assertEquals(3_000L, phases.networkMs)
        assertEquals(100L, phases.parseMs)
        assertEquals(80L, phases.upsertMs)

        assertEquals(4_380L, phases.totalMs)
        assertEquals(4_380L, observed)
        assertEquals(0, phases.deviationPermille(observed))
        assertTrue(phases.agreesWith(observed), "toplam ölçülen süreye yakınsamalı")
        assertEquals("ağ" to 3_000L, phases.dominant())
        assertEquals(684, phases.sharePermille(phases.networkMs))
        assertTrue(phases.report(observed).contains("toplam=4380 ms ölçülen=4380 ms"))
    }

    /** ±%10 sınırı: içeride kalan "yakınsadı", dışarıda kalan **değil**. */
    @Test
    fun `tolerans disina cikan toplam yakinlasmis sayilmaz`() {
        val phases = FirstPagePhases(
            startupMs = 400,
            dbMs = 400,
            prepareMs = 300,
            networkMs = 2_900,
            parseMs = 200,
            upsertMs = 200,
        )

        assertEquals(4_400L, phases.totalMs)
        assertEquals(100, phases.deviationPermille(4_000L)) // tam ±%10 sınırı
        assertTrue(phases.agreesWith(4_000L))
        assertFalse(phases.agreesWith(4_900L), "%10,2 sapma tolerans dışı")
        assertFalse(phases.agreesWith(3_600L), "%22,2 sapma tolerans dışı")
        assertFalse(phases.agreesWith(0L), "ölçüm yoksa karşılaştırma yok")
        assertEquals(0, phases.deviationPermille(0L))
    }

    /** Ağ sayacı sayfa aralığından büyükse parse negatife düşmez: 0'a kırpılır. */
    @Test
    fun `ag payi sayfa araligini asamaz`() {
        val time = FakeTime()
        var network = 0L
        val tally = FirstPageTally(processStartMs = 0L, clock = time::read, networkMs = { network })

        time.at(100); tally.begin()
        time.at(200); tally.toPreparation()
        time.at(300); tally.toFetch()
        time.at(400); network = 999 // sayaç yanlış okundu (ör. başka thread'in isteği)
        tally.toUpsert()
        time.at(500)

        val phases = tally.stop() ?: error("aşamalar yok")
        assertEquals(100L, phases.networkMs, "ağ payı sayfa aralığıyla sınırlı")
        assertEquals(0L, phases.parseMs, "parse negatif olamaz")
        assertEquals(500L, phases.totalMs)
    }

    /**
     * Cihazda ölçülen hata (12:47:08.711): ilk rapor `toplam=326 ağ=0 parse=5` diyordu,
     * çünkü `BackfillRunner` sayfadan **önce** bir `persist` yapıyor (başlama damgası) ve
     * `onProgress` orada da çağrılıyor. Ölçüm orada kapanırsa ilk sayfanın ağ payı hep 0
     * görünür — yani ölçüm yanlış olurdu. Artık kapanmıyor.
     */
    @Test
    fun `sayfa yazilmadan gelen ilerleme olcumu kapatmaz`() {
        val time = FakeTime()
        var network = 0L
        val tally = FirstPageTally(processStartMs = 0L, clock = time::read, networkMs = { network })

        time.at(10); tally.begin()
        time.at(20); tally.toPreparation()

        // Sayfa istenmeden gelen ilerleme (run()'ın başlama damgası): rapor yok, ölçüm sürüyor.
        assertNull(tally.stop(), "sayfasız ilerleme rapor üretmemeli")
        assertTrue(tally.running())

        time.at(100); tally.toFetch()
        time.at(3_000); network = 2_700
        tally.toUpsert()
        time.at(3_100)

        val phases = tally.stop() ?: error("gerçek sayfa yazıldıktan sonra rapor olmalı")
        assertEquals(2_700L, phases.networkMs, "ilk sayfanın ağ payı ölçülmüş olmalı")
        assertEquals(200L, phases.parseMs)
        assertEquals(3_100L, phases.totalMs)
    }

    /** Ölçüm **yalnız ilk sayfa**: sonraki sayfalar/kapanmış ölçüm ikinci satır üretmez. */
    @Test
    fun `olcum ilk sayfadan sonra kapanir`() {
        val time = FakeTime()
        val tally = FirstPageTally(processStartMs = 0L, clock = time::read)

        // İlk sayfa hiç istenmediyse (allowlist boş, ilk kanal tazelikten atlandı): rapor yok.
        assertNull(tally.stop(), "başlamamış ölçüm rapor üretmemeli")
        assertFalse(tally.running(), "hiç başlamamış ölçüm kapanır")

        val second = FirstPageTally(processStartMs = 0L, clock = time::read)
        time.at(50); second.begin()
        time.at(120); second.toPreparation()
        time.at(200); second.toFetch()
        time.at(260); second.toUpsert()
        time.at(300)
        assertTrue(second.running())
        assertEquals(300L, second.stop()?.totalMs)
        assertFalse(second.running())

        // İkinci sayfa: damga vurulsa bile ölçüm kapalı, ikinci rapor yok.
        time.at(9_000)
        second.toFetch()
        second.toUpsert()
        assertNull(second.stop())
    }
}
