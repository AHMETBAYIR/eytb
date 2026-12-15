package dev.eytb.data

import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * `web_embedded` yedeğinin `VideoStreams`'e dönüşümü (`NewPipeContentSource.embeddedStreams`):
 * HLS varyantları → kalite menüsü (`video-<itag>`), seçim sözleşmesi, `n` eşlemesi ve
 * HLS'siz progressive yolu.
 */
class EmbeddedStreamsTest {

    private class FakeFetcher(private val respond: (String) -> HttpResult) : HttpFetcher {
        override fun execute(
            method: String,
            url: String,
            headers: Map<String, List<String>>,
            body: ByteArray?,
        ): HttpResult = respond(url)
    }

    private class FakeJs(private val output: String?) : JsEvaluator {
        override fun evaluate(script: String, filename: String): String? = output
    }

    private val solvedSeg = """{"type":"result","responses":[{"type":"result","data":{"RAW_SEG":"SOLVED_SEG"}}]}"""

    private fun variant(itag: Int, height: Int, codec: String, bitrate: Int) =
        WebEmbeddedPlayer.Variant(
            itag = itag,
            width = height / 9 * 16,
            height = height,
            fps = 30,
            codec = codec,
            bitrate = bitrate,
            url = "https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/$itag/n/SOLVED_N/x.m3u8",
        )

    private val variants = listOf(
        variant(91, 144, "avc1.4D400C", 170502),
        variant(93, 360, "avc1.4D401E", 729005),
        variant(300, 720, "avc1.640020", 2781517),
    )

    private fun embedded(
        hls: List<WebEmbeddedPlayer.Variant> = variants,
        progressive: String? = "https://rr7---sn.googlevideo.com/videoplayback?itag=18&n=SOLVED_P&sig=abc",
    ) = WebEmbeddedPlayer.Embedded(
        progressiveUrl = progressive,
        itag = 18,
        mimeType = "video/mp4",
        width = 640,
        height = 360,
        fps = 30,
        bitrate = 450000,
        channelId = "UCLVKHszr1tVpK-lZdQrWjEw",
        title = "Ornek Video",
        durationSeconds = 321,
        hlsVariants = hls,
        nsig = mapOf("RAW_N" to "SOLVED_N"),
        playerJs = "var player = 1;",
    )

    private fun source(
        maxHeight: Int = 720,
        supportedCodecs: Set<String> = setOf(TrackSelector.VP9, TrackSelector.H264),
    ): NewPipeContentSource {
        // Varyant playlist isteği: segment adresi RAW_SEG taşır (completeNsig çözmeli).
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXTINF:5.0,
            https://rr7---sn.googlevideo.com/videoplayback/id/x/n/RAW_SEG/itag/300/a
        """.trimIndent()
        val fetcher = FakeFetcher { url ->
            if (url.contains("hls_playlist")) {
                HttpResult(200, emptyMap(), playlist.toByteArray(), url)
            } else {
                HttpResult(404, emptyMap(), ByteArray(0), url)
            }
        }
        return NewPipeContentSource(
            fetcher = fetcher,
            videoHeightCap = { maxHeight },
            supportedVideoCodecs = supportedCodecs,
            jsEvaluator = FakeJs(solvedSeg),
        )
    }

    @Test
    fun `HLS varyantlari kalite menusune doner, varsayilan en yuksek (720p) secilir`() {
        val streams = source().embeddedStreams(VideoId("j6F-bXTR2K0"), embedded(), null)

        assertEquals(listOf("video-300", "video-93", "video-91"), streams.videoOptions.map { it.id })
        assertEquals(listOf(720, 360, 144), streams.videoOptions.map { it.height })
        assertEquals("video-300", streams.selectedVideoOption)
        assertTrue(streams.hlsUrl!!.contains("/itag/300/"))
        assertTrue(streams.hlsUrl!!.contains("/n/SOLVED_N/"))
        assertFalse(streams.hlsUrl!!.contains("RAW_N"))
        assertEquals("SOLVED_SEG", streams.hlsNsig["RAW_SEG"])
        assertEquals("SOLVED_N", streams.hlsNsig["RAW_N"])
        // HLS seçildi ama progresif adres de taşınır: oynatma sırasında HLS hata verirse
        // PlaybackService tek seferlik bu adrese düşer (ADR-0017).
        assertEquals(
            "https://rr7---sn.googlevideo.com/videoplayback?itag=18&n=SOLVED_P&sig=abc",
            streams.progressiveUrl,
        )
        assertEquals(300, streams.video.itag)
        assertEquals(720, streams.video.height)
        assertEquals("video/mp4", streams.video.mimeType)
        assertEquals("UCLVKHszr1tVpK-lZdQrWjEw", streams.channelId.value)
        assertEquals("Ornek Video", streams.title)
        assertEquals(321L, streams.durationSeconds)
        assertTrue(streams.downloadOptions.isEmpty())
        assertTrue(streams.subtitles.isEmpty())
        assertFalse(streams.isLive)
    }

    @Test
    fun `istenen kalite kimligi (video-93) secilir, bilinmeyen kimlik varsayilana duser`() {
        val source = source()
        val requested = source.embeddedStreams(VideoId("j6F-bXTR2K0"), embedded(), "video-93")
        assertEquals("video-93", requested.selectedVideoOption)
        assertTrue(requested.hlsUrl!!.contains("/itag/93/"))
        assertEquals(93, requested.video.itag)

        val unknown = source.embeddedStreams(VideoId("j6F-bXTR2K0"), embedded(), "video-999")
        assertEquals("video-300", unknown.selectedVideoOption)
    }

    @Test
    fun `veri tasarrufu tavani (480) menu ve secimi 360p'ye indirir`() {
        val streams = source(maxHeight = 480).embeddedStreams(VideoId("j6F-bXTR2K0"), embedded(), null)
        assertEquals(listOf("video-93", "video-91"), streams.videoOptions.map { it.id })
        assertEquals("video-93", streams.selectedVideoOption)
        assertTrue(streams.hlsUrl!!.contains("/itag/93/"))
    }

    @Test
    fun `desteklenmeyen kodekli varyant menude gorunmez ve secilmez`() {
        val mixed = listOf(
            variant(301, 1080, "vp09.00.40.08", 5391548),
            variant(300, 720, "avc1.640020", 2781517),
        )
        val streams = source(maxHeight = 1080, supportedCodecs = setOf(TrackSelector.H264))
            .embeddedStreams(VideoId("j6F-bXTR2K0"), embedded(hls = mixed), null)
        assertEquals(listOf("video-300"), streams.videoOptions.map { it.id })
        assertEquals("video-300", streams.selectedVideoOption)
    }

    @Test
    fun `HLS varyanti yoksa tek dosyalik progressive doner`() {
        val streams = source().embeddedStreams(VideoId("j6F-bXTR2K0"), embedded(hls = emptyList()), null)
        assertNull(streams.hlsUrl)
        assertTrue(streams.hlsNsig.isEmpty())
        assertEquals("https://rr7---sn.googlevideo.com/videoplayback?itag=18&n=SOLVED_P&sig=abc", streams.progressiveUrl)
        assertTrue(streams.videoOptions.isEmpty())
        assertNull(streams.selectedVideoOption)
        assertEquals(18, streams.video.itag)
        assertEquals(360, streams.video.height)
        assertEquals(640, streams.video.width)
    }
}
