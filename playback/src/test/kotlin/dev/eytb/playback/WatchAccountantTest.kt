package dev.eytb.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * **R1**'in kuralları (`docs/research/ticket-08-budget-accounting.md` §1.2) — emülatörsüz.
 *
 * Her test, oynatıcının gerçekten ürettiği olaylarla konuşur: `isPlaying` kenarları,
 * `onPositionDiscontinuity(SEEK)` ve saniyelik tick. İçerik konumu yalnızca arama
 * testinde geçiyor ve oradaki tek işi, muhasebeyi **etkilemediğini** göstermek.
 */
class WatchAccountantTest {

    /** `SystemClock.elapsedRealtime()` yerine geçen el saati. */
    private class FakeElapsed(var now: Long = 1_000L) {
        fun advance(ms: Long): Long {
            now += ms
            return now
        }
    }

    private val elapsed = FakeElapsed()

    /** Deftere giden toplam: süreç ölürse kaybolacak olan burada değil, burada *yazılan*. */
    private var billed = 0L
    private var flushCount = 0

    private val accountant = WatchAccountant(
        elapsedNow = { elapsed.now },
        sink = { ms ->
            billed += ms
            flushCount++
        },
    )

    /** Servisin ticker'ı: her saniye [WatchAccountant.tick]. */
    private fun tickFor(seconds: Int) {
        repeat(seconds) {
            elapsed.advance(1_000L)
            accountant.tick()
        }
    }

    @Test
    fun `duraklatilan sure faturaya yazilmaz`() {
        accountant.onPlayingChanged(true)
        elapsed.advance(10_000L)
        accountant.onPlayingChanged(false)
        assertEquals(10_000L, billed)

        // 5 dakika duraklamış: hiçbir kenar yok, hiçbir şey yazılmaz.
        elapsed.advance(300_000L)
        tickFor(5)
        assertEquals(10_000L, billed, "duraklatma süresi faturalanmamalı")

        accountant.onPlayingChanged(true)
        elapsed.advance(5_000L)
        accountant.onPlayingChanged(false)
        assertEquals(15_000L, billed)
    }

    @Test
    fun `sona arama bedava - konum degisir, fatura degismez`() {
        // Oynatıcı modeli: konum aramayla sıçrar, duvar saati değişmez.
        var contentPositionMs = 0L

        accountant.onPlayingChanged(true)
        tickFor(5) // 5 s gerçek izleme
        contentPositionMs = 300_000L // 5 dakika ileri sar
        accountant.onSeek()
        tickFor(5) // 5 s daha
        accountant.onPlayingChanged(false)

        assertEquals(300_000L, contentPositionMs, "konum 5 dakika ileri sıçramış olmalı")
        assertEquals(10_000L, billed, "fatura duvar saatini izlemeli, konumu değil")

        val snapshot = accountant.snapshot()
        assertEquals(1, snapshot.seeks)
        assertEquals(10_000L, snapshot.watchedMillis)
    }

    @Test
    fun `arka planda calan ses faturalanir`() {
        // Ekran kapanır, etkinlik ölür: muhasebe tarafında **hiçbir olay olmaz**.
        // Bu yüzden arka planda dinlemek bütçeyi tüketir (story 18).
        accountant.onPlayingChanged(true)
        tickFor(120)

        assertEquals(120_000L, billed, "arka plan oynatma 2 dakika faturalanmalı")
        assertTrue(accountant.snapshot().isOpen)
    }

    @Test
    fun `surec olumu en fazla bir flush kaybettirir`() {
        // En kötü durum: tick'ler flush aralığını doldurmadan süreç ölür.
        accountant.onPlayingChanged(true)
        tickFor(14) // 14 s: flush eşiği (15 s) dolmadı
        assertEquals(0L, billed, "15 s dolmadan yazılmamalı")

        // Süreç burada öldürüldü: hiçbir kapanış kenarı gelmez.
        val played = 14_000L
        assertTrue(
            played - billed <= WatchAccountant.FLUSH_INTERVAL_MS,
            "kayıp ${played - billed} ms, flush aralığını aşmamalı",
        )

        // İyi hâl: uzun bir oturumda kayıp flush aralığında kalır.
        billed = 0
        val fresh = WatchAccountant(
            elapsedNow = { elapsed.now },
            sink = { ms -> billed += ms },
        )
        fresh.onPlayingChanged(true)
        repeat(100) {
            elapsed.advance(1_000L)
            fresh.tick()
        }
        assertTrue(
            100_000L - billed <= WatchAccountant.FLUSH_INTERVAL_MS,
            "100 s'lik oturumda kayıp ${100_000L - billed} ms",
        )
        assertTrue(billed >= 85_000L)
    }

    @Test
    fun `yarim saniyeden kisa blip yazilmaz`() {
        repeat(3) {
            accountant.onPlayingChanged(true)
            elapsed.advance(400L)
            accountant.onPlayingChanged(false)
        }
        assertEquals(0L, billed, "400 ms'lik üç blip toplanıp 1 dakika üretmemeli")
        assertEquals(3, accountant.snapshot().droppedIntervals)
    }

    @Test
    fun `flush esigi dolmadan yazmaz, dolunca yazar`() {
        accountant.onPlayingChanged(true)
        repeat(14) {
            elapsed.advance(1_000L)
            accountant.tick()
        }
        assertEquals(0L, billed)

        elapsed.advance(1_000L)
        accountant.tick() // 15. saniye
        assertEquals(15_000L, billed)
        assertEquals(1, flushCount)
    }

    @Test
    fun `acik aralik iki kez faturalanmaz`() {
        accountant.onPlayingChanged(true)
        tickFor(15) // flush 15 000
        assertEquals(15_000L, billed)
        tickFor(3) // 18 000: eşik dolmadı
        accountant.onPlayingChanged(false) // kapanış: kalan 3 000

        assertEquals(18_000L, billed, "flush edilen kısım kapanışta tekrar sayılmamalı")
    }

    @Test
    fun `dort saatten uzun oturum kirpilir`() {
        accountant.onPlayingChanged(true)
        elapsed.advance(5L * 60L * 60L * 1000L) // 5 saat
        accountant.onPlayingChanged(false)

        assertEquals(WatchAccountant.MAX_SESSION_MS, billed)
        assertEquals(1, accountant.snapshot().clampedIntervals)
    }

    @Test
    fun `ayni anda iki true kenari iki aralik acmaz`() {
        accountant.onPlayingChanged(true)
        elapsed.advance(5_000L)
        accountant.onPlayingChanged(true) // tekrar: yok sayılır
        elapsed.advance(5_000L)
        accountant.onPlayingChanged(false)

        assertEquals(10_000L, billed, "ikinci true yeni bir çıpa koymamalı")
    }

    @Test
    fun `finish kuyrugu yazar`() {
        accountant.onPlayingChanged(true)
        tickFor(3)
        accountant.finish() // servis kapanırken
        assertEquals(3_000L, billed)
        assertEquals(false, accountant.snapshot().isOpen)
    }
}
