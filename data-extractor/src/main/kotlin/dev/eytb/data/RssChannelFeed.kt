package dev.eytb.data

import dev.eytb.gate.ChannelFeed
import dev.eytb.gate.ChannelFeedParser
import dev.eytb.gate.ChannelFeedSource
import dev.eytb.policy.ChannelId

/**
 * [ChannelFeedSource]'un gerçek uygulaması: **tek** GET, extractor yok.
 *
 * `https://www.youtube.com/feeds/videos.xml?channel_id=UC…` — YouTube'un herkese açık
 * Atom akışı. InnerTube istemci matrisi, PO token, `StreamInfo` çözümü, DASH: hiçbiri
 * bu yolda yok. Ölçü: kanal başına ~5 KB ve tek istek (ticket 29).
 *
 * ## Neden burada, `:gate`'te değil
 *
 * `:gate` Android'siz **ve ağsız** kalır (kapı testleri ağ olmadan koşar). Taşıyıcı
 * [HttpFetcher] bu modülde yaşıyor, dolayısıyla RSS de burada: yeni bir ağ yığını
 * **yok**, aynı `HttpsFetcher`/Cronet uygulaması kullanılıyor (ticket 29 maddesi).
 *
 * ## Hata sessizce `null`
 *
 * Tazelik bir iyileştirmedir: akış alınamazsa tarama yine çalışır, yalnız "yeni video
 * var mı?" sorusu cevapsız kalır. Bu yüzden ağ/HTTP/ağrıştırma hataları istisna olarak
 * **dışarı çıkmaz** — çağıran `null` görür ve tam taramaya düşer. Aksi hâlde bir RSS
 * kesintisi indekslemeyi tamamen durdururdu.
 */
class RssChannelFeed(
    private val fetcher: HttpFetcher,
    /** Testte kayıtlı yanıtı beslemek için; üründe YouTube sabiti. */
    private val baseUrl: String = FEED_URL,
) : ChannelFeedSource {

    override fun feed(channel: ChannelId): ChannelFeed? {
        // Kanal kimliği `UC…` değilse tek istek bile atılmaz: akış UC bekliyor.
        if (!channel.value.startsWith("UC")) return null

        val result = runCatching {
            fetcher.execute(
                method = "GET",
                url = "$baseUrl?channel_id=${channel.value}",
                headers = mapOf("Accept" to listOf("application/atom+xml, application/xml;q=0.9")),
                body = null,
            )
        }.getOrNull() ?: return null

        if (result.code !in 200..299 || result.body.isEmpty()) return null
        return ChannelFeedParser.parse(String(result.body, Charsets.UTF_8))
    }

    companion object {
        const val FEED_URL: String = "https://www.youtube.com/feeds/videos.xml"
    }
}
