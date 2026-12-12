package dev.eytb.download

import dev.eytb.gate.StreamTrack
import dev.eytb.gate.VideoStreams
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId

/**
 * İndirilecek **çift**: bir ses, bir video parçası. Seçim yapılmaz, doğrulanır.
 *
 * Seçim (hangi itag) `:data-extractor`'da `TrackSelector` ile yapıldı ve `:gate`
 * DTO'sunda geldi. Burada yalnızca "bu çift mux'lanabilir mi" sorusu var: araştırma §1.0
 * seçim kuralını `(yükseklik, mime, codec)` üçlüsüne bağlıyor ve **webm çifti asla
 * karıştırılmamalı** — MP4 konteynerine VP9/Opus yazmak destekli ama VLC/eski cihaz
 * uyumu düşük, ve `Transformer`'ın MP4 muxer'ında kodek kapsamı daralır.
 *
 * Kural fail-closed: uygun olmayan çift **indirilmez**, hata fırlatılır. Sessizce "en
 * iyi çaba" ile indirmek, mux aşamasında anlaşılmaz bir hata üretirdi.
 */
data class DownloadSpec(
    val videoId: VideoId,
    val channelId: ChannelId,
    val title: String,
    val durationSeconds: Long,
    val video: StreamTrack,
    val audio: StreamTrack,
) {

    /** Ebeveyne gösterilecek kalite etiketi: `720p avc1.4d401f`. */
    val quality: String
        get() = buildString {
            append(if (video.height > 0) "${video.height}p" else "bilinmeyen")
            if (video.codecs.isNotBlank()) append(' ').append(video.codecs)
        }

    fun requestFor(kind: TrackKind): RangeDownloader.TrackRequest {
        val track = when (kind) {
            TrackKind.VIDEO -> video
            TrackKind.AUDIO -> audio
        }
        return RangeDownloader.TrackRequest(
            url = track.url,
            initRange = track.initRange,
            indexRange = track.indexRange,
            kind = kind,
        )
    }

    companion object {
        /** `audio/mp4` ve `video/mp4` — mux hedefi MP4 olduğu için ikisi de MP4 olmalı. */
        const val MP4_AUDIO = "audio/mp4"
        const val MP4_VIDEO = "video/mp4"

        /**
         * `VideoStreams` → [DownloadSpec]. Kapıdan geçmiş akışlar geldiği varsayılır
         * (`GatedContentSource.streams`); burada **izin** kontrolü yok, yalnızca
         * konteyner/aralık tutarlılığı var. İndirme başlatma izni çağıranın işi:
         * `ContentSource.streams` zaten kapıdan geçiyor ve `ContentDenied` fırlatıyor.
         */
        fun from(streams: VideoStreams): DownloadSpec {
            val video = streams.video
            val audio = streams.audio

            require(video.isVideoOnly) { "${streams.videoId.value}: video parçası video-only değil" }
            require(!audio.isVideoOnly) { "${streams.videoId.value}: ses parçası video-only" }
            require(video.mimeType.equals(MP4_VIDEO, ignoreCase = true)) {
                "${streams.videoId.value}: video mimeType ${video.mimeType} — mux için $MP4_VIDEO gerekli"
            }
            require(audio.mimeType.equals(MP4_AUDIO, ignoreCase = true)) {
                "${streams.videoId.value}: ses mimeType ${audio.mimeType} — mux için $MP4_AUDIO gerekli"
            }
            require(video.initRange.start == 0L) {
                "${streams.videoId.value}: video init ${video.initRange} sıfırdan başlamıyor"
            }
            require(audio.initRange.start == 0L) {
                "${streams.videoId.value}: ses init ${audio.initRange} sıfırdan başlamıyor"
            }
            require(video.indexRange.start > video.initRange.endInclusive) {
                "${streams.videoId.value}: video index ${video.indexRange} init ile çakışıyor"
            }
            require(audio.indexRange.start > audio.initRange.endInclusive) {
                "${streams.videoId.value}: ses index ${audio.indexRange} init ile çakışıyor"
            }

            return DownloadSpec(
                videoId = streams.videoId,
                channelId = streams.channelId,
                title = streams.title,
                durationSeconds = streams.durationSeconds,
                video = video,
                audio = audio,
            )
        }
    }
}
