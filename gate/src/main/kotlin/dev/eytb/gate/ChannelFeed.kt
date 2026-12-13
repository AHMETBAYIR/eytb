package dev.eytb.gate

import dev.eytb.policy.ChannelId
import java.time.Instant
import java.time.OffsetDateTime

/**
 * **RSS tazelik yolu** — tek istek, extractor yok (ticket 29).
 *
 * `https://www.youtube.com/feeds/videos.xml?channel_id=UC…` YouTube'un yayınladığı
 * Atom akışıdır: son ~15 videonun kimliği, başlığı ve yayın anı. InnerTube yok,
 * extractor yok, sayfalama yok — bu yüzden bir kanalın "yeni videosu var mı?"
 * sorusu 1 istek ve ~5 KB ile cevaplanır.
 *
 * ## Bu yol **indeks yazmaz**
 *
 * RSS yalnız **tazelik sinyali**dir: (a) "son videolar" şeridi, (b) tam taramanın
 * başlatılmaya değer olup olmadığı. Videoların indekse yazılması yine
 * [ContentSource.channelUploads] üzerinden gider (ADR-0001) — burada ikinci bir
 * içerik yolu **açılmıyor**, çünkü bu tipten [VideoSummary] üretilmez ve indekse
 * yazılacak bir şey çıkmaz. Başlık burada yalnız gösterim/tanı içindir.
 *
 * ## Neden yalnız kimlik doğrulanır
 *
 * YouTube'un akışında bir öğe ya geçerli 11 karakterlik kimlik taşır ya da
 * (kanal kapanmış/boşsa) öğe hiç yoktur. Kimliği [videoIdPattern]'e uymayan öğe
 * **atılır**: uydurma kimlik, arama indeksinde olmayan bir videoyu "yeni" gösterirdi.
 */
data class FeedVideo(
    val videoId: String,
    /** Akıştaki başlık; boş olabilir (öğe başlıksız geldiyse). */
    val title: String,
    /** Kaynak tarih vermediyse `null` — uydurma an yazılmaz. */
    val publishedAt: Instant?,
)

/** Bir kanalın RSS akışı. */
data class ChannelFeed(
    /** Akışın bildirdiği kanal kimliği (`UC…`); eksikse `null`. */
    val channelId: String?,
    /** Kanal adı (akış başlığı); eksikse `null`. */
    val title: String?,
    /** Yeniden eskiye sıralı videolar. Boş liste "kanalda video yok" demektir. */
    val videos: List<FeedVideo>,
) {
    val newest: FeedVideo? get() = videos.firstOrNull()

    /**
     * Bu akışın gösterdiği ama indekste **olmayan** video kimlikleri.
     *
     * Tam taramanın başlatılmaya değer olup olmadığının kararı: boş liste = "yeni bir şey
     * yok". Bu bir **filtre değil sinyal**dir — akış son ~15 videoyu gösterdiği için
     * "yok" demek "hiç yok" demek değildir; yalnız en yeni pencerede yenilik yoktur.
     */
    fun unseenAmong(known: Set<String>): List<FeedVideo> = videos.filter { it.videoId !in known }
}

/**
 * RSS okuyucusu — **tek metot**, tek istek.
 *
 * `:gate` Android'siz kalır: ağ taşıyıcısı burada yok, implementasyon
 * `:data-extractor`'da (`RssChannelFeed`, `HttpFetcher` ile). Arayüz burada
 * duruyor ki `:app` yalnız bu sözleşmeye bağlansın ve ikinci bir ağ yığını
 * doğmasın (ticket 29: "kendi `HttpFetcher`'ımızdan geçmeli").
 *
 * Hata **istisna** olarak dışarı çıkmaz: kaynak yoksa/bozuksa `null`. Tazelik bir
 * iyileştirmedir, doğruluk şartı değil — bu yüzden yokluğu taramayı durdurmaz.
 */
interface ChannelFeedSource {
    fun feed(channel: ChannelId): ChannelFeed?
}

/**
 * Atom akışını ayrıştırır — saf fonksiyon, ağ yok, Android yok.
 *
 * Neden gerçek bir XML ayrıştırıcı değil: `javax.xml` Android'de var ama API 26'da
 * `DocumentBuilderFactory` + DTD/XXE ayarları (kullanıcıya kapalı olsa bile) bir
 * güvenlik yüzeyi; akışın şeması ise tek düzeyli. Burada `entry` blokları kesiliyor
 * ve üç alan okunuyor. Bozuk giriş **istisna fırlatmaz**: ayrıştırılamayan öğe atlanır,
 * hiç öğe kalmazsa `null` döner (çağıran "tazelik bilinmiyor" varsayar).
 *
 * `media:group` bloğu **kesilip atılıyor**: içinde ikinci bir `<media:title>` var ve
 * naif bir `<title>` araması kanal adını video başlığı sanardı. Aynı tuzak
 * `media:description` içinde kaçışsız `&` benzeri metinler için de geçerli.
 */
object ChannelFeedParser {

    /** YouTube video kimliği: 11 karakter, `[A-Za-z0-9_-]`. */
    private val videoIdPattern = Regex("^[A-Za-z0-9_-]{11}$")

    private const val ENTRY = "<entry>"
    private const val ENTRY_END = "</entry>"

    fun parse(xml: String): ChannelFeed? {
        val head = xml.substringBefore(ENTRY)
        val channelId = tag(head, "yt:channelId")?.let { "UC$it" }?.takeIf { it.length > 2 }
        val title = tag(head, "title")?.let(::unescape)?.takeIf { it.isNotBlank() }

        val videos = buildList {
            var from = 0
            while (true) {
                val start = xml.indexOf(ENTRY, from)
                if (start < 0) break
                val end = xml.indexOf(ENTRY_END, start)
                if (end < 0) break
                val block = stripMedia(xml.substring(start + ENTRY.length, end))
                from = end + ENTRY_END.length

                val id = tag(block, "yt:videoId")?.trim().orEmpty()
                // Tanınmayan kimlik **atlanır**: uydurma kimlik yazmıyoruz.
                if (!videoIdPattern.matches(id)) continue
                add(
                    FeedVideo(
                        videoId = id,
                        title = tag(block, "title")?.let(::unescape)?.trim().orEmpty(),
                        publishedAt = tag(block, "published")?.trim()?.let(::instantOf),
                    ),
                )
            }
        }

        // Ne kanal kimliği ne tek bir öğe: bu bir akış değil.
        if (videos.isEmpty() && channelId == null) return null
        return ChannelFeed(channelId = channelId, title = title, videos = videos)
    }

    /** `<media:group>…</media:group>` — içindeki ikinci başlık gölge yapmasın. */
    private fun stripMedia(entry: String): String {
        val start = entry.indexOf("<media:group>")
        if (start < 0) return entry
        val end = entry.indexOf("</media:group>", start)
        if (end < 0) return entry.substring(0, start)
        return entry.substring(0, start) + entry.substring(end + "</media:group>".length)
    }

    /**
     * Düz (iç içe olmayan) bir etiketin metni; **ilk** eşleşme.
     *
     * `CDATA` bölümü destekli: YouTube başlıklarda kaçışlı metin gönderiyor ama akış
     * biçimi değişirse ayrıştırıcı sessizce boş başlık üretmesin.
     */
    private fun tag(block: String, name: String): String? {
        val open = "<$name>"
        val close = "</$name>"
        val start = block.indexOf(open) // `<media:title>` bu dizgeyle eşleşmez
        if (start < 0) return null
        val end = block.indexOf(close, start)
        if (end < 0) return null
        val raw = block.substring(start + open.length, end)
        return raw.removeSurrounding("<![CDATA[", "]]>")
    }

    /** Beş XML varlığı + sayısal referanslar. Bilinmeyen varlık **olduğu gibi** kalır. */
    private fun unescape(text: String): String {
        if (!text.contains('&')) return text
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c != '&') {
                out.append(c)
                i += 1
                continue
            }
            val end = text.indexOf(';', i)
            if (end < 0) {
                out.append(c)
                i += 1
                continue
            }
            val entity = text.substring(i + 1, end)
            val replacement = when {
                entity == "amp" -> "&"
                entity == "lt" -> "<"
                entity == "gt" -> ">"
                entity == "quot" -> "\""
                entity == "apos" -> "'"
                entity.startsWith("#x") || entity.startsWith("#X") ->
                    entity.drop(2).toIntOrNull(16)?.let { codePoint -> String(Character.toChars(codePoint)) }
                entity.startsWith("#") ->
                    entity.drop(1).toIntOrNull()?.let { codePoint -> String(Character.toChars(codePoint)) }
                else -> null
            }
            if (replacement == null) {
                out.append(c)
                i += 1
            } else {
                out.append(replacement)
                i = end + 1
            }
        }
        return out.toString()
    }

    /** `2005-04-24T03:31:52+00:00` → `Instant`. Ayrıştırılamazsa `null` (uydurma an yok). */
    private fun instantOf(text: String): Instant? =
        runCatching { OffsetDateTime.parse(text).toInstant() }
            .recoverCatching { Instant.parse(text) }
            .getOrNull()
}
