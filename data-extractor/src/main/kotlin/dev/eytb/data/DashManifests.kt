package dev.eytb.data

import dev.eytb.gate.AudioKind
import dev.eytb.gate.ByteRange
import dev.eytb.gate.StreamTrack
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.services.youtube.ItagItem
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.CreationException
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeOtfDashManifestCreator
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubePostLiveStreamDvrDashManifestCreator
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream

/** Bir extractor akışının ürüne giren iki hâli: DTO künyesi ve ondan üretilen DASH manifesti. */
internal class PlayableTrack(val track: StreamTrack, val dashManifest: String)

/**
 * Extractor'ın kendi DASH manifest üreticisinin **tek** çağrı noktası.
 *
 * ## Neden bu yardımcı var
 *
 * YouTube tek bir manifest URL'i vermiyor: `StreamExtractor.getDashMpdUrl()` varsayılanı `""`
 * ve `YoutubeStreamExtractor` onu override etmiyor (v0.27.1; ölçüm:
 * `docs/research/ticket-07-playback.md` §1.1). Elimizde yalnızca **bayt aralığıyla sunulan
 * tek parça dosyalar** var (`206` + `content-range`, itag'li). Bu yüzden manifestin kendisi
 * üretilmeli — ve bunu `YoutubeProgressiveDashManifestCreator` yapıyor; NewPipe'ın üretimdeki
 * yolu da tam olarak bu (`PlaybackResolver.java:455-470`).
 *
 * İmza (v0.27.1 jar'ından `javap` ile doğrulandı):
 * ```
 * public static String fromProgressiveStreamingUrl(String, ItagItem, long) throws CreationException
 * ```
 * Üçüncü parametre **saniye** cinsinden bir yedektir: yalnızca `ItagItem.getApproxDurationMs()`
 * `-1` ise kullanılır. `ItagItem`'ı kendimiz kurmuyoruz; extractor'ın `Stream.getItagItem()`
 * ile verdiği örnek zaten init/index aralıkları, codec, bitrate, fps, sampleRate, dil ve
 * ses rolü ile dolu geliyor. Kendi `ItagItem`'ımızı kursaydık `<Role>`/`lang` bilgisini
 * kaybederdik — DTO bu alanları taşımıyor, taşıması da gerekmiyor.
 *
 * ## Neden DTO'dan değil de extractor akışından üretiliyor
 *
 * Manifest, extractor'ın `ItagItem`'ının *tamamına* ihtiyaç duyuyor (yukarıdaki dil/rol
 * alanları). Dolayısıyla DTO ile manifest **aynı anda**, tek geçişte üretiliyor: ikinci bir
 * extraction (ölçülen maliyet 1.6–1.9 s ve 6 HTTP çağrısı) yok. Üretilen metin
 * [dev.eytb.gate.VideoStreams] içinde taşınır; gerekçesi orada yazılı.
 */
internal object DashManifests {

    /**
     * [stream]'i DTO künyesine çevirir ve o künyeden tek `Representation`'lı MPD metnini üretir.
     *
     * Not: `ItagItem` **mutable** ve extractor onu `ItagInfo` içinde paylaşıyor; burada
     * değiştirmiyoruz, yalnızca okuyoruz.
     *
     * @param isVideoOnly ses akışı için `false`, video akışı için `true`. Muxed akış yok
     *   (`extractor-spike.md`: `getVideoStreams()` 0 döner), yani bu ayrım DTO'da kaybolmamalı.
     * @param durationSecondsFallback `StreamInfo.getDuration()` — yalnızca `approxDurationMs`
     *   bilinmiyorsa kullanılır.
     */
    fun of(
        stream: Stream,
        isVideoOnly: Boolean,
        durationSecondsFallback: Long,
        /** Yalnız ses: AdaptationSet `lang` etiketine yazılacak tam BCP-47 kodu (`zh-Hans`). */
        languageTag: String? = null,
    ): PlayableTrack {
        val itag = checkNotNull(stream.itagItem) {
            "itag künyesi olmayan akış: ${stream.id} — manifest üretilemez"
        }

        val track = StreamTrack(
            url = stream.content,
            itag = itag.id,
            mimeType = required(itag.mimeType(), "mimeType", itag.id),
            codecs = required(itag.codec, "codecs", itag.id),
            bitrate = itag.bitrate,
            durationMs = itag.approxDurationMs.takeIf { it >= 0 },
            // Aralıklar zorunlu: bir VideoStreams varsa oynatılabilir olmalı. Eksik aralıkla
            // DTO üretmek, oynatıcıda "manifest üretilemedi" diye patlayan bir nesne taşımak olurdu.
            initRange = requiredRange(itag.initStart, itag.initEnd, "init", itag.id),
            indexRange = requiredRange(itag.indexStart, itag.indexEnd, "index", itag.id),
            isVideoOnly = isVideoOnly,
            width = itag.width,
            height = itag.height,
            // `fps` alanı v0.27.1'de deprecated; getter'ı kullan (alan gölgelenmesin).
            fps = itag.getFps(),
            sampleRate = itag.sampleRate,
            channels = itag.audioChannels,
        )

        return PlayableTrack(track, withLanguage(manifestOf(track, itag, durationSecondsFallback), languageTag))
    }

    /**
     * Ses manifestinin `AdaptationSet@lang` etiketini **tam BCP-47 koduyla** değiştirir
     * (`zh` → `zh-Hans`). Extractor etiketi `Locale.getLanguage()` ile yazıyor; betik alt
     * etiketi (Hans/Hant) kayboluyordu, iki Çince dublaj menüde aynı görünürdü. Etiket
     * yoksa uydurulmaz, yeniden yazılmaz — extractor ne yazdıysa o kalır.
     */
    internal fun withLanguage(manifest: String, languageTag: String?): String {
        val tag = languageTag?.trim()?.takeIf { it.isNotEmpty() && it != "und" } ?: return manifest
        val pattern = Regex("""(<AdaptationSet\b[^>]*\blang=")[^"]*(")""")
        return if (pattern.containsMatchIn(manifest)) {
            pattern.replaceFirst(manifest, "$1$tag$2")
        } else {
            manifest.replaceFirst("<AdaptationSet", "<AdaptationSet lang=\"$tag\"")
        }
    }

    /**
     * Doğrudan adresli adaptif formatı ([SabrFormatInfo], `url` dolu) [Stream]'e çevirir.
     *
     * `tv_samsung` yanıtındaki `adaptiveFormats` extractor'ın `VideoStream`/`AudioStream`
     * nesnelerinden gelmiyor; manifest üreticisi ise `Stream.itagItem` istiyor. Burada
     * `ItagItem` yanıttaki künyeyle (itag, mime, codec, çözünürlük, fps, bit hızı, init/index
     * aralığı, lastModified/xtags/isDrc) kurulur — uydurma alan yok, olmayan alan varsayılan.
     */
    internal fun adaptiveStream(format: SabrFormatInfo): Stream {
        val mediaFormat = mediaFormatOf(format)
        return AdaptiveStream(
            itag = adaptiveItag(format, mediaFormat),
            url = format.url,
            format = mediaFormat,
        )
    }

    private fun adaptiveItag(format: SabrFormatInfo, mediaFormat: MediaFormat): ItagItem {
        val isVideo = format.mimeType.startsWith("video/", ignoreCase = true)
        val item = ItagItem(
            format.itag,
            if (isVideo) ItagItem.ItagType.VIDEO_ONLY else ItagItem.ItagType.AUDIO,
            mediaFormat,
            if (isVideo) "${format.width}x${format.height}" else null,
            format.fps,
        )
        item.setBitrate(format.bitrate)
        item.setWidth(format.width)
        item.setHeight(format.height)
        item.setFps(format.fps)
        item.setInitStart(format.initRange?.start?.toInt() ?: -1)
        item.setInitEnd(format.initRange?.end?.toInt() ?: -1)
        item.setIndexStart(format.indexRange?.start?.toInt() ?: -1)
        item.setIndexEnd(format.indexRange?.end?.toInt() ?: -1)
        item.setCodec(format.codecs)
        item.setSampleRate(format.audioSampleRate ?: -1)
        item.setAudioChannels(format.audioChannels ?: -1)
        item.setLastModified(format.lastModified ?: ItagItem.LAST_MODIFIED_UNKOWN)
        if (format.xtags != null) item.setXtags(format.xtags)
        if (format.isDrc != null) item.setIsDrc(format.isDrc)
        format.approxDurationMs?.let { item.setApproxDurationMs(it) }
        format.contentLength?.let { item.setContentLength(it) }
        // Ses izi künyesi → MPD `<Role>` (main/dub/description/alternate). `lang` ayrıca
        // `DashManifests.of(languageTag=…)` ile tam BCP-47 koduyla yazılır.
        if (!isVideo) {
            format.audioTrackId?.let { item.setAudioTrackId(it) }
            format.audioTrackName?.let { item.setAudioTrackName(it) }
            when (format.audioKind) {
                AudioKind.ORIGINAL -> item.setAudioTrackType(AudioTrackType.ORIGINAL)
                AudioKind.DUBBED -> item.setAudioTrackType(AudioTrackType.DUBBED)
                AudioKind.DESCRIPTIVE -> item.setAudioTrackType(AudioTrackType.DESCRIPTIVE)
                AudioKind.SECONDARY -> item.setAudioTrackType(AudioTrackType.SECONDARY)
                AudioKind.UNKNOWN -> Unit
            }
        }
        return item
    }

    private fun mediaFormatOf(format: SabrFormatInfo): MediaFormat {
        val mime = format.mimeType.substringBefore(';').trim().lowercase()
        return when (mime) {
            "video/mp4" -> MediaFormat.MPEG_4
            "video/webm" -> MediaFormat.WEBM
            "audio/mp4", "audio/m4a" -> MediaFormat.M4A
            "audio/webm" -> if (format.codecs.contains("opus", ignoreCase = true)) {
                MediaFormat.WEBMA_OPUS
            } else {
                MediaFormat.WEBMA
            }
            else -> MediaFormat.getFromMimeType(mime)
                ?: if (mime.startsWith("video/")) MediaFormat.MPEG_4 else MediaFormat.M4A
        }
    }

    private class AdaptiveStream(
        private val itag: ItagItem,
        url: String,
        format: MediaFormat,
    ) : Stream(
        "itag-${itag.id}",
        url,
        true,
        format,
        DeliveryMethod.PROGRESSIVE_HTTP,
        null,
    ) {
        override fun getItagItem(): ItagItem = itag
    }

    /**
     * Manifesti extractor'ın üreticisine bırakır; başarısızlığı **anlamlı** bir hataya çevirir
     * (çağıran bunu "şu an oynatılamıyor" olarak raporlar, izin reddi olarak değil).
     */
    private fun manifestOf(
        track: StreamTrack,
        itag: ItagItem,
        durationSecondsFallback: Long,
    ): String = manifestFor(track.url, itag, durationSecondsFallback)

    /**
     * Progresif MPD metni: tek `Period`, tek `Representation`, tek `BaseURL`.
     *
     * [of]'ten ayrı duruyor çünkü **ağsız** test edilebilir olması gerekiyor (ticket 25):
     * üretici saf XML kuruyor, ağa çıkmıyor — yalnız extractor'ın `Stream` sarmalayıcısına
     * ihtiyaç duymayan bir giriş noktası yoktu. Bu seam sayesinde birim testi gerçek üreticiyi
     * sahte bir `ItagItem` ile çalıştırıp çıkan metni denetliyor ([DashManifestAudit]).
     */
    internal fun manifestFor(
        url: String,
        itag: ItagItem,
        durationSecondsFallback: Long,
    ): String = try {
        YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(
            url,
            itag,
            durationSecondsFallback,
        )
    } catch (e: CreationException) {
        throw IllegalStateException(
            "itag ${itag.id}: DASH manifesti üretilemedi — ${e.message}",
            e,
        )
    }

    private fun requiredRange(start: Int, end: Int, name: String, itag: Int): ByteRange {
        check(start >= 0 && end >= start) {
            "itag $itag: $name bayt aralığı yok ($start-$end) — DASH manifesti üretilemez"
        }
        return ByteRange(start.toLong(), end.toLong())
    }

    // ---------------------------------------------------------------- segment tabanlı yollar

    /**
     * **OTF biçimli video** (`YoutubeOtfDashManifestCreator`).
     *
     * OTF videolarda bayt aralığı yoktur (akış numaralı parçalardan oluşur) ve üretici
     * `SegmentTemplate` + `SegmentTimeline` yazar. Üretici, akışın ilk parçasını gerçekten
     * HTTP ile istiyor (`&sq=0`): **ağsız test edilemez**, bu yüzden karar [StreamRouting]'de
     * saf tutuluyor.
     *
     * Canlı yayında kullanılmıyor — orada `sq=0` sunulmuyor (bkz. [StreamRouting]).
     */
    fun otf(stream: Stream, isVideoOnly: Boolean, durationSecondsFallback: Long): PlayableTrack {
        val itag = requireItag(stream)
        val track = trackOf(stream, itag, isVideoOnly)
        val manifest = try {
            YoutubeOtfDashManifestCreator.fromOtfStreamingUrl(
                stream.content,
                itag,
                durationSecondsFallback,
            )
        } catch (e: CreationException) {
            throw IllegalStateException(
                "itag ${itag.id}: OTF manifesti üretilemedi — ${e.message}",
                e,
            )
        }
        return PlayableTrack(track, manifest)
    }

    /**
     * **Yayın bittikten sonraki DVR kaydı** (`YoutubePostLiveStreamDvrDashManifestCreator`).
     *
     * Üretici zaman çizelgesini canlı ucun başlıklarından kuruyor (`X-Head-Seqnum`,
     * `X-Head-Time-Millis`); parça süresi `ItagItem.getTargetDurationSec()`'ten geliyor ve
     * o değer **0 ise üretici anlamlı bir hata veriyor** — biz önce söylüyoruz.
     *
     * DVR **canlı değildir** (GLOSSARY): seek ve `CANLI` rozeti kuralları normal kayda döner.
     */
    fun postLiveDvr(
        stream: Stream,
        isVideoOnly: Boolean,
        durationSecondsFallback: Long,
    ): PlayableTrack {
        val itag = requireItag(stream)
        val track = trackOf(stream, itag, isVideoOnly)
        check(itag.targetDurationSec > 0) {
            "itag ${itag.id}: targetDurationSec=${itag.targetDurationSec} — DVR manifesti üretilemez"
        }
        val manifest = try {
            YoutubePostLiveStreamDvrDashManifestCreator.fromPostLiveStreamDvrStreamingUrl(
                stream.content,
                itag,
                itag.targetDurationSec,
                durationSecondsFallback,
            )
        } catch (e: CreationException) {
            throw IllegalStateException(
                "itag ${itag.id}: DVR manifesti üretilemedi — ${e.message}",
                e,
            )
        }
        return PlayableTrack(track, manifest)
    }

    /**
     * **Canlı yayında kullanılan parça** — manifest üretmez.
     *
     * Canlı yol HLS ([Creator.HLS]): tek manifest, Media3'ün kendi canlı yayın motoru.
     * Bu yüzden burada DASH manifesti **yoktur** ve alan boş bırakılmaz — çağıran
     * ([dev.eytb.data.NewPipeContentSource.streams]) canlı için `audioDashManifest`/
     * `videoDashManifest` alanlarına boş metin koyar, `:playback` ise canlıda o alanları
     * **hiç okumaz** (`StreamSources` dalı).
     */
    fun liveTrack(stream: Stream, isVideoOnly: Boolean): StreamTrack =
        trackOf(stream, requireItag(stream), isVideoOnly)

    private fun requireItag(stream: Stream): ItagItem = checkNotNull(stream.itagItem) {
        "itag künyesi olmayan akış: ${stream.id} — manifest üretilemez"
    }

    /**
     * Bayt aralığı **olmayan** parça künyesi (segment tabanlı akışlar).
     *
     * Aralıklar `null`: uydurma bir `0-0` yazmak, indirme hattına "indirilebilir" yalanı
     * söylerdi ([dev.eytb.gate.StreamTrack.hasByteRanges]).
     */
    private fun trackOf(stream: Stream, itag: ItagItem, isVideoOnly: Boolean): StreamTrack = StreamTrack(
        url = stream.content,
        itag = itag.id,
        mimeType = required(itag.mimeType(), "mimeType", itag.id),
        codecs = required(itag.codec, "codecs", itag.id),
        bitrate = itag.bitrate,
        durationMs = itag.approxDurationMs.takeIf { it >= 0 },
        initRange = null,
        indexRange = null,
        isVideoOnly = isVideoOnly,
        width = itag.width,
        height = itag.height,
        fps = itag.getFps(),
        sampleRate = itag.sampleRate,
        channels = itag.audioChannels,
    )

    private fun required(value: String?, what: String, itag: Int): String =
        if (value.isNullOrBlank()) throw IllegalStateException("itag $itag: $what boş") else value

    /** `MediaFormat.getMimeType()` Kotlin'de platform tipi; `null` gelebilir. */
    private fun ItagItem.mimeType(): String? = mediaFormat?.mimeType
}
