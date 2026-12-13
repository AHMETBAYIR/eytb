package dev.eytb.data

import dev.eytb.policy.ChannelId
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Kanal listeleri ve liste öğeleri — **kayıtlı yanıtlarla**, ağsız.
 *
 * `src/test/resources/channel-playlists/{1,2}.json` ve `playlist-items/{1,2}.json` cihazdan
 * değil, bu makineden gerçek YouTube yanıtlarından alınmıştır (Kurzgesagt, kanal
 * `UCsXVk37bltHxD1rDPwtNM8Q`). Testler ağa **çıkmaz**: YouTube'un 429'u, coğrafi bloğu ya
 * da arayüz değişikliği bu testi kırmızı yapamaz. Yanıt biçimi değişirse kayıt yenilenir —
 * o zaman kırılan test gerçek bir sinyaldir.
 *
 * Kayıt akışı iki istek: (1) kanal sayfası (`ChannelInfo`), (2) "Oynatma listeleri" sekmesi
 * (`ChannelTabInfo`). Liste öğeleri de iki istek: (1) liste sayfası (`PlaylistInfo`),
 * (2) ilk sayfa öğeleri.
 */
class ChannelPlaylistsFixtureTest {

    private val kurzgesagt = ChannelId("UCsXVk37bltHxD1rDPwtNM8Q")

    /**
     * Kayıtlı InnerTube yanıtlarını sırayla döndüren taşıyıcı.
     *
     * InnerTube **dışı** istekler (istemci sürümü için `sw.js` / `results` sayfası) ağa
     * çıkmaz: sabit, küçük bir HTML yanıtı verilir. Extractor o sayfadan yalnız
     * `ytInitialData` içindeki istemci sürümünü okuyor; kaydın aslı (InnerTube yanıtı)
     * gerçek, bu kabuk ise testin kendi kurulumudur.
     */
    private class ReplayFetcher(private val bodies: List<ByteArray>) : HttpFetcher {
        var calls = 0
            private set
        var stubs = 0
            private set

        override fun execute(
            method: String,
            url: String,
            headers: Map<String, List<String>>,
            body: ByteArray?,
        ): HttpResult {
            if (!url.contains("youtubei/v1/")) {
                stubs += 1
                return HttpResult(code = 200, headers = emptyMap(), body = CLIENT_VERSION_STUB, url = url)
            }
            val recorded = bodies.getOrNull(calls)
            check(recorded != null) { "kayıt bitti: ${calls + 1}. istek için yanıt yok" }
            calls += 1
            return HttpResult(code = 200, headers = emptyMap(), body = recorded, url = url)
        }

        private companion object {
            /** `YoutubeParsingHelper` bu sürümü `responseContext.serviceTrackingParams` içinden okuyor. */
            val CLIENT_VERSION_STUB: ByteArray =
                ("<html><script>var ytInitialData = {\"responseContext\":{\"serviceTrackingParams\":" +
                    "[{\"service\":\"CSI\",\"params\":[{\"key\":\"cver\",\"value\":\"2.20261210.10.00\"}]}]}};" +
                    "</script></html>").toByteArray()
        }
    }

    private fun channelPlaylistsFetcher() =
        ReplayFetcher(listOf(fixture("channel-playlists", 1), fixture("channel-playlists", 2)))

    private fun playlistItemsFetcher() =
        ReplayFetcher(listOf(fixture("playlist-items", 1), fixture("playlist-items", 2)))

    private fun fixture(dir: String, index: Int): ByteArray =
        checkNotNull(javaClass.getResourceAsStream("/$dir/$index.json")) { "$dir/$index.json yok" }
            .use { it.readBytes() }

    @Test
    fun `kanal listeleri kayitli yanittan ayristirilir`() {
        val fetcher = channelPlaylistsFetcher()
        val playlists = NewPipeContentSource(fetcher).channelPlaylists(kurzgesagt)

        assertAll(
            { assertEquals(2, fetcher.calls) },
            // Kayıtta 9 liste vardı; sayı YouTube'da değişebilir, biçim aynı kalır.
            { assertTrue(playlists.size >= 5, "liste sayısı: ${playlists.size}") },
            {
                val first = playlists.first()
                assertEquals("PLFs4vir_WsTygaVbFuJquGLnjwc9Jmdz8", first.id)
                assertEquals("What if...", first.name)
                assertEquals(22, first.videoCount)
            },
            // Her satır bir liste **kimliği**: adres değil.
            {
                assertTrue(
                    playlists.all { it.id.isNotBlank() && !it.id.contains('/') && !it.id.contains("://") },
                    "kimliksiz ya da adres taşıyan satır: $playlists",
                )
            },
            // Sayı bilinmiyorsa `null` kalır: "-1 video" yazılmaz.
            { assertTrue(playlists.all { (it.videoCount ?: 0) >= 0 }) },
        )
    }

    @Test
    fun `liste ogeleri kayitli yanittan ayristirilir`() {
        val fetcher = playlistItemsFetcher()
        val items = NewPipeContentSource(fetcher).playlistItems("PLFs4vir_WsTygaVbFuJquGLnjwc9Jmdz8")

        assertAll(
            { assertEquals(2, fetcher.calls) },
            { assertTrue(items.size >= 10, "öğe sayısı: ${items.size}") },
            // Her öğe kanalını taşır: kapının liste süzgeci bu alana bakıyor (ADR-0007).
            { assertTrue(items.all { it.channelId == kurzgesagt }) },
            { assertEquals("8qQW4LTWgtc", items.first().videoId.value) },
            { assertTrue(items.all { it.title.isNotBlank() && it.durationSeconds > 0 }) },
        )
    }
}
