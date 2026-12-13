package dev.eytb.data

import dev.eytb.policy.ChannelId
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * RSS okuyucusu — **kayıtlı yanıtla**, ağsız.
 *
 * `src/test/resources/feeds/jawed.xml` cihazda gerçek `feeds/videos.xml` yanıtından
 * alınmış dosyadır. Testler ağa çıkmaz; bu yüzden CI'da YouTube'un keyfi davranışı
 * (429, coğrafi blok) bu testi kırmızı yapamaz.
 */
class RssChannelFeedTest {

    private val channel = ChannelId("UC4QobU6STFB0P71PMvOGN5A")

    private fun recorded(): ByteArray =
        checkNotNull(javaClass.getResourceAsStream("/feeds/jawed.xml")) { "kaynak yok" }
            .use { it.readBytes() }

    /** Kayıtlı yanıtı döndüren taşıyıcı; istenen adresleri kaydeder. */
    private class RecordedFetcher(
        private val body: ByteArray,
        private val code: Int = 200,
        private val failure: Throwable? = null,
    ) : HttpFetcher {
        val urls = mutableListOf<String>()

        override fun execute(
            method: String,
            url: String,
            headers: Map<String, List<String>>,
            body: ByteArray?,
        ): HttpResult {
            urls += url
            failure?.let { throw it }
            return HttpResult(code = code, headers = emptyMap(), body = this.body, url = url)
        }
    }

    @Test
    fun `tek istekle son videolar gelir`() {
        val fetcher = RecordedFetcher(recorded())
        val feed = checkNotNull(RssChannelFeed(fetcher).feed(channel))

        assertAll(
            { assertEquals(1, fetcher.urls.size) },
            {
                assertEquals(
                    "https://www.youtube.com/feeds/videos.xml?channel_id=${channel.value}",
                    fetcher.urls.single(),
                )
            },
            { assertEquals(1, feed.videos.size) },
            { assertEquals("jNQXAC9IVRw", feed.newest?.videoId) },
            { assertEquals("Me at the zoo", feed.newest?.title) },
        )
    }

    @Test
    fun `http hatasi ve ag hatasi istisna degil null`() {
        assertAll(
            { assertNull(RssChannelFeed(RecordedFetcher(recorded(), code = 404)).feed(channel)) },
            { assertNull(RssChannelFeed(RecordedFetcher(recorded(), code = 429)).feed(channel)) },
            {
                assertNull(
                    RssChannelFeed(
                        RecordedFetcher(recorded(), failure = java.io.IOException("ağ yok")),
                    ).feed(channel),
                )
            },
            { assertNull(RssChannelFeed(RecordedFetcher(ByteArray(0))).feed(channel)) },
            { assertNull(RssChannelFeed(RecordedFetcher("<html>değil</html>".toByteArray())).feed(channel)) },
        )
    }

    @Test
    fun `UC olmayan kanal icin istek atilmaz`() {
        val fetcher = RecordedFetcher(recorded())
        assertNull(RssChannelFeed(fetcher).feed(ChannelId("sXVk37bltHxD1rDPwtNM8Q")))
        assertTrue(fetcher.urls.isEmpty()) { "geçersiz kanal için istek atıldı: ${fetcher.urls}" }
    }

    @Test
    fun `gostergedeki bilinmeyenler yenilik sinyali`() {
        val feed = checkNotNull(RssChannelFeed(RecordedFetcher(recorded())).feed(channel))
        assertAll(
            // Hepsi indekste: "yeni yok".
            { assertTrue(feed.unseenAmong(setOf("jNQXAC9IVRw")).isEmpty()) },
            // İndeks boş: en yeni video bildirilir.
            { assertEquals(listOf("jNQXAC9IVRw"), feed.unseenAmong(emptySet()).map { it.videoId }) },
        )
    }
}
