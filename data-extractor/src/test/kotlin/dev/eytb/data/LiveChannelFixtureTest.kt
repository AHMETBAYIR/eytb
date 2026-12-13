package dev.eytb.data

import dev.eytb.policy.ChannelId
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Canlı** sekmesi — **kayıtlı yanıtlarla**, ağsız (ticket 37).
 *
 * `src/test/resources/live/channel-{1,2}.json` 2026-12-13'te gerçek YouTube yanıtlarından
 * alındı: Sky News kanalı (`UCoMdktPbSTixAyNGwb-UYkQ`) — kanal sayfası ve **canlı** sekmesi.
 * O anda kanalda yayında olan tek yayın: `53SxFKpbKDE` ("Watch Sky News live").
 *
 * Test ağa **çıkmaz**: YouTube'un 429'u, coğrafi bloğu ya da canlı yayının bitmesi bu testi
 * kırmızı yapamaz. Yanıt biçimi değişirse kayıt yenilenir — o zaman kırılan test gerçek bir
 * sinyaldir.
 *
 * Neden bu fixture önemli: "canlı" algısı bizim kodumuzda değil, **extractor'ın** ayırt
 * ettiği `StreamType.LIVE_STREAM`'de. Kayıt, o ayrımın gerçek yanıtta gerçekten yapıldığını
 * gösteriyor; kendi yazdığımız bir JSON'la test etmek hiçbir şey kanıtlamazdı.
 */
class LiveChannelFixtureTest {

    private val skyNews = ChannelId("UCoMdktPbSTixAyNGwb-UYkQ")

    /**
     * Kayıtlı InnerTube yanıtlarını sırayla döndüren taşıyıcı (kanal listeleri testinin
     * aynısı): InnerTube **dışı** istekler (istemci sürümü) sabit bir HTML kabuğu alıyor.
     */
    private class ReplayFetcher(private val bodies: List<ByteArray>) : HttpFetcher {
        var calls = 0
            private set

        override fun execute(
            method: String,
            url: String,
            headers: Map<String, List<String>>,
            body: ByteArray?,
        ): HttpResult {
            if (!url.contains("youtubei/v1/")) {
                return HttpResult(code = 200, headers = emptyMap(), body = CLIENT_VERSION_STUB, url = url)
            }
            val recorded = bodies.getOrNull(calls)
            check(recorded != null) { "kayıt bitti: ${calls + 1}. istek için yanıt yok" }
            calls += 1
            return HttpResult(code = 200, headers = emptyMap(), body = recorded, url = url)
        }

        private companion object {
            /** `YoutubeParsingHelper` istemci sürümünü buradan okuyor. */
            val CLIENT_VERSION_STUB: ByteArray =
                ("<html><script>var ytInitialData = {\"responseContext\":{\"serviceTrackingParams\":" +
                    "[{\"service\":\"CSI\",\"params\":[{\"key\":\"cver\",\"value\":\"2.20261210.10.00\"}]}]}};" +
                    "</script></html>").toByteArray()
        }
    }

    private fun fetcher() = ReplayFetcher(
        listOf(fixture("channel-1"), fixture("channel-2")),
    )

    private fun fixture(name: String): ByteArray =
        checkNotNull(javaClass.getResourceAsStream("/live/$name.json")) { "live/$name.json yok" }
            .use { it.readBytes() }

    @Test
    fun `canli sekmesi kayitli yanittan ayristirilir ve satirlar canli isaretlenir`() {
        val f = fetcher()
        val live = NewPipeContentSource(f).channelLive(skyNews)

        assertAll(
            // İki istek: kanal sayfası + canlı sekmesi (kanal listeleri yoluyla aynı).
            { assertEquals(2, f.calls) },
            { assertTrue(live.isNotEmpty(), "canlı satır yok") },
            // **Hepsi** canlı: sekmeye düşen geçmiş/upcoming yayınlar süzülüyor.
            { assertTrue(live.all { it.isLive }, "canlı olmayan satır: $live") },
            {
                val first = live.first()
                assertEquals("53SxFKpbKDE", first.videoId.value)
                assertEquals(skyNews, first.channelId)
                assertEquals("Watch Sky News live", first.title)
            },
        )
    }

    @Test
    fun `canli sekmesi listeleme yolunu (channelUploads) degistirmez`() {
        // Sekme ayrımı kanal akışını bozmamalı: canlı yayın **Videolar** sekmesinde de
        // (orada da) görünüyor ya da görünmüyor, ama liste kırılmıyor.
        val uploads = NewPipeContentSource(fetcher()).channelUploads(skyNews, cursor = null)

        assertTrue(uploads.items.isNotEmpty(), "kanal akışı boş")
    }
}
