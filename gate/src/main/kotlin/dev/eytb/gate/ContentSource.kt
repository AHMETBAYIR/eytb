package dev.eytb.gate

import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId

/**
 * Oynatılabilir akış adresleri. `channelId` burada taşınır çünkü **içerik kapısı**'nın
 * kararını verebilmesi için videonun hangi kanala ait olduğunu bilmesi gerekir —
 * ve bu bilgi yalnızca kaynaktan gelebilir.
 */
data class VideoStreams(
    val videoId: VideoId,
    val channelId: ChannelId,
    val title: String,
    val durationSeconds: Long,
    val audioUrl: String,
    val videoUrl: String,
)

/** Akışta/arama sonucunda görünen video özeti. */
data class VideoSummary(
    val videoId: VideoId,
    val channelId: ChannelId,
    val title: String,
    val durationSeconds: Long,
    val thumbnailUrl: String?,
    /**
     * Shorts mu? **`null` = bilinmiyor.**
     *
     * `false` "bilinmiyor" anlamına gelmez: kanal akışı ve ilgili videolar `lockupViewModel`
     * üzerinden ayrıştırılıyor ve o yolda `isShortFormContent()` override edilmemiş,
     * yani arayüz varsayılanı `false` dönüyor — shorts olsalar bile. Bu yüzden burada üç
     * değer var. `true` yalnızca gerçekten teyit edildiğinde yazılır.
     */
    val isShort: Boolean?,
)

/** Kanal künyesi; **ebeveyn modu**'nda kanal eklerken kullanılır. */
data class ChannelSummary(
    val channelId: ChannelId,
    val name: String,
    val avatarUrl: String?,
)

/**
 * Kanal akışı için opak imleç. İçeriği kaynağa aittir; eytb yorumlamaz.
 *
 * Var olma sebebi: InnerTube sayfalama **continuation token**'ı ile yürür, sayfa
 * numarasıyla değil. `page = 5` demek beş istek harcayıp yine token'ı bilmemek demektir.
 */
class UploadsCursor(
    val url: String,
    val ids: List<String>,
    val token: ByteArray,
)

/** Bir kanal akışı sayfası. */
data class UploadsPage(
    val items: List<VideoSummary>,
    /** `null` ise kanalın sonuna gelindi. */
    val next: UploadsCursor?,
    /** Sayfa kısmen ayrıştırıldı: öğeler var ama hatalar da var. */
    val degraded: Boolean = false,
)

/**
 * İçeriğe giden **tek** arayüz.
 *
 * Uygulamanın hiçbir yeri extractor'a doğrudan dokunmaz; her içerik okuması buradan
 * geçer ve gerçek uygulamanın üstünde [GatedContentSource] durur (ADR-0001). Bu
 * arayüzün extractor'dan bağımsız olması bilinçlidir: kapı, Android'siz test edilebilsin.
 */
interface ContentSource {

    /**
     * Bir kanalın videoları. `cursor = null` ilk sayfayı ister.
     *
     * İmleç tabanlıdır çünkü kaynak continuation token'ı kullanıyor; sayfa numarası
     * ile ifade edilemez.
     */
    fun channelUploads(channel: ChannelId, cursor: UploadsCursor? = null): UploadsPage

    /** Kanalın en son videoları — ilk sayfa, tek istek. Akış ekranı bunu kullanır. */
    fun latestUploads(channel: ChannelId, max: Int = 30): List<VideoSummary>

    /** Bir videonun oynatılabilir akışları. */
    fun streams(video: VideoId): VideoStreams

    /** Bir videoyla ilgili videolar. */
    fun related(video: VideoId): List<VideoSummary>

    /** Kanalı handle/URL ile çözer — **ebeveyn modu**: kanal allowlist'e eklemek için. */
    fun resolveChannel(handleOrUrl: String): ChannelSummary?

    /** Kanalı adla arar — **ebeveyn modu**: kanal allowlist'e eklemek için. */
    fun searchChannels(query: String): List<ChannelSummary>
}
