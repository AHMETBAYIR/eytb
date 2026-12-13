package dev.eytb.data

import dev.eytb.gate.ChannelSummary
import dev.eytb.gate.ContentSource
import dev.eytb.gate.UploadsCursor
import dev.eytb.gate.UploadsPage
import dev.eytb.gate.VideoOption
import dev.eytb.gate.VideoStreams
import dev.eytb.gate.VideoSummary
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.VideoStream
import java.util.Locale

/**
 * Extractor'a dayanan [ContentSource].
 *
 * Bu sınıf `:app` tarafından **doğrudan kullanılmaz**; önce [dev.eytb.gate.GatedContentSource]
 * ile sarılır. Aksi hâlde "tek yol" kuralı delinir (ADR-0001).
 *
 * Tasarım notları (kanıt: `docs/research/ticket-05-channels.md`):
 * - Kanal akışı **imleç** ile sayfalanır; InnerTube continuation token'ı sayfa numarasına
 *   çevrilemez.
 * - `isShortFormContent` kanal akışında ve ilgili videolarda **hep `false`** döner
 *   (lockup yolu override etmiyor), bu yüzden "true değilse bilinmiyor" diye yazılır.
 * - `channelId` her zaman oynatıcı yanıtından okunur, listeden değil: liste öğesi yanlış
 *   kanala yazılmış olsa bile kapı oynatma anında gerçek sahibi denetler.
 */
class NewPipeContentSource(
    fetcher: HttpFetcher,
    private val service: StreamingService = ServiceList.YouTube,
    /**
     * Video parçasının üst çözünürlük sınırı (piksel yüksekliği) — **her oynatmada** okunur.
     *
     * Neden parametre (ticket 17): "veri tasarrufu" açıkken tavan 480p'ye iner (D12).
     * Sınır burada, kapının **arkasında** duruyor: `ContentSource` imzası değişmiyor
     * (ADR-0006'daki "motor kendi içinde çözer" disiplini) ve tavan yalnızca **seçimi
     * daraltıyor** — izin/ret kararı hâlâ `GatedContentSource`'ta (ADR-0001). Bir videonun
     * reddedilmesi tavanla gevşemez; sınırın altında aday yoksa `TrackSelector` en küçüğü
     * seçer (gereksiz büyük indirmeyi önlemek).
     */
    private val videoHeightCap: () -> Int = { TrackSelector.MAX_VIDEO_HEIGHT },
    /**
     * Cihazın çözebildiği video kodek aileleri (`av01`, `vp9`, `avc1`).
     *
     * **Oynatma ve indirme aynı seçiciden geçer**, dolayısıyla tercih ikisinde de aynı:
     * AV1 → VP9 → H.264 (aynı çözünürlükte daha az veri).
     *
     * Varsayılan AV1'i **içermez**: bu modül Android'siz derleniyor, yeteneği burada
     * ölçemeyiz; çözemeyeceğimiz bir akışı seçmek videoyu açılmaz yapardı. `:app`
     * `MediaCodecList`'ten gerçek listeyi geçirir.
     */
    private val supportedVideoCodecs: Set<String> = setOf(TrackSelector.VP9, TrackSelector.H264),
) : ContentSource {

    init {
        NewPipe.init(
            ExtractorDownloader(fetcher),
            Localization.fromLocale(Locale.US),
            ContentCountry("US"),
        )
    }

    override fun channelUploads(channel: ChannelId, cursor: UploadsCursor?): UploadsPage {
        // İlk sayfa: kanal künyesinden videolar sekmesini bul, o sekmeyi aç.
        // (Sekme listesi kanalın kendi yanıtından gelir; kimlikten yeniden kurmak
        //  içerik filtresini eşleştiremiyor ve boş sayfa döndürüyor.)
        if (cursor == null) {
            val info = ChannelInfo.getInfo(channelUrl(channel))
            val tab = info.tabs.firstOrNull { it.contentFilters.contains(VIDEOS_TAB) }
                ?: info.tabs.firstOrNull()
                ?: return UploadsPage(emptyList(), next = null)

            val tabInfo = ChannelTabInfo.getInfo(service, tab)
            return UploadsPage(
                items = tabInfo.relatedItems.filterIsInstance<StreamInfoItem>().map { it.toSummary() },
                next = tabInfo.nextPage?.let { it.toCursor(channel) },
                degraded = tabInfo.errors.isNotEmpty(),
            )
        }

        // Sonraki sayfalar — ÖLÇÜLMÜŞ HATA (ticket 22, 29): imlecin URL'ini yeniden ayrıştırmak
        // `ParsingException: URL not accepted` veriyor. Sebep: YouTube artık imleç URL'i olarak
        // `youtubei/v1/browse?prettyPrint=false` döndürüyor ve `fromUrl` bunu kabul etmiyor.
        //
        // Çözüm (docs/research/indexing-tubearchivist.md): işleyiciyi **imleç URL'inden** değil,
        // **kanal + sekme**'den kur. `getMoreItems` yalnız `page.getBody()`/`getIds()` okur;
        // işleyicinin URL'i yalnız boş olmamalı. Böylece imleç biçimi değişse de sayfalama kırılmaz.
        @Suppress("UNCHECKED_CAST")
        val handler = service.channelTabLHFactory.fromQuery(
            "channel/" + channel.value,
            listOf(VIDEOS_TAB),
            "",
        ) as ListLinkHandler
        val page = ChannelTabInfo.getMoreItems(
            service,
            handler,
            Page(cursor.url, null, cursor.ids, null, cursor.token),
        )

        return UploadsPage(
            items = page.items.filterIsInstance<StreamInfoItem>().map { it.toSummary() },
            next = page.nextPage?.let { it.toCursor(channel) },
            degraded = page.errors.isNotEmpty(),
        )
    }

    override fun latestUploads(channel: ChannelId, max: Int): List<VideoSummary> =
        channelUploads(channel, cursor = null).items.take(max)

    override fun streams(video: VideoId, option: String?): VideoStreams {
        val info = StreamInfo.getInfo(watchUrl(video))

        // DASH-only: muxed akış yok. Ses ve video ayrı ayrı gelir (extractor-spike.md).
        // Her iki parça da bayt aralığıyla sunuluyor ve extractor'ın DASH manifest üreticisi
        // tarafından tek `Representation`'lı bir MPD'ye çevrilebiliyor (DashManifests.kt).
        //
        // Seçim bilinçli: `firstOrNull()` listenin BAŞINI alır, ki o 240p/48kbps'dir — çocuk
        // uygulamasında kabul edilemez. Aşağıdaki seçiciler kodek uyumluluğunu ve bir üst
        // çözünürlük sınırını esas alır.
        var audioStream: AudioStream? = null

        val audioIndex = TrackSelector.pickAudioIndex(info.audioStreams.map { it.toCandidate() })
        if (audioIndex != null) audioStream = info.audioStreams[audioIndex]

        val candidates = info.videoOnlyStreams.map { it.toCandidate() }
        val options = TrackSelector.videoOptions(candidates, videoHeightCap(), supportedVideoCodecs)

        // Seçenek kimliği bir **tercih**tir, izin değil: tanınmayan/boş kimlik seçicinin
        // kendi cevabına düşer. Menüdeki kimlik itag'dan türüyor ve itag temsil başına
        // sabit, yani iki ayrı extraction'da aynı satırı gösteriyor.
        val requested = option?.let { id -> options.firstOrNull { it.id == id } }
        val videoIndex = requested
            ?.let { chosen ->
                info.videoOnlyStreams.indexOfFirst {
                    VideoOption.idOf(it.itagItem?.id ?: 0) == chosen.id
                }.takeIf { it >= 0 }
            }
            ?: TrackSelector.pickVideoIndex(candidates, videoHeightCap(), supportedVideoCodecs)

        val videoTrackSource = videoIndex?.let { info.videoOnlyStreams[it] }
            ?: throw IllegalStateException("${video.value}: video akışı yok")

        val audio = audioStream ?: throw IllegalStateException("${video.value}: ses akışı yok")

        val audioTrack = DashManifests.of(audio, isVideoOnly = false, info.duration)
        // `isVideoOnly` alanı v0.27.1'de deprecated; getter'ı kullan.
        val videoTrack = DashManifests.of(
            videoTrackSource,
            videoTrackSource.isVideoOnly(),
            info.duration,
        )

        return VideoStreams(
            videoId = video,
            channelId = ChannelId(channelIdFromUploaderUrl(info.uploaderUrl)),
            title = info.name,
            durationSeconds = info.duration,
            audio = audioTrack.track,
            video = videoTrack.track,
            audioDashManifest = audioTrack.dashManifest,
            videoDashManifest = videoTrack.dashManifest,
            // Altyazı **ek**: listesi boş olabilir ve olmaması oynatmayı etkilemez.
            // Eşleme (mime beyaz listesi, benzersiz kimlik) `Subtitles.kt` içinde.
            subtitles = Subtitles.of(info.subtitles),
            // Menü bu listeden çizilir; `selectedVideoOption` hangi satırın işaretli
            // olacağını söyler. Liste **izin değil**: seçim `streams()`'e kimlik olarak geri
            // döner ve kapı o çağrıda yeniden karar verir (ADR-0001).
            videoOptions = options,
            selectedVideoOption = options
                .firstOrNull { it.id == VideoOption.idOf(videoTrackSource.itagItem?.id ?: 0) }
                ?.id,
        )
    }

    /**
     * Kalite listesi — **hafif** yol: MPD üretmez, yalnız extractor'ın akış listesini eler.
     *
     * Üretimde bu metot doğrudan kullanılmaz: `GatedContentSource` listeyi `streams()`
     * üzerinden alır, yoksa kanal kimliği olmadan yetki verilmiş olurdu. Buradaki hafif
     * sürüm, kapıdan bağımsız mekanik testler ve teşhis içindir.
     */
    override fun videoOptions(video: VideoId): List<VideoOption> {
        val info = StreamInfo.getInfo(watchUrl(video))
        return TrackSelector.videoOptions(
            info.videoOnlyStreams.map { it.toCandidate() },
            videoHeightCap(),
            supportedVideoCodecs,
        )
    }

    override fun related(video: VideoId): List<VideoSummary> =
        StreamInfo.getInfo(watchUrl(video))
            .relatedItems
            .filterIsInstance<StreamInfoItem>()
            .map { it.toSummary() }

    override fun resolveChannel(handleOrUrl: String): ChannelSummary? {
        val url = normalizeChannelInput(handleOrUrl) ?: return null
        val info = ChannelInfo.getInfo(url)

        // Çözülemeyen `/c/` veya `/user/` yolunda extractor, çözülmemiş yol parçasını
        // kimlik olarak döndürüyor; allowlist'e `UC…` olmayan bir değer yazılmamalı.
        if (!info.id.startsWith(UC_PREFIX)) return null

        return ChannelSummary(
            channelId = ChannelId(info.id),
            name = info.name,
            avatarUrl = info.avatars.lastOrNull()?.url,
        )
    }

    override fun searchChannels(query: String): List<ChannelSummary> {
        val handler = service.searchQHFactory.fromQuery(
            query,
            listOf(YoutubeSearchQueryHandlerFactory.CHANNELS),
            "",
        )

        return SearchInfo.getInfo(service, handler)
            .relatedItems
            .filterIsInstance<ChannelInfoItem>()
            .mapNotNull { item ->
                val id = item.url.substringAfterLast('/')
                if (!id.startsWith(UC_PREFIX)) return@mapNotNull null
                ChannelSummary(
                    channelId = ChannelId(id),
                    name = item.name,
                    avatarUrl = item.thumbnails.lastOrNull()?.url,
                )
            }
    }

    private fun Page.toCursor(channel: ChannelId): UploadsCursor = UploadsCursor(
        url = url,
        ids = ids.orEmpty(),
        token = body ?: ByteArray(0),
    )

    private fun StreamInfoItem.toSummary(): VideoSummary {
        // Bu yol `isShortFormContent()`'i override etmiyor: `false` "kısa değil" değil,
        // "bilinmiyor" demek. Bu yüzden yalnızca `true` teyit sayılır.
        val short = runCatching { isShortFormContent }.getOrDefault(false)

        return VideoSummary(
            videoId = VideoId(videoIdFromUrl(url)),
            channelId = ChannelId(channelIdFromUploaderUrl(uploaderUrl)),
            title = name,
            durationSeconds = duration,
            thumbnailUrl = thumbnails.lastOrNull()?.url,
            isShort = if (short) true else null,
            // Tarih ayrıştırılamazsa `null` kalır — uydurma tarih yazılmaz (`UploadDates.kt`).
            uploadedAt = uploadedAtOf(this),
        )
    }

    private companion object {
        const val VIDEOS_TAB = "videos"
        const val UC_PREFIX = "UC"
        const val YOUTUBE = "https://www.youtube.com"

        // Parça seçimi kuralları `TrackSelector` içinde: saf, test edilebilir,
        // extractor tiplerinden bağımsız.

        fun VideoStream.toCandidate(): TrackSelector.Candidate = TrackSelector.Candidate(
            itag = itagItem?.id ?: 0,
            codec = codec.orEmpty(),
            height = TrackSelector.heightOf(resolution),
            bitrate = bitrate,
        )

        fun AudioStream.toCandidate(): TrackSelector.Candidate = TrackSelector.Candidate(
            itag = itagItem?.id ?: 0,
            codec = codec.orEmpty(),
            height = 0,
            bitrate = averageBitrate,
        )

        fun watchUrl(video: VideoId): String = "$YOUTUBE/watch?v=${video.value}"

        fun channelUrl(channel: ChannelId): String = "$YOUTUBE/channel/${channel.value}"

        fun videoIdFromUrl(url: String): String {
            val fromQuery = url.substringAfter("v=", missingDelimiterValue = "")
                .substringBefore('&')
            return fromQuery.ifBlank { url.substringAfterLast('/') }
        }

        fun channelIdFromUploaderUrl(uploaderUrl: String): String =
            uploaderUrl.substringAfterLast('/')

        /** Ebeveynin yapıştırabileceği her şeyi tek bir kanal URL'ine indirger. */
        fun normalizeChannelInput(input: String): String? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return null

            return when {
                trimmed.startsWith("$YOUTUBE/") || trimmed.startsWith("http") -> trimmed
                trimmed.startsWith("@") -> "$YOUTUBE/$trimmed"
                trimmed.startsWith(UC_PREFIX) && trimmed.length > UC_PREFIX.length -> "$YOUTUBE/channel/$trimmed"
                else -> "$YOUTUBE/@$trimmed"
            }
        }
    }
}
