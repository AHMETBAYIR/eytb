package dev.eytb.playback

import dev.eytb.gate.SabrStreams
import dev.eytb.gate.StreamTrack
import dev.eytb.gate.VideoStreams
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Ön-ısınma hedefi** (2026-12-17): açılışta ilk baytlar için hangi adresin istendiği.
 * HLS'te seçilen varyantın ilk segmenti (`n` çözülmüş), progressive'te dosya başı, DASH'ta
 * video parçası; canlı ve SABR için ısıtma yok.
 */
class StreamWarmupTest {

    private fun track(url: String, video: Boolean = false) =
        StreamTrack(
            url = url,
            itag = if (video) 137 else 140,
            mimeType = if (video) "video/mp4" else "audio/mp4",
            codecs = if (video) "avc1.4D401F" else "mp4a.40.2",
            bitrate = 1_000_000,
            durationMs = 60_000,
            initRange = null,
            indexRange = null,
            isVideoOnly = video,
        )

    private fun streams(
        hlsUrl: String? = null,
        prefetched: Map<String, String> = emptyMap(),
        nsig: Map<String, String> = emptyMap(),
        progressive: String? = null,
        dashVideo: String = "https://media.example/dash-video",
        live: Boolean = false,
        sabr: SabrStreams? = null,
    ) = VideoStreams(
        videoId = VideoId("v1"),
        channelId = ChannelId("c1"),
        title = "başlık",
        durationSeconds = 60,
        audio = track("https://media.example/audio"),
        video = track(dashVideo, video = true),
        audioDashManifest = "<MPD/>",
        videoDashManifest = "<MPD/>",
        isLive = live,
        hlsUrl = hlsUrl,
        hlsNsig = nsig,
        hlsPrefetchedPlaylists = prefetched,
        progressiveUrl = progressive,
        sabr = sabr,
    )

    @Test
    fun `hls ilk segmenti prefetch metninden n cozulmus adresle hedeflenir`() {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXTINF:5.0,
            https://rr7---sn.googlevideo.com/videoplayback/id/x/n/RAW_SEG/itag/300/a
        """.trimIndent()
        val target = StreamWarmup.target(
            streams(
                hlsUrl = "https://manifest.googlevideo.com/hls_variant",
                prefetched = mapOf("https://manifest.googlevideo.com/pl" to playlist),
                nsig = mapOf("RAW_SEG" to "SOLVED_SEG"),
            ),
        )
        assertNotNull(target)
        assertEquals("hls-segment", target!!.label)
        assertTrue(target.url.contains("/n/SOLVED_SEG/"), target.url)
        assertTrue(!target.url.contains("RAW_SEG"))
        assertEquals("bytes=0-2047", StreamWarmup.RANGE)
    }

    @Test
    fun `hls prefetch metni yoksa isitma yapilmaz`() {
        assertNull(StreamWarmup.target(streams(hlsUrl = "https://manifest.googlevideo.com/hls_variant")))
        assertNull(StreamWarmup.target(streams(hlsUrl = "https://m/x", prefetched = mapOf("k" to "#EXTM3U\n#EXT-X-ENDLIST"))))
    }

    @Test
    fun `progressive ve dash hedefleri - canli ve sabr isitilmaz`() {
        val progressive = StreamWarmup.target(streams(progressive = "https://media.example/prog"))
        assertEquals("progressive", progressive?.label)
        assertEquals("https://media.example/prog", progressive?.url)

        val dash = StreamWarmup.target(streams(dashVideo = "https://media.example/dash-video"))
        assertEquals("dash-video", dash?.label)
        assertEquals("https://media.example/dash-video", dash?.url)

        assertNull(StreamWarmup.target(streams(progressive = "https://p", live = true)))
        assertNull(StreamWarmup.target(streams(dashVideo = "")))
        val sabr = SabrStreams(
            url = "https://rr7---sn-test.googlevideo.com/videoplayback?sabr=1",
            ustreamerConfigB64 = "CQ",
            clientVersion = "2.20261215.00.00",
            videoItag = 243,
            audioItag = 251,
            videoMime = "video/webm",
            audioMime = "audio/webm",
            videoHeight = 360,
            videoCodec = "vp09",
        )
        assertNull(StreamWarmup.target(streams(sabr = sabr)))
    }

    @Test
    fun `servis cozumlemeden hemen sonra isitmayi baslatir ve kapatir`() {
        val service = source("PlaybackService.kt")
        val resolve = service.indexOf("val streams: VideoStreams = try {")
        val warmCall = service.indexOf("warmFirstBytes(streams)")
        val build = service.indexOf("streamSources!!.build(streams, item)")
        assertTrue(resolve in 0 until warmCall, "ısınma çağrısı çözümlemeden sonra")
        assertTrue(warmCall in 0 until build, "ısınma kaynak kurulmadan önce başlar (paralel)")
        assertTrue("StreamWarmup.target(streams)" in service)
        assertTrue("StreamWarmup.warm(target, USER_AGENT)" in service)
        assertTrue("warmupExecutor.shutdownNow()" in service)
        assertTrue("\"eytb-warmup\"" in service)
    }

    private fun source(name: String): String =
        listOf(
            File("src/main/kotlin/dev/eytb/playback/$name"),
            File("playback/src/main/kotlin/dev/eytb/playback/$name"),
        ).firstOrNull { it.isFile }?.readText()
            ?: error("$name bulunamadı (çalışma dizini ${File(".").absolutePath})")
}
