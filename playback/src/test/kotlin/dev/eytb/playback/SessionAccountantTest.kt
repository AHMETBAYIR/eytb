package dev.eytb.playback

import dev.eytb.policy.ChannelId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * **Günlük bütçe** = uygulamada geçirilen süre (önplan ∪ arka plan sesi) — emülatörsüz.
 *
 * Dört senaryo ürünün dört iddiasıdır: izlemek sayılır, feed'de gezinmek sayılır,
 * duraklatıp gezinmek sayılır, arka planda ses sayılır; uygulama ölüyken geçen süre
 * sayılmaz. Beşincisi kanal ayrımı: kanal yalnızca oynatma sürerken yazılır.
 */
class SessionAccountantTest {

    /** `SystemClock.elapsedRealtime()` yerine geçen el saati. */
    private class FakeElapsed(var now: Long = 1_000L) {
        fun advance(ms: Long) {
            now += ms
        }
    }

    private val elapsed = FakeElapsed()
    private val jawed = ChannelId("UCjawed0000000000000000")
    private val diger = ChannelId("UCdiger00000000000000000")

    /** (süre, kanal) çiftleri — deftere giden yolun tamamı burada toplanır. */
    private val emitted = mutableListOf<Pair<Long, ChannelId?>>()

    private val accountant = SessionAccountant(
        elapsedNow = { elapsed.now },
        sink = { millis, channel -> emitted += millis to channel },
    )

    private fun state(
        foreground: Boolean = false,
        playing: Boolean = false,
        channel: ChannelId? = null,
    ) = SessionState(foreground = foreground, audioPlaying = playing, channel = channel)

    /** Süpervizörün saniyelik turu. */
    private fun tickFor(seconds: Int) {
        repeat(seconds) {
            elapsed.advance(1_000L)
            accountant.tick()
        }
    }

    private fun billedMs(): Long = emitted.sumOf { it.first }
    private fun billedFor(channel: ChannelId?): Long =
        emitted.filter { it.second == channel }.sumOf { it.first }

    @Test
    fun `onplanda gecirilen sure sayilir - video oynamasa da`() {
        // Feed'de gezinme: oynatma yok, uygulama önplanda.
        accountant.onState(state(foreground = true))
        tickFor(60)
        accountant.finish()

        assertEquals(60_000L, billedMs())
        assertEquals(null, emitted.first().second, "kanal yok: süre yalnızca toplama yazılmalı")
    }

    @Test
    fun `arka planda calan ses sayilir`() {
        // Ekran kapalı, uygulama arka planda, müzik çalıyor.
        accountant.onState(state(foreground = false, playing = true, channel = jawed))
        elapsed.advance(120_000L)
        accountant.finish()

        assertEquals(120_000L, billedMs())
        assertEquals(120_000L, billedFor(jawed))
    }

    @Test
    fun `uygulama kapaliyken gecen sure sayilmaz`() {
        accountant.onState(state(foreground = true))
        tickFor(10)
        // Uygulama arka plana düşer, ses de yok: süreç yaşıyor ama süre sayılmıyor.
        accountant.onState(state(foreground = false))
        elapsed.advance(3_600_000L) // bir saat
        accountant.finish()

        assertEquals(10_000L, billedMs(), "kapalı uygulamada geçen saat bütçeden düşmemeli")
    }

    @Test
    fun `onplan ve arka plan sesi birlestiginde bir kez sayilir`() {
        // Önplan 20 s, sonra ekran kapanır ama ses sürer: 20 s + 40 s = 60 s.
        accountant.onState(state(foreground = true, playing = true, channel = jawed))
        tickFor(20)
        accountant.onState(state(foreground = false, playing = true, channel = jawed))
        elapsed.advance(40_000L)
        accountant.finish()

        assertEquals(60_000L, billedMs(), "birleşim: çift sayım yok, boşluk yok")
    }

    @Test
    fun `duraklatip gezinmek sayilir ama kanala yazilmaz`() {
        accountant.onState(state(foreground = true, playing = true, channel = jawed))
        tickFor(30)

        // Duraklat: ses durdu, uygulama hâlâ önplanda. Kanal bilgisi düşer.
        accountant.onState(state(foreground = true, playing = false, channel = jawed))
        tickFor(30)
        accountant.finish()

        assertEquals(60_000L, billedMs())
        assertEquals(30_000L, billedFor(jawed), "duraklatılmış video süresi kanala yazılmamalı")
        assertEquals(30_000L, billedFor(null), "feed'de gezinme yalnızca toplama gitmeli")
    }

    @Test
    fun `kanal degisimi ara araligi boler - her dakika dogru kanala`() {
        accountant.onState(state(foreground = true, playing = true, channel = jawed))
        tickFor(20)
        accountant.onState(state(foreground = true, playing = true, channel = diger))
        tickFor(40)
        accountant.finish()

        assertEquals(60_000L, billedMs())
        assertEquals(20_000L, billedFor(jawed))
        assertEquals(40_000L, billedFor(diger))
    }

    @Test
    fun `500 ms alti aralik yazilmaz`() {
        // Oynat'a basıp hemen durmak: 200 ms.
        accountant.onState(state(foreground = true, playing = true, channel = jawed))
        elapsed.advance(200L)
        accountant.onState(state(foreground = false, playing = false))
        accountant.finish()

        assertEquals(0L, billedMs())
        assertTrue(accountant.snapshot().droppedIntervals >= 1)
    }

    @Test
    fun `ayni durumla tekrar cagirmak araligi bolmez - cift sayim yok`() {
        accountant.onState(state(foreground = true))
        tickFor(5)
        repeat(10) { accountant.onState(state(foreground = true)) }
        tickFor(5)
        accountant.finish()

        assertEquals(10_000L, billedMs())
    }

    @Test
    fun `aralik tavani asan tek parca kirpilir`() {
        // Ticker ölmüş / süreç askıda: 5 saat tek aralık. Tamamı fatura edilmemeli.
        accountant.onState(state(foreground = true))
        elapsed.advance(5L * 60L * 60L * 1000L)
        accountant.finish()

        assertEquals(SessionAccountant.MAX_INTERVAL_MS, billedMs())
        assertEquals(1, accountant.snapshot().clampedIntervals)
    }

    @Test
    fun `konum ya da hiz okunmaz - API'si yok`() {
        // Yapısal kanıt: sınıfın yalnızca zamanla konuşan bir yüzeyi var. Bu test, "arama
        // bedava" kuralını bir yorum satırı olmaktan çıkarıp imzaya bağlar.
        val methods = SessionAccountant::class.java.declaredMethods.map { it.name }.toSet()

        assertTrue(methods.none { it.contains("position", ignoreCase = true) })
        assertTrue(methods.none { it.contains("seek", ignoreCase = true) })
        assertTrue(methods.none { it.contains("speed", ignoreCase = true) })
    }

    @Test
    fun `bitmemis aralik tick ile deftere ulasir`() {
        // Süreç, aralık kapanmadan önce ölürse kaybolan şey tick'ten sonraki kısımdır.
        accountant.onState(state(foreground = true, playing = true, channel = jawed))
        tickFor(45)

        // finish() yok: süreç öldü. Yayınlanmış olan 45 s deftere gitmiş olmalı.
        assertEquals(45_000L, billedMs())
        assertEquals(45_000L, billedFor(jawed))
    }
}
