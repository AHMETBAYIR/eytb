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
    val isShort: Boolean,
)

/** Kanal künyesi; **ebeveyn modu**'nda kanal eklerken kullanılır. */
data class ChannelSummary(
    val channelId: ChannelId,
    val name: String,
    val avatarUrl: String?,
)

/**
 * İçeriğe giden **tek** arayüz.
 *
 * Uygulamanın hiçbir yeri extractor'a doğrudan dokunmaz; her içerik okuması buradan
 * geçer ve gerçek uygulamanın üstünde [GatedContentSource] durur (ADR-0001). Bu
 * arayüzün extractor'dan bağımsız olması bilinçlidir: kapı, Android'siz test edilebilsin.
 */
interface ContentSource {

    /** Bir kanalın son videoları. */
    fun channelUploads(channel: ChannelId, page: Int): List<VideoSummary>

    /** Bir videonun oynatılabilir akışları. */
    fun streams(video: VideoId): VideoStreams

    /** Bir videoyla ilgili videolar. */
    fun related(video: VideoId): List<VideoSummary>

    /** Kanalı handle/URL ile çözer — **ebeveyn modu**: kanal allowlist'e eklemek için. */
    fun resolveChannel(handleOrUrl: String): ChannelSummary?

    /** Kanalı adla arar — **ebeveyn modu**: kanal allowlist'e eklemek için. */
    fun searchChannels(query: String): List<ChannelSummary>
}
