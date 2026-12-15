package dev.eytb.data

import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

/**
 * ADR-0018 önbellekleri: Embedded yedeği (10 dk TTL, en fazla 4 video, LRU) — aynı videonun
 * kalite değişimi/tekrar oynatması ağ+solver tekrarlamasın; `nsig` haritası paylaşılır.
 */
class StreamsCacheTest {

    private class NoopFetcher : HttpFetcher {
        override fun execute(
            method: String,
            url: String,
            headers: Map<String, List<String>>,
            body: ByteArray?,
        ): HttpResult = HttpResult(404, emptyMap(), ByteArray(0), url)
    }

    private fun embedded() = WebEmbeddedPlayer.Embedded(
        progressiveUrl = "https://rr7---sn.googlevideo.com/videoplayback?itag=18&n=SOLVED_P",
        itag = 18,
        mimeType = "video/mp4",
        width = 640,
        height = 360,
        fps = 30,
        bitrate = 450000,
        channelId = "UCLVKHszr1tVpK-lZdQrWjEw",
        title = "Ornek",
        durationSeconds = 321,
        hlsVariants = emptyList(),
        nsig = mapOf("RAW_N" to "SOLVED_N"),
        playerJs = "var player = 1;",
    )

    @Test
    fun `embedded onbellegi ayni nesneyi dondurur ve TTL sonunda duser`() {
        var now = 1_000L
        val source = NewPipeContentSource(fetcher = NoopFetcher(), nowMs = { now })
        val video = VideoId("j6F-bXTR2K0")

        assertNull(source.cachedEmbedded(video))
        val entry = source.rememberEmbedded(video, embedded())
        assertSame(entry, source.cachedEmbedded(video))
        assertEquals("SOLVED_N", entry.nsig["RAW_N"])

        // TTL içinde (10 dk) hâlâ önbellekte.
        now += 9 * 60_000L
        assertNotNull(source.cachedEmbedded(video))
        // TTL aşılınca null (ve kayıt atılır).
        now += 2 * 60_000L
        assertNull(source.cachedEmbedded(video))
    }

    @Test
    fun `embedded onbellegi en fazla 4 video tutar - LRU`() {
        var now = 1_000L
        val source = NewPipeContentSource(fetcher = NoopFetcher(), nowMs = { now })
        val ids = (1..4).map { VideoId("video00000$it") }
        ids.forEach { source.rememberEmbedded(it, embedded()) }

        // v1'e erişim: LRU sırasında sona taşınır; en eski artık v2.
        assertNotNull(source.cachedEmbedded(ids[0]))
        source.rememberEmbedded(VideoId("video000005"), embedded())

        assertNull(source.cachedEmbedded(ids[1]), "LRU en eski (v2) düşmeliydi")
        assertNotNull(source.cachedEmbedded(ids[0]))
        assertNotNull(source.cachedEmbedded(ids[2]))
        assertNotNull(source.cachedEmbedded(ids[3]))
        assertNotNull(source.cachedEmbedded(VideoId("video000005")))
    }
}
