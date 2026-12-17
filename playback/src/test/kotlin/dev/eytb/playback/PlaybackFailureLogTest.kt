package dev.eytb.playback

import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 2026-12-17 — tanılama raporu "hangi videonun nasıl çöktüğünü" göstersin diye eklenen
 * sınırlı ayrıntılı arıza günlüğü. Dört iddia: kayıtlar sınırlı/son 7 gün, kodlama
 * gidiş-dönüşü bozulmuyor, ayrıntıdan URL/imza temizleniyor, kalıcı bağ kaydı taşıyor.
 */
class PlaybackFailureLogTest {

    private val t0 = Instant.parse("2026-12-17T10:00:00Z")
    private val t0Ms = t0.toEpochMilli()

    private fun event(
        atMs: Long = t0Ms,
        videoId: String? = "dQw4w9WgXcQ",
        title: String? = "Örnek Video",
        detail: String = "errorCode=ERROR_CODE_IO_BAD_HTTP_STATUS(2004) http=403",
    ) = PlaybackFailureEvent(
        atMs = atMs,
        kind = FailureKind.STREAM_UNRESOLVED,
        videoId = videoId,
        title = title,
        sourcePath = "HLS_VOD",
        option = "video-18",
        positionMs = 15_000L,
        detail = detail,
    )

    @AfterTest
    fun cleanup() = PlayerFailureCounts.clearForTest()

    @Test
    fun `kayitlar en yeni once ve pencere disi atilir`() {
        val log = PlaybackFailureLog()
        log.add(event(atMs = t0.minus(10, ChronoUnit.DAYS).toEpochMilli(), videoId = "old00000000"))
        log.add(event(atMs = t0Ms, videoId = "new00000000"))
        log.add(event(atMs = t0.minus(1, ChronoUnit.DAYS).toEpochMilli(), videoId = "mid00000000"))
        val recent = log.recent(t0Ms)
        assertEquals(listOf("new00000000", "mid00000000"), recent.map { it.videoId })
        assertEquals(2, log.size(), "10 gün önceki kayıt pencerede kalmamalı")
    }

    @Test
    fun `halka tampon sinirlidir`() {
        val log = PlaybackFailureLog(limit = 3)
        repeat(6) { i -> log.add(event(atMs = t0Ms + i * 1000L, videoId = "vid0000000$i")) }
        assertEquals(3, log.size())
        assertEquals(listOf("vid00000005", "vid00000004", "vid00000003"), log.recent(t0Ms + 6000L).map { it.videoId })
    }

    @Test
    fun `kodlama gidis donusu unicode ve kacislari korur`() {
        val log = PlaybackFailureLog()
        log.add(
            event(
                videoId = "abc123DEF45",
                title = "Türkçe \"tırnak\"\tve\\ters bölü\nsatır",
                detail = "hata\tsebep\\yol",
            ),
        )
        val restored = PlaybackFailureLog().apply { load(log.encode()) }
        val got = restored.recent(t0Ms).single()
        assertEquals("abc123DEF45", got.videoId)
        assertEquals("Türkçe \"tırnak\" ve\\ters bölü satır", got.title)
        assertEquals("hata sebep\\yol", got.detail)
        assertEquals(FailureKind.STREAM_UNRESOLVED, got.kind)
        assertEquals(15_000L, got.positionMs)
    }

    @Test
    fun `bozuk disk satirlari atlanir`() {
        val log = PlaybackFailureLog().apply { load("çöp\n1\tBOZUK\tx\n") }
        assertEquals(0, log.size())
        log.load("")
        assertEquals(0, log.size())
    }

    @Test
    fun `ayrintidan url ve imza temizlenir`() {
        val sanitized =
            PlaybackFailureLog.sanitizeDetail(
                "https://rr1---sn-x.googlevideo.com/videoplayback?expire=1&sig=GIZLI&id=o-ABC\n" +
                    "ikinci satır",
            )
        assertFalse(sanitized.contains("googlevideo"), "URL sızdı: $sanitized")
        assertFalse(sanitized.contains("GIZLI"), "imza sızdı: $sanitized")
        assertFalse(sanitized.contains("expire=1"), "sorgu sızdı: $sanitized")
        assertFalse(sanitized.contains("\n"), "tek satır olmalı")
        // Çok uzun ayrıntı kırpılır: disk tavanı sabit kalır.
        val long = PlaybackFailureLog.sanitizeDetail("x".repeat(1000))
        assertEquals(PlaybackFailureLog.MAX_DETAIL_CHARS, long.length)
    }

    @Test
    fun `PlayerFailureCounts ayrintiyi kaydeder ve kalici depoya yazar`() {
        val store =
            object : FailureCountStore {
                var weekly: String? = null
                var events: String? = null
                override fun load(): String? = weekly
                override fun save(encoded: String) { weekly = encoded }
                override fun loadEvents(): String? = events
                override fun saveEvents(encoded: String) { events = encoded }
            }
        PlayerFailureCounts.clearForTest()
        PlayerFailureCounts.install(store) { t0 }
        PlayerFailureCounts.record(
            kind = FailureKind.CODEC_UNSUPPORTED,
            videoId = "abc123DEF45",
            title = "Kodek Videosu",
            sourcePath = "DASH_MERGED",
            option = "video-398",
            positionMs = 42_000L,
            detail = "errorCode=ERROR_CODE_DECODING_FAILED(4001) http=-",
        )
        assertEquals(1, PlayerFailureCounts.weekly()[FailureKind.CODEC_UNSUPPORTED])
        val recent = PlayerFailureCounts.recentFailures().single()
        assertEquals("abc123DEF45", recent.videoId)
        assertEquals("Kodek Videosu", recent.title)
        assertEquals("DASH_MERGED", recent.sourcePath)
        assertEquals("video-398", recent.option)
        assertEquals(42_000L, recent.positionMs)
        assertTrue(store.events?.contains("abc123DEF45") == true, "olaylar diske yazılmalı")

        // Yeni süreç: aynı depodan geri yüklenir.
        PlayerFailureCounts.clearForTest()
        PlayerFailureCounts.install(store) { t0 }
        assertEquals("abc123DEF45", PlayerFailureCounts.recentFailures().single().videoId)

        // Eski `record(kind)` yolu yalnız sayar, olay uydurmaz.
        PlayerFailureCounts.record(FailureKind.NO_NETWORK)
        assertEquals(1, PlayerFailureCounts.recentFailures().size, "ayrıntılı kayıt artmamalı")
        assertTrue(PlayerFailureCounts.recentFailures().none { it.kind == FailureKind.NO_NETWORK })
    }
}
