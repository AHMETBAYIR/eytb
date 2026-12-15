package dev.eytb

import dev.eytb.gate.ChannelFeed
import dev.eytb.gate.FeedVideo
import dev.eytb.policy.ChannelId
import java.io.IOException
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Ticket 25 — **Kanallar sekmesi tazelik probu**: önce RSS, yoksa extractor yedeği.
 *
 * Cihazda ölçülen maliyet: eski yol her kanal için `latestUploads(id, max = 1)` çağırıyordu
 * (`ChannelInfo.getInfo` + `ChannelTabInfo.getInfo`, yüzlerce KB / birden çok istek). Yeni
 * yol aynı bilgiyi (son videonun `publishedAt`'i) RSS akışından tek istekle okuyor (~5 KB);
 * akış yoksa/boşsa eski yol **aynen** yedek olarak kalıyor ki RSS kesintisi ekranı bozmasın.
 *
 * Bu testler saf sınıfı ([ChannelFreshnessProbe]) sınar: Compose, Android ve ağ yok.
 */
class ChannelFreshnessProbeTest {

    private val channel = ChannelId("UC4QobU6STFB0P71PMvOGN5A")
    private val rssInstant = Instant.parse("2026-12-01T10:00:00Z")
    private val fallbackInstant = Instant.parse("2026-11-20T08:00:00Z")

    private fun feedOf(vararg videos: FeedVideo): ChannelFeed =
        ChannelFeed(channelId = channel.value, title = "Jawed", videos = videos.toList())

    private fun video(publishedAt: Instant?): FeedVideo =
        FeedVideo(videoId = "jNQXAC9IVRw", title = "Me at the zoo", publishedAt = publishedAt)

    @Test
    fun `rss varsa latestUploads hic cagrilmaz`() {
        var fallbackCalls = 0
        val probe = ChannelFreshnessProbe(
            feed = { feedOf(video(rssInstant)) },
            fallback = { fallbackCalls++; fallbackInstant },
        )

        val result = probe.probe(channel)

        assertTrue(result.isSuccess, "RSS varken prob başarısız: ${result.exceptionOrNull()}")
        assertEquals(rssInstant, result.getOrNull())
        assertEquals(0, fallbackCalls, "RSS varken extractor yedeği çağrıldı")
    }

    @Test
    fun `rss yoksa latestUploads yedegine duser`() {
        var fallbackCalls = 0
        val probe = ChannelFreshnessProbe(
            feed = { null },
            fallback = { fallbackCalls++; fallbackInstant },
        )

        val result = probe.probe(channel)

        assertTrue(result.isSuccess, "RSS yokken yedek başarısız: ${result.exceptionOrNull()}")
        assertEquals(fallbackInstant, result.getOrNull())
        assertEquals(1, fallbackCalls, "RSS yokken extractor yedeği bir kez çağrılmadı")
    }

    @Test
    fun `rss bos videolista donerse latestUploads yedegine duser`() {
        // Kanal var ama hiç video yok: RSS `videos = emptyList()` döner. Bu bir tazelik
        // cevabı değil ("son video" yok) — eski yol denenir, ekran hata saymaz.
        var fallbackCalls = 0
        val probe = ChannelFreshnessProbe(
            feed = { feedOf() },
            fallback = { fallbackCalls++; fallbackInstant },
        )

        val result = probe.probe(channel)

        assertTrue(result.isSuccess, "boş RSS yedeği hata yaptı: ${result.exceptionOrNull()}")
        assertEquals(fallbackInstant, result.getOrNull())
        assertEquals(1, fallbackCalls, "boş RSS'te extractor yedeği çağrılmadı")
    }

    @Test
    fun `ikisi de yoksa hata sayilir`() {
        // RSS `null` (ağ/HTTP/ayrıştırma hatası) ve yedek extractor da atarsa: bugünkü
        // semantikle aynı — `Result.failure` → `failures++`, `stale = true`, anlık görüntü.
        val boom = IOException("ağ yok")
        val probe = ChannelFreshnessProbe(
            feed = { null },
            fallback = { throw boom },
        )

        val result = probe.probe(channel)

        assertTrue(result.isFailure, "RSS de yedek de yokken başarı sayıldı: ${result.getOrNull()}")
        assertEquals(boom, result.exceptionOrNull())
    }

    @Test
    fun `rss yeni videonun tarihi yoksa null doner ve yedek cagrilmaz`() {
        // Canlı yayın gibi tarihi bilinmeyen tek öğe: uydurma an yazılmaz, ama RSS cevabı
        // var — ağır extractor yedeği boşa çağrılmaz; `null` başarı olarak döner.
        var fallbackCalls = 0
        val probe = ChannelFreshnessProbe(
            feed = { feedOf(video(publishedAt = null)) },
            fallback = { fallbackCalls++; fallbackInstant },
        )

        val result = probe.probe(channel)

        assertTrue(result.isSuccess, "tarihsiz RSS hata sayıldı: ${result.exceptionOrNull()}")
        assertNull(result.getOrNull())
        assertEquals(0, fallbackCalls, "tarihsiz RSS'te extractor yedeği çağrıldı")
    }

    @Test
    fun `extractor bos liste donerse hata degil null`() {
        // Bugünkü `latestUploads(...).firstOrNull()?.uploadedAt` semantiği: boş liste
        // istisna değil, `null` tarih demektir (ekran `stale = true` yapmaz).
        var fallbackCalls = 0
        val probe = ChannelFreshnessProbe(
            feed = { null },
            fallback = { fallbackCalls++; null },
        )

        val result = probe.probe(channel)

        assertTrue(result.isSuccess, "boş extractor sonucu hata sayıldı: ${result.exceptionOrNull()}")
        assertNull(result.getOrNull())
        assertEquals(1, fallbackCalls)
    }

    @Test
    fun `rss atarsa hata sayilir ve yedek cagrilmaz`() {
        // Sözleşme gereği `ChannelFeedSource.feed` istisna atmaz (hata = `null`). Atarsa
        // bu bir arıza işaretidir; sessizce extractor'a düşüp ikinci kez yüklenmez.
        var fallbackCalls = 0
        val probe = ChannelFreshnessProbe(
            feed = { throw IOException("rss bozuk") },
            fallback = { fallbackCalls++; fallbackInstant },
        )

        val result = probe.probe(channel)

        assertTrue(result.isFailure, "RSS istisnası başarı sayıldı: ${result.getOrNull()}")
        assertEquals(0, fallbackCalls, "RSS istisnasından sonra extractor yedeği çağrıldı")
    }
}
