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
 *
 * ## yt-dlp ile karşılaştırma: `bestvideo*+bestaudio/best`
 *
 * yt-dlp'nin varsayılan format seçimi tam olarak mux'u normal yol yapıyor
 * (`yt_dlp/YoutubeDL.py:2345-2347`): `bestvideo*+bestaudio/best`. Yıldızın anlamı
 * "video **ve** ses içeren bir format da olabilir" — varsa tek dosya tercih edilir,
 * yoksa ayrı iki iz indirilip birleştirilir. YouTube'da ayrı iki iz **zorunlu**
 * (ölçüldü: `getVideoStreams()` 0 döner, ticket-07 §1.1), yani yt-dlp de bu sitede
 * her zaman birleştirme yolundan gidiyor.
 *
 * Neden bu kuralı birebir almadık: `:gate`'in `VideoStreams` DTO'su **her zaman** bir
 * ses ve bir video parçası taşıyor (ticket 07, dondurulmuş arayüz). "Muxed format varsa
 * onu seç" dalı bu DTO'da ifade edilemez; eklemek `:gate`'i değiştirmek olurdu. Pratikte
 * kayıp yok: extractor bu videolarda muxed akış sunmuyor. Ekstrapolatör ileride muxed akış
 * vermeye başlarsa, doğru yer `DownloadSpec` değil `:gate` DTO'sudur.
 */
data class DownloadSpec(
    val videoId: VideoId,
    val channelId: ChannelId,
    val title: String,
    val durationSeconds: Long,
    val video: StreamTrack,
    val audio: StreamTrack,
    /**
     * DVR kaydının **video** parça planı (ticket 43); normal videoda `null`.
     *
     * Bayt aralığı varken plan yoktur; ikisi asla birlikte bulunmaz ([segmented]).
     */
    val videoSegments: SegmentPlan? = null,
    /** DVR kaydının **ses** parça planı; normal videoda `null`. */
    val audioSegments: SegmentPlan? = null,
) {

    /** Parçalar hâlinde mi iniyor (DVR)? `false` = bayt aralığıyla tek dosya. */
    val segmented: Boolean get() = videoSegments != null || audioSegments != null

    /** `kind` parçasının planı; bayt aralıklı videoda `null`. */
    fun segmentsFor(kind: TrackKind): SegmentPlan? = when (kind) {
        TrackKind.VIDEO -> videoSegments
        TrackKind.AUDIO -> audioSegments
    }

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
        check(track.hasByteRanges) {
            "${videoId.value}: ${kind.name} parçası bayt aralığı taşımıyor — " +
                "DVR'da parça planı kullanılır ([segmentsFor])"
        }
        return RangeDownloader.TrackRequest(
            url = track.url,
            // `from` aralıkların varlığını doğruluyor (`hasByteRanges`): burada okunan değerler
            // kesin, ama tip hâlâ `ByteRange?` olduğu için açıkça daraltılıyor — `!!` değil,
            // çünkü "hangi parça" bilgisi hata metnine girsin.
            initRange = checkNotNull(track.initRange) { "${videoId.value}: init aralığı yok" },
            indexRange = checkNotNull(track.indexRange) { "${videoId.value}: index aralığı yok" },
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
         *
         * **Canlı yayın indirilemez** (ticket 37): akış bitmez, numaralı parça akışıdır.
         * Düğme arayüzde hiç **sunulmuyor** ([dev.eytb.gate.VideoStreams.downloadable] →
         * `VideoQuickActionsBottomSheet`); buradaki ret ikinci savunma: yüzey unutsa bile
         * bozuk bir dosya üretilmiyor.
         *
         * **DVR indirilebilir** (ticket 43): yayın bitti, parça numaraları sabit — plan
         * manifestten kuruluyor ([DvrSegments]). OTF gibi parça sayısı bilinmeyen segment
         * akışları hâlâ reddediliyor: eksik parçalarla yarım bir MP4 üretmek, hiç
         * indirmemekten kötü olurdu.
         */
        fun from(streams: VideoStreams): DownloadSpec {
            require(!streams.isLive) {
                "${streams.videoId.value}: canlı yayın indirilemez — akış biter, indirilecek dosya yok"
            }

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

            // ---- DVR: bayt aralığı yok, numaralı parçalar var (ticket 43) ------------------
            if (!video.hasByteRanges || !audio.hasByteRanges) {
                require(streams.isDvr) {
                    "${streams.videoId.value}: segment tabanlı akış indirilemez " +
                        "(video ${video.initRange}/${video.indexRange}, ses ${audio.initRange}/${audio.indexRange})"
                }

                val videoPlan = DvrSegments.planOf(
                    manifest = streams.videoDashManifest,
                    bitrateBps = video.bitrate,
                    durationSeconds = streams.durationSeconds,
                )
                val audioPlan = DvrSegments.planOf(
                    manifest = streams.audioDashManifest,
                    bitrateBps = audio.bitrate,
                    durationSeconds = streams.durationSeconds,
                )
                require(videoPlan != null && audioPlan != null) {
                    "${streams.videoId.value}: DVR manifesti parça planı vermedi " +
                        "(video ${videoPlan != null}, ses ${audioPlan != null}) — indirme başlatılmadı"
                }

                return DownloadSpec(
                    videoId = streams.videoId,
                    channelId = streams.channelId,
                    title = streams.title,
                    durationSeconds = streams.durationSeconds,
                    video = video,
                    audio = audio,
                    videoSegments = videoPlan,
                    audioSegments = audioPlan,
                )
            }

            // `hasByteRanges` doğrulandıktan sonra aralıklar kesin: `require` ile sözleşme
            // daraltılıyor, `!!` ile değil (hata metni "neden"i söylüyor).
            val videoInit = requireNotNull(video.initRange)
            val videoIndex = requireNotNull(video.indexRange)
            val audioInit = requireNotNull(audio.initRange)
            val audioIndex = requireNotNull(audio.indexRange)

            require(videoInit.start == 0L) {
                "${streams.videoId.value}: video init $videoInit sıfırdan başlamıyor"
            }
            require(audioInit.start == 0L) {
                "${streams.videoId.value}: ses init $audioInit sıfırdan başlamıyor"
            }
            require(videoIndex.start > videoInit.endInclusive) {
                "${streams.videoId.value}: video index $videoIndex init ile çakışıyor"
            }
            require(audioIndex.start > audioInit.endInclusive) {
                "${streams.videoId.value}: ses index $audioIndex init ile çakışıyor"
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
