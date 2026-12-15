package dev.eytb.data

import dev.eytb.policy.ChannelId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Kanal sayfası RSS yedeği (ADR-0017): extractor kanal akışını veremezse herkese açık Atom
 * akışından son videolar `UploadsPage`'e çevrilir — süre/thumbnail yok (`0`/`null`), sayfalama
 * yok (`next = null`), `degraded = true`.
 */
class RssUploadsFallbackTest {

    private class RecordedFetcher(private val body: ByteArray) : HttpFetcher {
        val urls = mutableListOf<String>()
        override fun execute(
            method: String,
            url: String,
            headers: Map<String, List<String>>,
            body: ByteArray?,
        ): HttpResult {
            urls += url
            return if (url.startsWith("https://www.youtube.com/feeds/videos.xml")) {
                HttpResult(200, emptyMap(), this.body, url)
            } else {
                HttpResult(404, emptyMap(), ByteArray(0), url)
            }
        }
    }

    private fun rss(): ByteArray =
        checkNotNull(javaClass.getResourceAsStream("/feeds/jawed.xml")) { "kaynak yok" }
            .use { it.readBytes() }

    @Test
    fun `RSS akisindan son videolar UploadsPage'e cevrilir - sure ve thumbnail yok`() {
        val fetcher = RecordedFetcher(rss())
        val source = NewPipeContentSource(fetcher = fetcher)
        val page = source.rssUploadsFallback(ChannelId("UC4QobU6STFB0P71PMvOGN5A"))

        assertNotNull(page)
        val item = page!!.items.single()
        assertEquals("jNQXAC9IVRw", item.videoId.value)
        assertEquals("Me at the zoo", item.title)
        assertEquals("UC4QobU6STFB0P71PMvOGN5A", item.channelId.value)
        assertEquals(0L, item.durationSeconds)
        assertNull(item.thumbnailUrl)
        assertNull(item.isShort)
        assertNotNull(item.uploadedAt)
        assertNull(page.next)
        assertTrue(page.degraded)
        assertTrue(fetcher.urls.single().startsWith("https://www.youtube.com/feeds/videos.xml?channel_id="))
    }

    @Test
    fun `RSS yoksa null - cagiran asil hatayi korur`() {
        val source = NewPipeContentSource(fetcher = RecordedFetcher(ByteArray(0)))
        assertNull(source.rssUploadsFallback(ChannelId("UC4QobU6STFB0P71PMvOGN5A")))
    }
}
