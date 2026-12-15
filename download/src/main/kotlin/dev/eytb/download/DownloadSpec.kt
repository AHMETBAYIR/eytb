package dev.eytb.download

import dev.eytb.gate.DownloadOption
import dev.eytb.gate.StreamTrack
import dev.eytb.gate.VideoStreams
import dev.eytb.policy.ChannelId
import dev.eytb.policy.LogRef
import dev.eytb.policy.VideoId

/**
 * İndirilecek **çift**: bir ses, bir video parçası. Seçim yapılmaz, doğrulanır.
 *
 * Seçim (hangi itag) `:data-extractor`'da `TrackSelector` ile yapıldı ve `:gate`
 * DTO'sunda geldi. Burada yalnızca "bu çift **indirilebilir mi**" sorusu var.
 *
 * ## ADR-0010: mux yok, konteyner kısıtı yok
 *
 * Eskiden bu sınıf **MP4 çifti** istiyordu: mux hedefi MP4 olduğu için webm/VP9+Opus çifti
 * reddediliyordu. Bu, YouTube'un DVR kayıtlarını hiç indirememek demekti (ölçüldü: 5 bitmiş
 * yayında 5 `vp9`, 0 `avc1`). Artık indirme bir **iz demetidir**: iki iz iki dosyaya yazılır,
 * oynatıcı onları `MergingMediaSource` ile birleştirir. Yani konteyner seçimi indirmeyi
 * kısıtlamaz; mp4+mp4, webm+webm ya da karışık — hangisi gelirse.
 *
 * Kalan kontroller sözleşme kontrolleridir, format tercihi değil: video parçası video-only
 * ve **video tipinde** (`video/…`), ses parçası ses tipinde (`audio/…`) olmalı. Yanlış
 * etiketli bir çift, indirilip oynatılamayan bir dosya üretirdi; sessiz "en iyi çaba" yok,
 * hata fırlatılır.
 */
data class DownloadSpec(
    val videoId: VideoId,
    val channelId: ChannelId,
    val title: String,
    val durationSeconds: Long,
    val video: StreamTrack,
    val audio: StreamTrack,
    /** İndirme anında seçilmiş kalite seçeneğinin kimliği (`video-137`); `null` = bildirilmedi. */
    val optionId: String? = null,
    /**
     * DVR kaydının **video** parça planı (ticket 43); normal videoda `null`.
     *
     * Bayt aralığı varken plan yoktur; ikisi asla birlikte bulunmaz ([segmented]).
     */
    val videoSegments: SegmentPlan? = null,
    /** DVR kaydının **ses** parça planı; normal videoda `null`. */
    val audioSegments: SegmentPlan? = null,
    /**
     * Bu indirmenin **iz demeti**: hangi roller inecek (ADR-0010, ticket 33).
     *
     * `[VIDEO, AUDIO]` = video+ses (iki dosya), `[AUDIO]` = yalnız ses (tek dosya).
     * Varsayılan iki izli demet: bu alanı bilmeyen çağrı yerleri (testler, eski kayıtlar)
     * bugünkü davranışı koruyor.
     */
    val kinds: List<TrackKind> = listOf(TrackKind.VIDEO, TrackKind.AUDIO),
) {

    /** Yalnız ses mi iniyor? Tek izli demet (ADR-0010) — mux yok, dosya `.m4a`. */
    val audioOnly: Boolean get() = kinds == listOf(TrackKind.AUDIO)

    /** **Tek dosyalık (muxed)** yedek indirme mi (ADR-0028)? Kaynak zaten muxed progressive. */
    val singleFile: Boolean get() = kinds == listOf(TrackKind.SINGLE)

    /** Parçalar hâlinde mi iniyor (DVR)? `false` = bayt aralığıyla tek dosya. */
    val segmented: Boolean get() = videoSegments != null || audioSegments != null

    /** `kind` parçasının planı; bayt aralıklı videoda `null`. */
    fun segmentsFor(kind: TrackKind): SegmentPlan? = when (kind) {
        TrackKind.VIDEO -> videoSegments
        TrackKind.AUDIO -> audioSegments
        TrackKind.SINGLE -> null
    }

    /** Ebeveyne gösterilecek kalite etiketi: `720p avc1.4d401f`, yalnız seste `yalnız ses mp4a`. */
    val quality: String
        get() = when {
            audioOnly -> buildString {
                append("yalnız ses")
                if (audio.codecs.isNotBlank()) append(' ').append(audio.codecs)
            }

            video.height > 0 -> buildString {
                append("${video.height}p")
                if (video.codecs.isNotBlank()) append(' ').append(video.codecs)
            }

            else -> "bilinmeyen"
        }

    /**
     * İzin **konteyneri** — dosya uzantısını belirler ([TrackContainer]).
     *
     * `StreamTrack.mimeType`'tan türetiliyor: kayıtta ayrı bir alan tutmak, iki kaynağın
     * (mime + konteyner) çelişebileceği yeni bir hata sınıfı açardı.
     */
    fun containerFor(kind: TrackKind): TrackContainer =
        TrackContainer.ofMimeType(trackOf(kind).mimeType)

    fun trackOf(kind: TrackKind): StreamTrack = when (kind) {
        TrackKind.VIDEO -> video
        TrackKind.AUDIO -> audio
        // Tek dosya muxed: dosya `video` StreamTrack'inden gelir (bayt aralığı yok).
        TrackKind.SINGLE -> video
    }

    fun requestFor(kind: TrackKind): RangeDownloader.TrackRequest {
        val track = trackOf(kind)
        check(track.hasByteRanges) {
            "${LogRef.of(videoId.value)}: ${kind.name} parçası bayt aralığı taşımıyor — " +
                "DVR'da parça planı kullanılır ([segmentsFor])"
        }
        return RangeDownloader.TrackRequest(
            url = track.url,
            // `from` aralıkların varlığını doğruluyor (`hasByteRanges`): burada okunan değerler
            // kesin, ama tip hâlâ `ByteRange?` olduğu için açıkça daraltılıyor — `!!` değil,
            // çünkü "hangi parça" bilgisi hata metnine girsin.
            initRange = checkNotNull(track.initRange) { "${LogRef.of(videoId.value)}: init aralığı yok" },
            indexRange = checkNotNull(track.indexRange) { "${LogRef.of(videoId.value)}: index aralığı yok" },
            kind = kind,
        )
    }

    companion object {
        /** Sık kullanılan mime'lar — testler ve sözleşme kontrolleri tek yerden okur. */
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
         *
         * **@param option** popup'ta seçilen satır (`:gate/DownloadOption`, ticket 33).
         * `kind == AUDIO` ise demet **tek izlidir**: yalnız ses iner, video hiç dokunulmaz
         * (ADR-0010 — mux yok, `.m4a` tek dosya). `null` = kaynak seçenek bildirmedi,
         * demet iki izli.
         */
        fun from(streams: VideoStreams, option: DownloadOption? = null): DownloadSpec {
            require(!streams.isLive) {
                "${LogRef.of(streams.videoId.value)}: canlı yayın indirilemez — akış biter, indirilecek dosya yok"
            }

            // **Tek dosyalık (muxed) yedek** (ADR-0028): bayt aralığı yok, ses ayrı iz değil;
            // dosya `progressiveUrl`'den iner. Diğer kontrollerden önce ayrılır.
            if (option?.kind == DownloadOption.Kind.MUXED) {
                val muxedUrl = streams.progressiveUrl?.takeIf { it.isNotBlank() }
                    ?: throw IllegalArgumentException(
                        "${LogRef.of(streams.videoId.value)}: tek dosyalık indirme için progressiveUrl yok",
                    )
                val videoTrack =
                    streams.video.copy(
                        url = muxedUrl,
                        itag = DownloadOption.itagOf(option.id) ?: streams.video.itag,
                        mimeType = "video/mp4",
                        initRange = null,
                        indexRange = null,
                        isVideoOnly = false,
                        height = option.height ?: streams.video.height,
                    )
                return DownloadSpec(
                    videoId = streams.videoId,
                    channelId = streams.channelId,
                    title = streams.title,
                    durationSeconds = streams.durationSeconds,
                    video = videoTrack,
                    audio = streams.audio,
                    optionId = option.id,
                    kinds = listOf(TrackKind.SINGLE),
                )
            }

            val kinds = kindsOf(option)
            val wantsVideo = TrackKind.VIDEO in kinds
            val video = streams.video
            val audio = streams.audio

            // Ses her iki demette de iner: kontrolleri koşulsuz. Video yalnız iki izli
            // demette iniyor, yani yalnız-ses indirmesinde video parçasının etiketi/aralığı
            // **sorulmaz** — indirilmeyecek bir parçayı doğrulamak sahte bir ret üretirdi.
            if (wantsVideo) {
                require(video.isVideoOnly) { "${LogRef.of(streams.videoId.value)}: video parçası video-only değil" }
                // ADR-0010: konteyner serbest (webm dahil), **tip** değil: rolü yanlış etiketlenmiş
                // bir parça indirilir ama oynatılamazdı. (KDoc'lar iç içe yorum tuzağına düşmesin
                // diye `video/…` yazılıyor, `video/*` değil: Kotlin yorumları iç içe geçer.)
                require(video.mimeType.startsWith("video/", ignoreCase = true)) {
                    "${LogRef.of(streams.videoId.value)}: video mimeType ${video.mimeType} — `video/*` gerekli"
                }
            }
            require(!audio.isVideoOnly) { "${LogRef.of(streams.videoId.value)}: ses parçası video-only" }
            require(audio.mimeType.startsWith("audio/", ignoreCase = true)) {
                "${LogRef.of(streams.videoId.value)}: ses mimeType ${audio.mimeType} — `audio/*` gerekli"
            }

            // ---- DVR: bayt aralığı yok, numaralı parçalar var (ticket 43) ------------------
            if ((wantsVideo && !video.hasByteRanges) || !audio.hasByteRanges) {
                require(streams.isDvr) {
                    "${LogRef.of(streams.videoId.value)}: segment tabanlı akış indirilemez " +
                        "(video ${video.initRange}/${video.indexRange}, ses ${audio.initRange}/${audio.indexRange})"
                }

                val videoPlan = if (wantsVideo) {
                    DvrSegments.planOf(
                        manifest = streams.videoDashManifest,
                        bitrateBps = video.bitrate,
                        durationSeconds = streams.durationSeconds,
                    )
                } else {
                    null
                }
                val audioPlan = DvrSegments.planOf(
                    manifest = streams.audioDashManifest,
                    bitrateBps = audio.bitrate,
                    durationSeconds = streams.durationSeconds,
                )
                require(audioPlan != null && (!wantsVideo || videoPlan != null)) {
                    "${LogRef.of(streams.videoId.value)}: DVR manifesti parça planı vermedi " +
                        "(video ${videoPlan != null}, ses ${audioPlan != null}) — indirme başlatılmadı"
                }

                return DownloadSpec(
                    videoId = streams.videoId,
                    optionId = option?.id ?: streams.selectedVideoOption,
                    channelId = streams.channelId,
                    title = streams.title,
                    durationSeconds = streams.durationSeconds,
                    video = video,
                    audio = audio,
                    videoSegments = videoPlan,
                    audioSegments = audioPlan,
                    kinds = kinds,
                )
            }

            // `hasByteRanges` doğrulandıktan sonra aralıklar kesin: `require` ile sözleşme
            // daraltılıyor, `!!` ile değil (hata metni "neden"i söylüyor).
            val audioInit = requireNotNull(audio.initRange)
            val audioIndex = requireNotNull(audio.indexRange)
            require(audioInit.start == 0L) {
                "${LogRef.of(streams.videoId.value)}: ses init $audioInit sıfırdan başlamıyor"
            }
            require(audioIndex.start > audioInit.endInclusive) {
                "${LogRef.of(streams.videoId.value)}: ses index $audioIndex init ile çakışıyor"
            }

            if (wantsVideo) {
                val videoInit = requireNotNull(video.initRange)
                val videoIndex = requireNotNull(video.indexRange)
                require(videoInit.start == 0L) {
                    "${LogRef.of(streams.videoId.value)}: video init $videoInit sıfırdan başlamıyor"
                }
                require(videoIndex.start > videoInit.endInclusive) {
                    "${LogRef.of(streams.videoId.value)}: video index $videoIndex init ile çakışıyor"
                }
            }

            return DownloadSpec(
                videoId = streams.videoId,
                optionId = option?.id ?: streams.selectedVideoOption,
                channelId = streams.channelId,
                title = streams.title,
                durationSeconds = streams.durationSeconds,
                video = video,
                audio = audio,
                kinds = kinds,
            )
        }

        /**
         * Seçilen seçenek → inecek roller. Seçenek yoksa (kaynak bildirmedi) iki izli demet:
         * bugünkü indirme davranışı korunur.
         */
        private fun kindsOf(option: DownloadOption?): List<TrackKind> =
            when (option?.kind) {
                DownloadOption.Kind.AUDIO -> listOf(TrackKind.AUDIO)
                DownloadOption.Kind.MUXED -> listOf(TrackKind.SINGLE)
                else -> listOf(TrackKind.VIDEO, TrackKind.AUDIO)
            }
    }
}
