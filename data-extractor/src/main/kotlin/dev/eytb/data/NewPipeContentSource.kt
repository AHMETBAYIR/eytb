package dev.eytb.data

import dev.eytb.gate.AudioKind
import dev.eytb.gate.AudioTrackStreams
import dev.eytb.gate.ChannelDetails
import dev.eytb.gate.ChannelPlaylist
import dev.eytb.gate.ChannelSummary
import dev.eytb.gate.ContentSource
import dev.eytb.gate.DownloadOption
import dev.eytb.gate.NsigUrls
import dev.eytb.gate.SabrStreams
import dev.eytb.gate.StreamTrack
import dev.eytb.gate.UploadsCursor
import dev.eytb.gate.UploadsPage
import dev.eytb.gate.VideoOption
import dev.eytb.gate.VideoStreams
import dev.eytb.gate.VideoSummary
import dev.eytb.policy.ChannelId
import dev.eytb.policy.LogRef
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
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import java.util.Locale
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream

/** SABR reddi ne kadar süre hatırlanır; sonra bir kez daha denenir (sunucu tarafı geçici olabilir). */
internal const val SABR_REFUSAL_TTL_MS = 30 * 60_000L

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
    private val fetcher: HttpFetcher,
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
    /**
     * `web_embedded` yedeğinin `n` (nsig) çözümü için JS değerlendirici. `:app` QuickJS
     * verir; JVM testlerinde `null` (yedek yol denenir ama `n` çözülemezse başarısız olur).
     */
    jsEvaluator: JsEvaluator? = null,
    /**
     * WebPO (BotGuard) PO-token tedarikçisi — `:app` sağlar. Token **seçim anında**
     * üretilir: SABR seçeneği açıkça istendiğinde ya da kodek öncelikli varsayılan havuz
     * SABR'ı kazandığında (ADR-0035); menü kurulumunda/ilk yanıtta üretilmez.
     * Sağlayıcı yoksa ya da üretim başarısızsa SABR akışı döndürülmez ve
     * seçim normal HLS/progressive yoluna düşer: tokensız SABR 60. saniyede
     * `attestation required` ile kesilir, bu yüzden "bir dakika sonra donan" bir akış
     * başlatılmaz. HLS/progressive yedekleri etkilenmez.
     */
    private val poTokenProvider: PoTokenProvider? = null,
    /** Testte zamanı ilerletmek için; üründe duvar saati (ADR-0018 önbellek TTL'leri). */
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    /** `preprocessed_player` kalıcı deposu (ADR-0027); varsayılan yalnız bellek. */
    preprocessedStore: PreprocessedStore = PreprocessedStore.None,
    /** Player JS'inin kalıcı deposu (cross-launch cold-start); varsayılan yalnız bellek. */
    playerJsStore: PlayerJsStore = PlayerJsStore.None,
) : ContentSource {

    init {
        NewPipe.init(
            ExtractorDownloader(fetcher),
            Localization.fromLocale(Locale.US),
            ContentCountry("US"),
        )
    }

    /**
     * **SABR reddi hatırlaması** (2026-12-16): bazı videolarda SABR sunucusu hiç medya
     * vermiyor (ölçüm: 22/22 itag; yanıt yalnız `SABR_CONTEXT_UPDATE` + `SNACKBAR_MESSAGE` +
     * boş çerezli `NEXT_REQUEST_POLICY`). Oynatıcı bunu `sabr: no media` olarak bildirir ve
     * videoyu [VideoOption.NO_SABR_ID] ile yeniden çözer; burada da o video için SABR bir süre
     * **sunulmaz**: satırlar menüye girmez, token üretilmez, varsayılan doğrudan HLS/doğrudan
     * aday olur. İlk açılışta bir kez ödenen token maliyeti tekrar etmesin.
     */
    private val sabrRefusedUntil = HashMap<String, Long>()

    override fun noteStreamFailure(video: VideoId, path: String) {
        if (path != VideoOption.SABR_FAILURE_PATH) return
        synchronized(sabrRefusedUntil) {
            sabrRefusedUntil[video.value] = nowMs() + SABR_REFUSAL_TTL_MS
        }
    }

    /** SABR yolu bu video için yakın zamanda reddedildi mi? Yalnız sayı tutulur; adres yok. */
    internal fun sabrRefused(video: VideoId): Boolean =
        synchronized(sabrRefusedUntil) { (sabrRefusedUntil[video.value] ?: 0L) > nowMs() }

    /** Gömme oynatıcı yedeği: extractor'ın istemcisi akış veremezse (LOGIN_REQUIRED) o çağrılır. */
    private val embeddedPlayer =
        WebEmbeddedPlayer(
            fetcher,
            jsEvaluator?.let { YoutubeNsigSolver(it, preprocessedStore) },
            playerJsStore,
        )

    /**
     * **Embedded yedeği önbelleği** (ADR-0018): aynı videonun kalite değişimi ya da kısa süre
     * içindeki tekrar oynatması, embed sayfası + player JS + player isteği + `n` çözümünü
     * **tekrarlamaz**; seçilen varyantın playlist'i de bir kez çözüldüyse (`checkedPlaylists`)
     * yeniden indirilmez. `nsig` paylaşılan bir haritadır: `completeNsigAndGetText` yeni değerleri oraya
     * ekler ve sonraki kalite seçimleri ondan yararlanır.
     *
     * TTL 10 dk (URL ömrü ~6 sa; süresi dolmuş adres senaryosu ADR-0016'nın yenilemesidir).
     */
    internal class CachedEmbedded(
        val embedded: WebEmbeddedPlayer.Embedded,
        val nsig: MutableMap<String, String>,
        val checkedPlaylists: MutableSet<String>,
        val atMs: Long,
        /** SABR WebPO token'ı (yalnız SABR seçimi yapıldığında, bir kez üretilir; yoksa `null`). */
        var poToken: String? = null,
        /** Token üretimi bir kez denendi mi (SABR seçimi başarısızsa aynı girişte tekrar denenmesin). */
        var poTokenTried: Boolean = false,
    )

    private val embeddedCache = LinkedHashMap<String, CachedEmbedded>(8, 0.75f, true)

    /**
     * **Extractor `StreamInfo` önbelleği** (ADR-0018): aynı videoda kalite değişimi extraction'ı
     * (watch sayfası + API, ölçülen ~1.6-1.9 sn) tekrarlamasın; seçim ve DASH manifesti önbellekteki
     * `StreamInfo`'dan yeniden üretilir (ms). TTL kısa (2 dk): adres tazeliği korunur; süresi dolmuş
     * adres zaten ADR-0016 yenilemesiyle tazelenir (TTL dışı kalır).
     */
    private val streamInfoCache = LinkedHashMap<String, Pair<Long, StreamInfo>>(4, 0.75f, true)

    /** İlk sayfa — extractor'ın kanal videolar sekmesi (eski gövde). */
    private fun firstUploadsPage(channel: ChannelId): UploadsPage? {
        val info = ChannelInfo.getInfo(channelUrl(channel))
        val tab = info.tabs.firstOrNull { it.contentFilters.contains(VIDEOS_TAB) }
            ?: info.tabs.firstOrNull()
            ?: return null

        val tabInfo = ChannelTabInfo.getInfo(service, tab)
        return UploadsPage(
            items = tabInfo.relatedItems.filterIsInstance<StreamInfoItem>().map { it.toSummary() },
            next = tabInfo.nextPage?.let { it.toCursor(channel) },
            degraded = tabInfo.errors.isNotEmpty(),
        )
    }

    /**
     * **RSS (Atom) yedeği** — kanal sayfası extractor'dan çıkarılamazsa son ~15 video
     * ([RssChannelFeed], tazelik için zaten kullanılıyor; tek GET, extractor yok).
     *
     * Sınırlar açık: sayfalama yok (`next = null`), süre bilinmiyor (`durationSeconds = 0`,
     * arayüz süre rozetini gizler), thumbnail yok (`null`), `degraded = true` (kaynak tam
     * değil — indeks/ebeveyn yüzeyi bunu görür). Başlık ve yayın tarihi RSS'ten gelir.
     * Yol kapıdan geçer: bu metot yalnız izinli kanal için çağrılır; video akışı yine
     * `streams()` anında kapıdan geçer (ADR-0001).
     */
    internal fun rssUploadsFallback(channel: ChannelId): UploadsPage? {
        val feed = RssChannelFeed(fetcher).feed(channel) ?: return null
        if (feed.videos.isEmpty()) return null
        return UploadsPage(
            items = feed.videos.map { video ->
                VideoSummary(
                    videoId = VideoId(video.videoId),
                    channelId = channel,
                    title = video.title,
                    durationSeconds = 0L,
                    thumbnailUrl = null,
                    isShort = null,
                    uploadedAt = video.publishedAt,
                )
            },
            next = null,
            degraded = true,
        )
    }

    override fun channelUploads(channel: ChannelId, cursor: UploadsCursor?): UploadsPage {
        // İlk sayfa: kanal künyesinden videolar sekmesini bul, o sekmeyi aç.
        // (Sekme listesi kanalın kendi yanıtından gelir; kimlikten yeniden kurmak
        //  içerik filtresini eşleştiremiyor ve boş sayfa döndürüyor.)
        if (cursor == null) {
            val extractorPage: UploadsPage? = try {
                firstUploadsPage(channel)
            } catch (e: Exception) {
                // **RSS yedeği** (ADR-0017): extractor kanal akışını çıkaramazsa kanal boş
                // görünmesin — herkese açık Atom akışı son ~15 videoyu verir. RSS de yoksa
                // asıl hata dışarı çıkar (davranış eskisiyle aynı).
                rssUploadsFallback(channel) ?: throw e
            }
            if (extractorPage == null) return rssUploadsFallback(channel) ?: UploadsPage(emptyList(), next = null)
            if (extractorPage.items.isNotEmpty()) return extractorPage
            // Extractor boş sayfa döndürdü: kanal gerçekten boş olabilir; RSS'te öğe varsa o kullanılır.
            return rssUploadsFallback(channel) ?: extractorPage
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

    /**
     * Kanalın **kendi** oynatma listeleri (ticket 36).
     *
     * Yol: kanal yanıtındaki sekmelerden `playlists` filtresini taşıyanı bul, o sekmeyi aç
     * ve `PlaylistInfoItem`'ları eşle. Sekme listesi kanalın kendi yanıtından geliyor
     * ([channelUploads] ile aynı gerekçe): kimlikten yeniden kurmak sekmeyi bulamıyor.
     *
     * **Kimlik taşınır, adres taşınmaz**: listeyi açmak `playlistItems`'a yalnız `list=`
     * parametresinin değerini geçiriyor (ADR-0007). Adres burada, `:data-extractor`'ın
     * içinde kalıyor; `:app` yalnız kimliği görüyor.
     */
    override fun channelPlaylists(channel: ChannelId): List<ChannelPlaylist> {
        val info = ChannelInfo.getInfo(channelUrl(channel))
        val tab = info.tabs.firstOrNull { it.contentFilters.contains(PLAYLISTS_TAB) }
            ?: return emptyList()

        val tabInfo = ChannelTabInfo.getInfo(service, tab)
        return tabInfo.relatedItems.filterIsInstance<PlaylistInfoItem>().mapNotNull { it.toPlaylist() }
    }

    /**
     * Bir listedeki videolar — ilk sayfa.
     *
     * Boş liste normaldir: kaynak `ContentNotAvailableException` fırlatırsa (liste silinmiş,
     * gizli, boş) bu "içerik yok" demektir, "bağlantı yok" değil. Diğer istisnalar
     * yukarı çıkıyor: bir ağ hatasını boş listeye çevirmek, çevrimdışı uyarısını sessizce
     * yutmak olurdu (ticket 36: "çevrimdışı: son bilinen liste + tek satır uyarı").
     */
    override fun playlistItems(playlistId: String): List<VideoSummary> =
        try {
            PlaylistInfo.getInfo(playlistUrl(playlistId))
                .relatedItems
                .filterIsInstance<StreamInfoItem>()
                .map { it.toSummary() }
        } catch (notAvailable: ContentNotAvailableException) {
            emptyList()
        }

    /** Kanalın Hakkında künyesi: ad + açıklama. Bağlantı taşınmaz (çıkış yolu yok). */
    override fun channelDetails(channel: ChannelId): ChannelDetails? {
        val info = ChannelInfo.getInfo(channelUrl(channel))
        return ChannelDetails(
            channelId = channel,
            name = info.name,
            description = info.description?.takeIf { it.isNotBlank() },
        )
    }

    /**
     * **SABR kanıt verisi** (canary; 0.9.1): yedek yanıtının SABR alanlarını değer olarak
     * verir — adres, `ustreamerConfig` ve URL'siz adaptive formatlar. Token **üretilmez**;
     * canary tokensız sınırı (60 s'ye kadar medya, sonra `status=3`) ölçer. Yedek yanıt
     * alınamazsa ya da SABR alanları yoksa `null`.
     */
    fun sabrProbe(video: VideoId): SabrProbe? {
        val e = cachedEmbedded(video)?.embedded
            ?: embeddedPlayer.fetch(video)?.also { rememberEmbedded(video, it) }
            ?: return null
        val url = e.sabrUrl ?: return null
        val config = e.sabrConfigB64 ?: return null
        return SabrProbe(
            url = url,
            ustreamerConfigB64 = config,
            clientVersion = e.sabrClientVersion,
            userAgent = WebEmbeddedPlayer.SABR_USER_AGENT,
            videoItags = e.sabrVideoFormats.map { it.itag },
            audioItags = e.sabrAudioFormats.map { it.itag },
        )
    }

    /** [sabrProbe] sonucu — imzalı adres içerir, loglanmaz. */
    data class SabrProbe(
        val url: String,
        val ustreamerConfigB64: String,
        val clientVersion: String,
        val userAgent: String,
        val videoItags: List<Int>,
        val audioItags: List<Int>,
    )

    /** Önbellekte taze yedek varsa döndürür (ADR-0018); süresi geçmişse atar. */
    internal fun cachedEmbedded(video: VideoId): CachedEmbedded? {
        synchronized(embeddedCache) {
            val hit = embeddedCache[video.value] ?: return null
            if (nowMs() - hit.atMs > EMBEDDED_TTL_MS) {
                embeddedCache.remove(video.value)
                return null
            }
            return hit
        }
    }

    /** Kodek öncelikli ortak varsayılan seçimin kaynağı (HLS varyantı / doğrudan adaptif / SABR). */
    private sealed interface VideoChoice {
        data class Hls(val index: Int) : VideoChoice
        data class Direct(val index: Int) : VideoChoice
        data class Sabr(val index: Int) : VideoChoice
    }

    /** Yedeği önbelleğe yazar (en fazla [EMBEDDED_CACHE_MAX] video). */
    internal fun rememberEmbedded(video: VideoId, e: WebEmbeddedPlayer.Embedded): CachedEmbedded {
        val entry = CachedEmbedded(
            embedded = e,
            nsig = e.nsig.toMutableMap(),
            checkedPlaylists = mutableSetOf(),
            atMs = nowMs(),
        )
        synchronized(embeddedCache) {
            if (!embeddedCache.containsKey(video.value) && embeddedCache.size >= EMBEDDED_CACHE_MAX) {
                embeddedCache.remove(embeddedCache.keys.first())
            }
            embeddedCache[video.value] = entry
        }
        return entry
    }

    /** Extractor `StreamInfo`'su — aynı video için TTL içinde önbellekten (ADR-0018). */
    private fun streamInfoFor(video: VideoId): StreamInfo {
        synchronized(streamInfoCache) {
            streamInfoCache[video.value]?.let { (at, cached) ->
                if (nowMs() - at <= STREAM_INFO_TTL_MS) return cached
                streamInfoCache.remove(video.value)
            }
        }
        val info = StreamInfo.getInfo(watchUrl(video))
        synchronized(streamInfoCache) {
            if (!streamInfoCache.containsKey(video.value) && streamInfoCache.size >= STREAM_INFO_CACHE_MAX) {
                streamInfoCache.remove(streamInfoCache.keys.first())
            }
            streamInfoCache[video.value] = nowMs() to info
        }
        return info
    }

    override fun streams(video: VideoId, option: String?): VideoStreams {
        // YouTube'un bu video için "oturum aç" (bot kontrolü / yaş kapısı) demesi teknik bir
        // arıza değil, ayrı bir sonuçtur: oynatma ekranı ayrı kart gösterir (SignInRequired).
        // Ama önce **web_embedded yedeği** denenir (bkz. WebEmbeddedPlayer): gömme oynatıcı
        // istemcisi bu videoların HLS manifestini hesapsız verebiliyor (ölçüldü 2026-12-15).
        // Yedek başarısızsa asıl hata/sonuç korunur (SignInRequired kartı yine gösterilir).
        // Önbellekteki yedek (ADR-0018): aynı videonun kalite değişimi/tekrar oynatması
        // extractor'a ve gömme istemci akışına hiç dönmeden yapılır. Kapı bu çağrının üstünde
        // karar verir (ADR-0001); burada yalnız aynı VideoStreams yeniden üretilir.
        cachedEmbedded(video)?.let { return embeddedStreams(video, it, option) }
        val info = try {
            streamInfoFor(video)
        } catch (e: ContentNotAvailableException) {
            embeddedPlayer.fetch(video)?.let { return embeddedStreams(video, rememberEmbedded(video, it), option) }
            if (isSignInRequired(e.message)) {
                throw dev.eytb.gate.SignInRequiredException(e.message ?: "LOGIN_REQUIRED", e)
            }
            throw e
        } catch (e: SignInConfirmNotBotException) {
            embeddedPlayer.fetch(video)?.let { return embeddedStreams(video, rememberEmbedded(video, it), option) }
            throw dev.eytb.gate.SignInRequiredException(e.message ?: "SIGN_IN_CONFIRM_NOT_BOT", e)
        }

        // **Canlı / DVR / normal** ayrımı (ticket 37) tek yerde, saf kuralla yapılıyor:
        // `StreamRouting`. Burada yalnız extractor'ın cevabı o kurala çevriliyor.
        val nature = natureOf(info.streamType)
        val hlsUrl = info.hlsUrl?.takeIf { it.isNotBlank() }
        if (StreamRouting.hlsRequiredButMissing(nature, hlsUrl)) {
            // Canlı yayında HLS yoksa oynatılacak bir yol **yoktur**: DASH üreticileri
            // `sq=0` ister ve canlı yayında o parça sunulmuyor (bkz. StreamRouting KDoc'u).
            throw IllegalStateException(
                "${LogRef.of(video.value)}: canlı yayın HLS manifesti sunmuyor — oynatılamıyor",
            )
        }

        // DASH-only: muxed akış yok. Ses ve video ayrı ayrı gelir (extractor-spike.md).
        // Her iki parça da bayt aralığıyla sunuluyor ve extractor'ın DASH manifest üreticisi
        // tarafından tek `Representation`'lı bir MPD'ye çevrilebiliyor (DashManifests.kt).
        //
        // Seçim bilinçli: `firstOrNull()` listenin BAŞINI alır, ki o 240p/48kbps'dir — çocuk
        // uygulamasında kabul edilemez. Aşağıdaki seçiciler kodek uyumluluğunu ve bir üst
        // çözünürlük sınırını esas alır.
        // **Ses izleri / dublaj** (2026-12-16): extractor dublajlı videoda her dil için ayrı
        // ses akışları verir (`audioTrackId` "tr.3", tür ORIGINAL/DUBBED…; ölçüm: 23 dil × 5
        // itag = 115 akış). Varsayılan **özgün** izdir (yoksa ilk iz); diğer izler oynatıcıda
        // seçilebilir (ayarlarda "Dublaj"). Dublajsız videoda tek grup vardır, davranış aynı.
        val audioInfos = info.audioStreams.mapIndexed { index, stream -> stream.toInfo(index) }
        val audioGroups = AudioTrackSelection.groups(audioInfos)
        // Özgün iz (groups sıralamasında ilk) — ses seçimi, indirme ve DASH manifesti bununla.
        val defaultAudioMembers = audioGroups.firstOrNull()?.members.orEmpty()
        val defaultAudioCandidates =
            defaultAudioMembers.map { info.audioStreams[it.index].toCandidate() }
        // İndirme seçenekleri yalnız **varsayılan izden** türetilir: tüm dilleri karıştırmak
        // "Ses 128 kbps" satırının hangi dil olduğunu belirsiz bırakırdı.
        val audioCandidates =
            defaultAudioCandidates.ifEmpty { info.audioStreams.map { it.toCandidate() } }

        var audioStream: AudioStream? = null

        // **Yalnız ses** seçimi (ticket 33): indirme popup'ı `audio-140` gibi bir kimlik
        // gönderdiğinde o itag (varsayılan izden) seçilir. Tanınmayan kimlik **hata değil** —
        // seçiciye düşülür (kimlik bir tercih, izin değil; bkz. `ContentSource.streams` KDoc'u).
        val requestedAudioItag = option
            ?.takeIf { DownloadOption.kindOf(it) == DownloadOption.Kind.AUDIO }
            ?.let { DownloadOption.itagOf(it) }
        val audioMemberIndex =
            requestedAudioItag?.let { itag -> defaultAudioMembers.firstOrNull { it.itag == itag } }
                ?: defaultAudioMembers.getOrNull(
                    TrackSelector.pickAudioIndex(defaultAudioCandidates) ?: -1,
                )
        if (audioMemberIndex != null) audioStream = info.audioStreams[audioMemberIndex.index]

        val candidates = info.videoOnlyStreams.map { it.toCandidate() }

        // Kalite **menüsü** yalnız kayıtlarda var: canlı yayında tek manifest HLS'in kendi
        // varyant listesi, yani seçilecek ayrı bir temsil sunmuyoruz (uydurma satır olurdu).
        val options =
            if (nature == StreamNature.LIVE) {
                emptyList()
            } else {
                TrackSelector.videoOptions(candidates, videoHeightCap(), supportedVideoCodecs)
            }

        // İndirme seçenekleri: aynı aday listesinden, aynı kodek yeteneğiyle (ticket 33).
        // **Tavan aynı kaynaktan** (ticket 48): `videoHeightCap()` — oynatıcı menüsü, parça
        // seçimi ve indirme popup'ı tek tedarikçiyi okuyor, ikinci bir cap mekanizması yok.
        // Canlı yayında **boş**: indirilecek dosya yok (`VideoStreams.downloadable`), satır
        // sunmak "indirilebilir" demek olurdu.
        val downloadOptions =
            if (nature == StreamNature.LIVE) {
                emptyList()
            } else {
                TrackSelector.downloadOptions(
                    videoCandidates = candidates,
                    audioCandidates = audioCandidates,
                    durationSeconds = info.duration.coerceAtLeast(0).toLong(),
                    maxHeight = videoHeightCap(),
                    supportedCodecs = supportedVideoCodecs,
                )
            }

        // Seçenek kimliği bir **tercih**tir, izin değil: tanınmayan/boş kimlik seçicinin
        // kendi cevabına düşer. Menüdeki kimlik itag'dan türüyor ve itag temsil başına
        // sabit, yani iki ayrı extraction'da aynı satırı gösteriyor.
        val requested =
            option?.takeIf { it != VideoOption.FAST_START_ID }?.let { id ->
                options.firstOrNull { it.id == id }
            }
        val videoIndex =
            if (option == VideoOption.FAST_START_ID) {
                // **Hızlı başlangıç**: H.264 (donanım) + ≤480p önceliği; tercih edilen kodek
                // arka planda çözülüp oynatma başlayınca devralır (`FastStartPolicy`).
                TrackSelector.pickFastStartIndex(candidates, videoHeightCap(), supportedVideoCodecs)
            } else {
                requested
                    ?.let { chosen ->
                        info.videoOnlyStreams.indexOfFirst {
                            VideoOption.idOf(it.itagItem?.id ?: 0) == chosen.id
                        }.takeIf { it >= 0 }
                    }
                    ?: TrackSelector.pickVideoIndex(candidates, videoHeightCap(), supportedVideoCodecs)
            }

        val videoTrackSource = videoIndex?.let { info.videoOnlyStreams[it] }
            ?: throw IllegalStateException("${LogRef.of(video.value)}: video akışı yok")

        val audio = audioStream ?: throw IllegalStateException("${LogRef.of(video.value)}: ses akışı yok")

        val creator = StreamRouting.creatorFor(nature, deliveryOf(videoTrackSource))

        // Yönlendirme: her dal **aynı** DTO'yu dolduruyor, farkı hangi üreticinin çalıştığı.
        // Canlıda DASH manifesti yok (HLS tek manifest); DVR/OTF'de tek parça aralığı yok.
        val audioTrack: PlayableTrack
        val videoTrack: PlayableTrack
        when (creator) {
            Creator.HLS -> {
                audioTrack = PlayableTrack(DashManifests.liveTrack(audio, isVideoOnly = false), "")
                videoTrack = PlayableTrack(
                    DashManifests.liveTrack(videoTrackSource, isVideoOnly = true),
                    "",
                )
            }

            Creator.POST_LIVE_DVR -> {
                audioTrack = DashManifests.postLiveDvr(audio, false, info.duration)
                videoTrack = DashManifests.postLiveDvr(videoTrackSource, true, info.duration)
            }

            Creator.OTF -> {
                audioTrack = DashManifests.otf(audio, false, info.duration)
                videoTrack = DashManifests.otf(videoTrackSource, true, info.duration)
            }

            Creator.PROGRESSIVE -> {
                audioTrack =
                    DashManifests.of(
                        audio,
                        isVideoOnly = false,
                        durationSecondsFallback = info.duration,
                        languageTag = audioGroups.firstOrNull()?.language,
                    )
                // `isVideoOnly` alanı v0.27.1'de deprecated; getter'ı kullan.
                videoTrack = DashManifests.of(videoTrackSource, videoTrackSource.isVideoOnly(), info.duration)
            }
        }

        // **Dublaj izleri**: birden çok ses izi varsa her izin kendi DASH manifesti oynatıcıya
        // taşınır (`VideoStreams.audioTracks`, özgün ilk). Yalnız PROGRESSIVE üreticide kurulur:
        // OTF üreticisi iz başına ağ isteği yapar, DVR/canlı yollarında dublaj menüsü yoktur.
        // Bir izin manifesti kurulamazsa o iz atlanır (video açılmamazlık etmez); birden çok iz
        // kalmazsa liste boş kalır — tek ses yolu (`audio`/`audioDashManifest`).
        val audioTracks: List<AudioTrackStreams> =
            if (audioGroups.size > 1 && creator == Creator.PROGRESSIVE) {
                audioGroups
                    .mapNotNull { group ->
                        val groupCandidates =
                            group.members.map { info.audioStreams[it.index].toCandidate() }
                        val chosen =
                            group.members.getOrNull(
                                TrackSelector.pickAudioIndex(groupCandidates) ?: -1,
                            ) ?: return@mapNotNull null
                        runCatching {
                            val playable =
                                DashManifests.of(
                                    stream = info.audioStreams[chosen.index],
                                    isVideoOnly = false,
                                    durationSecondsFallback = info.duration,
                                    languageTag = group.language,
                                )
                            AudioTrackStreams(
                                track = playable.track,
                                dashManifest = playable.dashManifest,
                                language = group.language,
                                name = group.name,
                                kind = group.kind,
                                audioTrackId = group.audioTrackId,
                                isAutoDubbed = group.isAutoDubbed,
                            )
                        }.getOrNull()
                    }
                    .let { tracks -> if (tracks.size > 1) tracks else emptyList() }
            } else {
                emptyList()
            }


        return VideoStreams(
            videoId = video,
            channelId = ChannelId(channelIdFromUploaderUrl(info.uploaderUrl)),
            title = info.name,
            durationSeconds = info.duration.coerceAtLeast(0),
            audio = audioTrack.track,
            video = videoTrack.track,
            audioDashManifest = audioTrack.dashManifest,
            audioTracks = audioTracks,
            videoDashManifest = videoTrack.dashManifest,
            // Altyazı **ek**: listesi boş olabilir ve olmaması oynatmayı etkilemez.
            // Eşleme (mime beyaz listesi, benzersiz kimlik) `Subtitles.kt` içinde.
            subtitles = Subtitles.of(info.subtitles),
            // Menü bu listeden çizilir; `selectedVideoOption` hangi satırın işaretli
            // olacağını söyler. Liste **izin değil**: seçim `streams()`'e kimlik olarak geri
            // döner ve kapı o çağrıda yeniden karar verir (ADR-0001).
            videoOptions = options,
            // İndirme popup'ı bu listeden çizilir: **kimlik** taşır, adres taşımaz
            // (`:gate/DownloadOption`). Seçim `streams(video, id)` ile geri döner.
            downloadOptions = downloadOptions,
            selectedVideoOption = options
                .firstOrNull { it.id == VideoOption.idOf(videoTrackSource.itagItem?.id ?: 0) }
                ?.id,
            isLive = nature == StreamNature.LIVE,
            // DVR = yayını bitmiş canlı yayın: canlı değil, **indirilebilir** (ticket 43).
            // Bayrağı yönlendirme kararı ([StreamRouting]) veriyor, burada yalnız taşınıyor.
            isDvr = nature == StreamNature.POST_LIVE_DVR,
            liveHlsUrl = hlsUrl.takeIf { nature == StreamNature.LIVE },
        )
    }

    /**
     * Kanalın **şu an canlı** yayınları (ticket 37, "Canlı" sekmesi).
     *
     * Yol: kanal yanıtının sekmelerinden `livestreams` filtresini taşıyanı bul (sekme listesi
     * kanalın kendi yanıtından geliyor — [channelUploads] ile aynı gerekçe), o sekmeyi aç ve
     * **yalnız gerçekten canlı** öğeleri al.
     *
     * `streamType == LIVE_STREAM` süzgeci bilinçli: YouTube'un canlı sekmesi "yayın
     * planlandı" (upcoming) satırlarını da döndürüyor. Onlar açıldığında oynatılabilir bir akış
     * yoktur, yani listede göstermek "yayın var" demek olurdu. Komşu kural: geçmiş yayınlar da
     * bu sekmeye düşüyor ve açıldıklarında normal video gibi oynuyorlar — onlar da burada
     * görünmüyor, çünkü başlık "Canlı".
     */
    override fun channelLive(channel: ChannelId): List<VideoSummary> {
        val info = ChannelInfo.getInfo(channelUrl(channel))
        val tab = info.tabs.firstOrNull { it.contentFilters.contains(LIVE_TAB) }
            ?: return emptyList()

        val tabInfo = ChannelTabInfo.getInfo(service, tab)
        return tabInfo.relatedItems
            .filterIsInstance<StreamInfoItem>()
            .filter { it.streamType == StreamType.LIVE_STREAM }
            .map { it.toSummary() }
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
            // **Canlı** rozeti (ticket 37): YouTube listelerde canlı öğeyi `LIVE NOW`
            // rozeti/`LIVE` kaplamasıyla işaretliyor; extractor bunu `streamType`'a çeviriyor.
            // Yalnız `LIVE_STREAM` sayılır — `duration = -1` "canlı" demek **değildir**
            // (upcoming ve bilinmeyen süreli kayıtlar da -1 döndürüyor).
            isLive = streamType == StreamType.LIVE_STREAM,
        )
    }

    private companion object {
        /** ADR-0018 önbellek TTL ve boyutları (bkz. alan KDoc'ları). */
        const val EMBEDDED_TTL_MS = 10 * 60_000L

        const val EMBEDDED_CACHE_MAX = 4
        const val STREAM_INFO_TTL_MS = 2 * 60_000L
        const val STREAM_INFO_CACHE_MAX = 2
        const val VIDEOS_TAB = "videos"
        const val PLAYLISTS_TAB = "playlists"

        /** `ChannelTabs.LIVESTREAMS` ("livestreams") — canlı sekmesinin içerik filtresi. */
        const val LIVE_TAB = "livestreams"
        const val UC_PREFIX = "UC"
        const val YOUTUBE = "https://www.youtube.com"

        // Parça seçimi kuralları `TrackSelector` içinde: saf, test edilebilir,
        // extractor tiplerinden bağımsız.

        fun VideoStream.toCandidate(): TrackSelector.Candidate = TrackSelector.Candidate(
            itag = itagItem?.id ?: 0,
            codec = codec.orEmpty(),
            height = TrackSelector.heightOf(resolution),
            bitrate = bitrate,
            fps = fps,
        )

        fun AudioStream.toCandidate(): TrackSelector.Candidate = TrackSelector.Candidate(
            itag = itagItem?.id ?: 0,
            codec = codec.orEmpty(),
            height = 0,
            // **Ölçüldü** (ticket 33, cihazda): bazı videolarda `averageBitrate` gerçek bit
            // hızı değil, `128` gibi bir **kbps** değeri dönüyor. Seçim ve boyut tahmini o
            // sayıya dayanırsa popup "≈ 304 B" yazar. İki alanın büyüğü alınıyor: `bitrate`
            // (MPD'ye de bu gidiyor) varsa o kazanır, yoksa `averageBitrate`e düşülür.
            bitrate = maxOf(bitrate, averageBitrate),
        )

        /** `AudioStream` → saf ses izi künyesi (dublaj gruplaması, `AudioTrackSelection`). */
        fun AudioStream.toInfo(index: Int): AudioStreamInfo = AudioStreamInfo(
            index = index,
            itag = itagItem?.id ?: 0,
            codec = codec.orEmpty(),
            bitrate = maxOf(bitrate, averageBitrate),
            audioTrackId = audioTrackId?.takeIf { it.isNotBlank() },
            language = languageOf(audioTrackId, audioLocale),
            name = audioTrackName?.takeIf { it.isNotBlank() },
            kind = audioKindOf(audioTrackType),
            isAutoDubbed = itagItem?.isAutoGenerated ?: false,
        )

        /** BCP-47 biçimi (`en`, `tr`, `zh-Hans`…); `audioTrackId` öneki ("zh-Hans.3") daha kesin. */
        private val BCP47 = Regex("^[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*$")

        /**
         * Dil kodu: önce `audioTrackId` öneki (`zh-Hans.3` → `zh-Hans`; extractor `Locale`
         * dönüşümünde betik alt etiketi düşebiliyor), sonra `audioLocale`; bilinmiyorsa `null`.
         */
        fun languageOf(audioTrackId: String?, locale: Locale?): String? {
            val fromId = audioTrackId?.substringBefore('.')?.takeIf { it.isNotEmpty() && BCP47.matches(it) }
            if (fromId != null) return fromId
            return locale?.toLanguageTag()?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
        }

        fun audioKindOf(type: AudioTrackType?): AudioKind = when (type) {
            AudioTrackType.ORIGINAL -> AudioKind.ORIGINAL
            AudioTrackType.DUBBED -> AudioKind.DUBBED
            AudioTrackType.DESCRIPTIVE -> AudioKind.DESCRIPTIVE
            AudioTrackType.SECONDARY -> AudioKind.SECONDARY
            null -> AudioKind.UNKNOWN
        }

        /** Extractor'ın `StreamType`'ı → ürünün üç türü. Tek çeviri noktası (ticket 37). */
        fun natureOf(streamType: StreamType): StreamNature = when (streamType) {
            StreamType.LIVE_STREAM, StreamType.AUDIO_LIVE_STREAM -> StreamNature.LIVE
            StreamType.POST_LIVE_STREAM, StreamType.POST_LIVE_AUDIO_STREAM ->
                StreamNature.POST_LIVE_DVR
            else -> StreamNature.ON_DEMAND
        }

        /**
         * Video parçasının teslim biçimi.
         *
         * `DASH` = numaralı parçalar (OTF/DVR): bayt aralığı yok, manifest üretilmeli.
         * `PROGRESSIVE_HTTP` (ve bilinmeyen) = tek parça dosya: bugünkü birincil yol.
         */
        fun deliveryOf(stream: VideoStream): Delivery =
            if (stream.deliveryMethod == DeliveryMethod.DASH) Delivery.DASH else Delivery.PROGRESSIVE

        fun watchUrl(video: VideoId): String = "$YOUTUBE/watch?v=${video.value}"

        fun channelUrl(channel: ChannelId): String = "$YOUTUBE/channel/${channel.value}"

        /** Liste kimliği → YouTube adresi. Tek yön: adres **yalnız** burada, geri dönüşü yok. */
        fun playlistUrl(playlistId: String): String = "$YOUTUBE/playlist?list=$playlistId"

        /**
         * Kanal listesi satırı → [ChannelPlaylist].
         *
         * `streamCount` bilinmediğinde extractor `-1` döndürüyor; o değer sayı olarak
         * yazılamaz ("-1 video" olmaz), bu yüzden `null`'a çevriliyor.
         */
        fun PlaylistInfoItem.toPlaylist(): ChannelPlaylist? {
            val id = url.substringAfter("list=", missingDelimiterValue = "")
                .substringBefore('&')
                .takeIf { it.isNotBlank() }
                ?: return null
            return ChannelPlaylist(
                id = id,
                name = name,
                videoCount = streamCount.takeIf { it >= 0 }?.toInt(),
            )
        }

        fun videoIdFromUrl(url: String): String {
            val fromQuery = url.substringAfter("v=", missingDelimiterValue = "")
                .substringBefore('&')
            return fromQuery.ifBlank { url.substringAfterLast('/') }
        }

        /**
         * Liste satırının kanal kimliği — **sekme adı kimlik sanılmaz**.
         *
         * ÖLÇÜLEN TUZAK (ticket 37, cihazda ve kayıtlı yanıtta): canlı sekmede
         * `navigationEndpoint.canonicalBaseUrl` `…/channel/UC…/streams` biçiminde geliyor,
         * yani URL'in **son** parçası kanal kimliği değil sekme adı. Eski
         * `substringAfterLast('/')` bu satırlar için `streams` döndürüyordu; kapı da
         * (`isAllowed("streams")`) hepsini allowlist dışı sayıp süzüyordu — yani canlı
         * satırlar hiç görünmezdi. `/channel/UC…` varsa kimlik oradan okunuyor.
         */
        fun channelIdFromUploaderUrl(uploaderUrl: String): String {
            val afterChannel = uploaderUrl.substringAfter("/channel/", missingDelimiterValue = "")
            if (afterChannel.isNotEmpty()) return afterChannel.substringBefore('/')
            // Kanal URL'i `/channel/…` biçiminde değilse (handle yolu) eski davranış korunuyor:
            // bu yol bugüne kadar `UC…` kimliği üretmiyordu ve kanal kimliği zorunlu.
            return uploaderUrl.substringAfterLast('/')
        }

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

    /**
     * `web_embedded` yedeğinin cevabını kapının beklediği [VideoStreams]'e çevirir.
     *
     * **HLS varsa** ([WebEmbeddedPlayer.Embedded.hlsVariants]): varyantlar kalite menüsüne
     * ([VideoOption], kimlik `video-<itag>`) dönüşür; seçim `streams(video, option)` ile geri
     * gelir (normal yoldaki DASH temsili seçimiyle aynı sözleşme — `TrackSelector`). Seçilen
     * varyantın playlist adresi + `n` eşlemesi ([VideoStreams.hlsUrl]/[VideoStreams.hlsNsig])
     * döner; playlist metnindeki segment `n` değerleri de burada çözülür (`completeNsigAndGetText`).
     *
     * **HLS yoksa** tek dosyalık (muxed) progressive itag 18 (360p) döner.
     * İki yolda da altyazı ve indirme **sunulmaz**; süre/başlık/kanal `videoDetails`'tendir,
     * `channelId` kapının allowlist kararı için **zorumludur**.
     */
    internal fun embeddedStreams(
        video: VideoId,
        e: WebEmbeddedPlayer.Embedded,
        option: String? = null,
    ): VideoStreams =
        buildEmbeddedStreams(
            video,
            e,
            option,
            e.nsig.toMutableMap(),
            mutableSetOf(),
            resolvePoToken = { mintPoToken(e, video) },
        )

    /**
     * Önbellekli yedekten akış üretir: paylaşılan `nsig` + çözülmüş playlist kümesi (ADR-0018).
     * WebPO token'ı **yalnız SABR seçeneği açıkça istenince** üretilir ve girişte saklanır;
     * başarısız üretim önbellek ömründe (10 dk) tekrar denenmez — üretim ana sayfa + WebView
     * (ağır) olduğundan her kalite listesi çiziminde yinelenmemeli. İlk çözümleme (varsayılan
     * HLS/progressive) bu yüzden token maliyetini hiç ödemez.
     */
    internal fun embeddedStreams(
        video: VideoId,
        entry: CachedEmbedded,
        option: String?,
    ): VideoStreams =
        buildEmbeddedStreams(
            video,
            entry.embedded,
            option,
            entry.nsig,
            entry.checkedPlaylists,
            resolvePoToken = {
                if (!entry.poTokenTried) {
                    entry.poTokenTried = true
                    entry.poToken = mintPoToken(entry.embedded, video)
                }
                entry.poToken
            },
        )


    /**
     * SABR için WebPO token: sağlayıcı yoksa, `visitorData` yoksa ya da üretim başarısızsa
     * `null` — o durumda SABR seçenekleri hiç sunulmaz (60 s'de kesilme yaşanmasın).
     * Üretim yavaş olabilir (ana sayfa + WebView); yalnız SABR alanları olan yanıt için
     * ve yalnız bir kez çağrılır, sağlayıcı kendi önbelleğini tutar. Hata yutulur: token
     * yokluğu bir oynatma arızası değil, "SABR yok" kararıdır.
     */
    private fun mintPoToken(e: WebEmbeddedPlayer.Embedded, video: VideoId): String? {
        val visitor = e.visitorData?.takeIf { it.isNotBlank() } ?: return null
        val provider = poTokenProvider ?: return null
        return runCatching { provider.token(visitor, video.value) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }
    /** DASH manifesti için init/index aralıkları geçerli mi? */
    private fun usableByteRanges(f: SabrFormatInfo): Boolean {
        val init = f.initRange ?: return false
        val index = f.indexRange ?: return false
        return init.start >= 0 && init.end >= init.start &&
            index.start >= 0 && index.end >= index.start &&
            init.end <= Int.MAX_VALUE && index.end <= Int.MAX_VALUE
    }

    private fun buildEmbeddedStreams(
        video: VideoId,
        e: WebEmbeddedPlayer.Embedded,
        option: String?,
        nsigCache: MutableMap<String, String>,
        checkedPlaylists: MutableSet<String>,
        resolvePoToken: () -> String?,
    ): VideoStreams {
        val durationMs = e.durationSeconds * 1000
        // **Hızlı başlangıç** (2026-12-17): `FAST_START_ID` seçim yapılmamış gibi değil,
        // ayrı bir hızlı seçim isteği olarak ele alınır (aşağıda HLS/doğrudan dalında).
        val fastStart = option == VideoOption.FAST_START_ID
        val effectiveOption = option
        // **Tek dosyalık (muxed) indirme** (ADR-0028): progressive akış varsa (HLS dalında
        // yedek olarak da taşınır) indirme menüsünde tek satır — itag 18 360p, ses+görüntü
        // tek dosyada. Yedek videoda başka indirme satırı yoktur (seçenek üretilmez).
        val muxedOptions =
            e.progressiveUrl?.let {
                listOf(
                    DownloadOption(
                        id = DownloadOption.idOf(DownloadOption.Kind.MUXED, e.itag),
                        kind = DownloadOption.Kind.MUXED,
                        codec = if (e.itag == 18) "avc1" else "",
                        height = e.height.takeIf { h -> h > 0 },
                        bitrateKbps = (e.bitrate / 1000).takeIf { b -> b > 0 },
                        approxBytes =
                            if (e.bitrate > 0 && e.durationSeconds > 0) {
                                e.bitrate.toLong() * e.durationSeconds / 8
                            } else {
                                null
                            },
                    ),
                )
            }.orEmpty()
        // **Canlı yayın yedeği** (ADR-0021): yanıt canlıysa normal canlı yolu işletilir —
        // master HLS (`liveHlsUrl`) + `isLive = true`; kalite menüsü ve indirme sunulmaz
        // (normal canlıdaki sözleşme). `hlsNsig` canlı playlist/parça adreslerini de yazar.
        if (e.isLive) {
            val liveUrl = e.hlsMasterUrl ?: e.hlsVariants.firstOrNull()?.url
            if (liveUrl != null) {
                return VideoStreams(
                    videoId = video,
                    channelId = ChannelId(e.channelId),
                    title = e.title,
                    durationSeconds = e.durationSeconds,
                    audio = StreamTrack(
                        url = "", itag = 0, mimeType = "audio/mp4", codecs = "", bitrate = 0,
                        durationMs = durationMs, initRange = null, indexRange = null, isVideoOnly = false,
                    ),
                    video = StreamTrack(
                        url = liveUrl, itag = 0, mimeType = "video/mp4", codecs = "", bitrate = 0,
                        durationMs = durationMs, initRange = null, indexRange = null, isVideoOnly = false,
                    ),
                    audioDashManifest = "",
                    videoDashManifest = "",
                    subtitles = e.subtitles,
                    videoOptions = emptyList(),
                    selectedVideoOption = null,
                    downloadOptions = emptyList(),
                    isLive = true,
                    isDvr = false,
                    liveHlsUrl = liveUrl,
                    hlsNsig = e.nsig.toMap(),
                )
            }
        }
        // **SABR adaptif seçenekleri**: `web_embedded` yanıtının URL'siz `adaptiveFormats`
        // listesinden VP9/AV1 video + Opus ses çifti. Yalnız H.264 olmayan ve cihazın
        // çözebildiği aileler sunulur. Varsayılan seçim aşağıdaki ortak havuzda belirlenir
        // (kodek öncelikli; SABR kazanabilir — ADR-0035), açık seçim olduğu gibi oynar.
        //
        // SABR satırları **token maliyetini ödemeden** menüde görünür (0.9.1 öncesi
        // davranış): WebPO token'ı yalnız kullanıcı SABR seçeneğini açıkça seçince üretilir.
        // Token üretilemezse istek SABR akışına dönüşmez; HLS/progressive seçimine düşer
        // (tokensiz SABR 60. saniyede `attestation required` ile kesilirdi).
        // Reddedilen videoda SABR **yok sayılır**: satır sunulmaz, token üretilmez (bkz. `noteStreamFailure`).
        val sabrBase = e.sabrUrl != null && e.sabrConfigB64 != null && !sabrRefused(video)
        val sabrAudio: SabrFormatInfo? =
            if (sabrBase) {
            e.sabrAudioFormats
                .filter {
                    it.itag > 0 &&
                        it.mimeType.startsWith("audio/", ignoreCase = true) &&
                        it.codecs.contains("opus", ignoreCase = true)
                }
                .sortedWith(
                    compareByDescending<SabrFormatInfo> { it.itag == 251 }
                        .thenByDescending { it.bitrate },
                )
                .firstOrNull()
        } else {
            null
        }
        val sabrVideos: List<SabrFormatInfo> = if (sabrBase && sabrAudio != null) {
            e.sabrVideoFormats
                .filter {
                    it.itag > 0 && it.height > 0 &&
                        it.mimeType.startsWith("video/", ignoreCase = true)
                }
                .filter { format ->
                    val family = TrackSelector.codecFamily(format.codecs)
                        ?: TrackSelector.codecFamily(format.mimeType)
                    family != null &&
                        family != TrackSelector.H264 &&
                        family in supportedVideoCodecs
                }
                .filter { it.height <= videoHeightCap() }
                .sortedWith(
                    compareByDescending<SabrFormatInfo> { it.height }
                        .thenByDescending { it.bitrate },
                )
        } else {
            emptyList()
        }
        val sabrOptions = sabrVideos.map { format ->
            VideoOption(
                id = VideoOption.idOf(format.itag),
                height = format.height,
                codec = TrackSelector.codecFamily(format.codecs)
                    ?: TrackSelector.codecFamily(format.mimeType).orEmpty(),
                bitrate = format.bitrate,
                fps = format.fps,
            )
        }

        // **Doğrudan adresli adaptif formatlar** (tv_samsung yanıtı): HLS yoksa normal
        // DASH çifti gibi ses + video parçası ve üretilmiş manifestler. HLS varsa mevcut
        // HLS davranışı kazanır (bu liste boş kalır).
        val directVideos =
            if (e.hlsVariants.isEmpty()) {
                e.directVideoFormats.filter {
                    it.itag > 0 && it.url.isNotBlank() && it.height > 0 && usableByteRanges(it)
                }
            } else {
                emptyList()
            }
        val directAudios =
            if (e.hlsVariants.isEmpty()) {
                e.directAudioFormats.filter {
                    it.itag > 0 && it.url.isNotBlank() && usableByteRanges(it)
                }
            } else {
                emptyList()
            }
        val directCandidates = directVideos.map {
            TrackSelector.Candidate(
                itag = it.itag,
                codec = it.codecs.ifBlank { it.mimeType },
                height = it.height,
                bitrate = it.bitrate,
                fps = it.fps,
            )
        }
        val directOptions =
            if (directAudios.isNotEmpty() && directCandidates.isNotEmpty()) {
                TrackSelector.videoOptions(directCandidates, videoHeightCap(), supportedVideoCodecs)
            } else {
                emptyList()
            }

        val candidates = e.hlsVariants.map {
            TrackSelector.Candidate(
                itag = it.itag,
                codec = it.codec,
                height = it.height,
                bitrate = it.bitrate,
                fps = it.fps,
            )
        }
        val hlsOptions = TrackSelector.videoOptions(candidates, videoHeightCap(), supportedVideoCodecs)
        // **Otomatik (ABR)** (ADR-0026): master playlist varsa ve birden çok varyant
        // varsa menünün başına "Otomatik" eklenir; seçilirse Media3 bant genişliğine
        // göre varyant seçer, tavan (`hlsMaxHeight`) master süzülerek uygulanır.
        val hasAuto = e.hlsMasterUrl != null && e.hlsVariants.size > 1
        val autoOption = VideoOption(id = VideoOption.AUTO_ID, height = 0, codec = "", bitrate = 0)
        // Aynı yükseklikte HLS (avc1) + SABR (vp9/av01) yan yana durabilir: kimlikler
        // itag'dan farklıdır, sıra yükseklik azalan + kararlıdır.
        val baseOptions = (hlsOptions + directOptions + sabrOptions)
            .distinctBy { it.id }
            .sortedByDescending { it.height }
        val allOptions = if (hasAuto) listOf(autoOption) + baseOptions else baseOptions

        // **Kodek öncelikli varsayılan seçim** (2026-12-16): HLS varyantları, doğrudan
        // adaptif formatlar ve SABR formatları tek aday havuzunda yarışır; sıra
        // AV1 → VP9 → AVC1/H.264 (`TrackSelector`), sonra sınıra kadar en yüksek çözünürlük,
        // sonra bit hızı. SABR adayı kazanırsa WebPO token bu anda üretilir; token yoksa ya
        // da üretilemezse SABR dışı en iyi adaya (HLS/direct) düşülür — tokensiz SABR
        // 60. saniyede `attestation required` ile kesilirdi.
        val choiceCandidates = ArrayList<TrackSelector.Candidate>()
        val choiceKinds = ArrayList<VideoChoice>()
        // Aday nesneleri yukarıda (`candidates`, `directCandidates`) aynı sırayla kuruldu;
        // ikinci kez kurmak yerine aynıları havuza girer.
        for (i in candidates.indices) {
            choiceCandidates += candidates[i]
            choiceKinds += VideoChoice.Hls(i)
        }
        for (i in directCandidates.indices) {
            choiceCandidates += directCandidates[i]
            choiceKinds += VideoChoice.Direct(i)
        }
        if (sabrAudio != null) {
            for ((i, v) in sabrVideos.withIndex()) {
                choiceCandidates +=
                    TrackSelector.Candidate(
                        v.itag,
                        v.codecs.ifBlank { v.mimeType },
                        v.height,
                        v.bitrate,
                        v.fps,
                    )
                choiceKinds += VideoChoice.Sabr(i)
            }
        }
        fun bestChoice(includeSabr: Boolean): VideoChoice? {
            val kept =
                choiceCandidates.indices.filter {
                    includeSabr || choiceKinds[it] !is VideoChoice.Sabr
                }
            if (kept.isEmpty()) return null
            val subset = kept.map { choiceCandidates[it] }
            val index = TrackSelector.pickVideoIndex(subset, videoHeightCap(), supportedVideoCodecs)
                ?: return null
            return choiceKinds[kept[index!!]]
        }

        fun sabrVideoStreams(
            selectedVideo: SabrFormatInfo,
            audioFormat: SabrFormatInfo,
            options: List<VideoOption>,
            selectedId: String,
            poToken: String,
        ): VideoStreams {
            val videoUrl = e.sabrUrl!!
            val configB64 = e.sabrConfigB64!!
            val videoMime = selectedVideo.mimeType.substringBefore(';').trim().ifBlank { "video/webm" }
            val audioMime = audioFormat.mimeType.substringBefore(';').trim().ifBlank { "audio/webm" }
            return VideoStreams(
                videoId = video,
                channelId = ChannelId(e.channelId),
                title = e.title,
                durationSeconds = e.durationSeconds,
                audio = StreamTrack(
                    url = videoUrl,
                    itag = audioFormat.itag,
                    mimeType = audioMime,
                    codecs = audioFormat.codecs,
                    bitrate = audioFormat.bitrate,
                    durationMs = durationMs,
                    initRange = null,
                    indexRange = null,
                    isVideoOnly = false,
                    sampleRate = audioFormat.audioSampleRate ?: 0,
                    channels = audioFormat.audioChannels ?: 0,
                ),
                video = StreamTrack(
                    url = videoUrl,
                    itag = selectedVideo.itag,
                    mimeType = videoMime,
                    codecs = selectedVideo.codecs,
                    bitrate = selectedVideo.bitrate,
                    durationMs = durationMs,
                    initRange = null,
                    indexRange = null,
                    isVideoOnly = true,
                    width = selectedVideo.width,
                    height = selectedVideo.height,
                ),
                audioDashManifest = "",
                videoDashManifest = "",
                subtitles = e.subtitles,
                videoOptions = options,
                selectedVideoOption = selectedId,
                downloadOptions = muxedOptions,
                isLive = false,
                isDvr = false,
                liveHlsUrl = null,
                progressiveUrl = e.progressiveUrl,
                sabr = SabrStreams(
                    url = videoUrl,
                    ustreamerConfigB64 = configB64,
                    clientVersion = e.sabrClientVersion,
                    videoItag = selectedVideo.itag,
                    audioItag = audioFormat.itag,
                    videoMime = videoMime,
                    audioMime = audioMime,
                    videoHeight = selectedVideo.height,
                    videoCodec = selectedVideo.codecs,
                    videoWidth = selectedVideo.width,
                    videoBitrate = selectedVideo.bitrate,
                    audioCodec = audioFormat.codecs,
                    audioBitrate = audioFormat.bitrate,
                    audioSampleRate = audioFormat.audioSampleRate ?: 0,
                    audioChannels = audioFormat.audioChannels ?: 0,
                    userAgent = WebEmbeddedPlayer.SABR_USER_AGENT,
                    poToken = poToken,
                    visitorData = e.visitorData,
                ),
            )
        }

        // Açıkça SABR seçeneği istenmişse (ör. `video-243`) token **bu anda** üretilir.
        // Sağlayıcı yoksa/başarısızsa SABR akışı dönülmez; aşağıdaki normal HLS/progressive
        // seçimi (bilinmeyen kimlik davranışı) neyi gerçekten seçtiyse onu döndürür.
        val requestedSabr = effectiveOption?.let { id ->
            sabrVideos.firstOrNull { format -> VideoOption.idOf(format.itag) == id }
                ?.takeIf { sabrAudio != null }
        }
        if (requestedSabr != null) {
            val poToken = resolvePoToken()
            if (poToken != null) {
                return sabrVideoStreams(requestedSabr, sabrAudio!!, allOptions, effectiveOption!!, poToken)
            }
        }

        // **Varsayılan seçim** (option == null ya da tanınmayan kimlik): kodek öncelikli
        // ortak havuz. Açıkça istenen SABR seçimi token üretemediyse burada SABR yeniden
        // denenmez; HLS/direct kendi varsayılanına düşer.
        // Servisin SABR'siz yeniden çözümlemesi (SABR reddedildi): tanınan bir kimliktir;
        // havuzdan SABR çıkarılır, kalan adaylar aynı kodek önceliğiyle yarışır.
        val noSabr = effectiveOption == VideoOption.NO_SABR_ID
        // Hızlı başlangıç: HLS varyantı ya da doğrudan çift varsa SABR/token havuzu atlanır
        // (hızlı seçim ilgili dalda yapılır). Yalnız SABR kaldıysa normal havuz çalışır.
        val canFastStart =
            fastStart && (e.hlsVariants.isNotEmpty() || (directOptions.isNotEmpty() && directAudios.isNotEmpty()))
        val optionKnown =
            canFastStart || (effectiveOption != null && allOptions.any { it.id == effectiveOption })
        var preferred: VideoChoice? = null
        if ((!optionKnown || noSabr) && requestedSabr == null) {
            val best = bestChoice(includeSabr = !noSabr)
            if (best is VideoChoice.Sabr) {
                val format = sabrVideos[best.index]
                val poToken = resolvePoToken()
                if (poToken != null) {
                    return sabrVideoStreams(
                        format,
                        sabrAudio!!,
                        allOptions,
                        VideoOption.idOf(format.itag),
                        poToken,
                    )
                }
                preferred = bestChoice(includeSabr = false)
            } else {
                preferred = best
            }
        }

        if (e.hlsVariants.isNotEmpty()) {
            val wantsAuto = effectiveOption == VideoOption.AUTO_ID && hasAuto
            val requested =
                effectiveOption?.takeIf { it != VideoOption.FAST_START_ID }?.let { id ->
                    allOptions.firstOrNull { it.id == id }
                }
            val chosenIndex =
                if (fastStart) {
                    // **Hızlı başlangıç**: token istemeyen HLS yolu, H.264 + ≤480p öncelikli.
                    TrackSelector.pickFastStartIndex(candidates, videoHeightCap(), supportedVideoCodecs)
                } else {
                    requested?.let { chosen ->
                        candidates.indexOfFirst { VideoOption.idOf(it.itag) == chosen.id }
                            .takeIf { it >= 0 }
                    } ?: (preferred as? VideoChoice.Hls)?.index
                        ?: TrackSelector.pickVideoIndex(candidates, videoHeightCap(), supportedVideoCodecs)
                }
            if (wantsAuto && chosenIndex != null) {
                val master = e.hlsMasterUrl!!
                val nsig = nsigCache
                // Master'daki varyant URL'leri zaten n'si çözülmüş; her varyant playlist'inin
                // segment n'leri de okuma sırasında çözülebilsin diye hepsi çözülür (bir kez).
                // İndirilen metin oynatıcıya prefetch olarak taşınır: Media3 aynı varyant
                // playlist'ini ikinci kez ağdan çekmez.
                val prefetched = LinkedHashMap<String, String>()
                for (v in e.hlsVariants) {
                    if (v.url !in checkedPlaylists) {
                        val fetched = embeddedPlayer.completeNsigAndGetText(e.playerJs, v.url, nsig)
                        if (fetched != null) {
                            checkedPlaylists += v.url
                            prefetched[NsigUrls.rewrite(v.url, nsig)] = fetched
                        }
                    }
                }
                val rep = e.hlsVariants[chosenIndex]
                return VideoStreams(
                    videoId = video,
                    channelId = ChannelId(e.channelId),
                    title = e.title,
                    durationSeconds = e.durationSeconds,
                    audio = StreamTrack(
                        url = "", itag = 0, mimeType = "audio/mp4", codecs = "", bitrate = 0,
                        durationMs = durationMs, initRange = null, indexRange = null, isVideoOnly = false,
                    ),
                    video = StreamTrack(
                        url = master, itag = rep.itag, mimeType = "video/mp4", codecs = rep.codec,
                        bitrate = rep.bitrate, durationMs = durationMs, initRange = null,
                        indexRange = null, isVideoOnly = false, width = rep.width, height = rep.height,
                        fps = rep.fps,
                    ),
                    audioDashManifest = "",
                    videoDashManifest = "",
                    subtitles = e.subtitles,
                    videoOptions = allOptions,
                    selectedVideoOption = VideoOption.AUTO_ID,
                    downloadOptions = muxedOptions,
                    isLive = false,
                    isDvr = false,
                    liveHlsUrl = null,
                    hlsUrl = master,
                    hlsNsig = nsig.toMap(),
                    hlsPrefetchedPlaylists = prefetched,
                    hlsMaxHeight = videoHeightCap(),
                    progressiveUrl = e.progressiveUrl,
                )
            }
            if (chosenIndex != null) {
                val chosen = e.hlsVariants[chosenIndex]
                // Seçilen varyantın playlist metnindeki segment n değerleri (genelde master ile
                // aynı çıkar; yine de bilinmeyen varsa çözülür).
                val nsig = nsigCache
                // Playlist bir kez çözüldüyse (aynı video kalite değişimi) ağa tekrar çıkma.
                // İlk indirmede metin prefetch olarak oynatıcıya verilir (ikinci GET yok).
                var prefetchedText: String? = null
                if (chosen.url !in checkedPlaylists) {
                    val fetched = embeddedPlayer.completeNsigAndGetText(e.playerJs, chosen.url, nsig)
                    if (fetched != null) {
                        checkedPlaylists += chosen.url
                        prefetchedText = fetched
                    }
                }
                val hlsUrl = NsigUrls.rewrite(chosen.url, nsig)
                val prefetched =
                    if (prefetchedText != null) mapOf(hlsUrl to prefetchedText) else emptyMap()
                return VideoStreams(
                    videoId = video,
                    channelId = ChannelId(e.channelId),
                    title = e.title,
                    durationSeconds = e.durationSeconds,
                    // HLS yolunda ses/video parça alanları kullanılmaz (tek playlist).
                    audio = StreamTrack(
                        url = "",
                        itag = 0,
                        mimeType = "audio/mp4",
                        codecs = "",
                        bitrate = 0,
                        durationMs = durationMs,
                        initRange = null,
                        indexRange = null,
                        isVideoOnly = false,
                    ),
                    video = StreamTrack(
                        url = hlsUrl,
                        itag = chosen.itag,
                        mimeType = "video/mp4",
                        codecs = chosen.codec,
                        bitrate = chosen.bitrate,
                        durationMs = durationMs,
                        initRange = null,
                        indexRange = null,
                        isVideoOnly = false,
                        width = chosen.width,
                        height = chosen.height,
                        fps = chosen.fps,
                    ),
                    audioDashManifest = "",
                    videoDashManifest = "",
                    subtitles = e.subtitles,
                    videoOptions = allOptions,
                    selectedVideoOption = VideoOption.idOf(chosen.itag),
                    downloadOptions = muxedOptions,
                    isLive = false,
                    isDvr = false,
                    liveHlsUrl = null,
                    hlsUrl = hlsUrl,
                    // Anlık görüntü: paylaşılan nsig sonradan büyüse de oynatmaya giden harita sabit.
                    hlsNsig = nsig.toMap(),
                    hlsPrefetchedPlaylists = prefetched,
                    // HLS oynatma sırasında hata verirse `PlaybackService` bu adrese tek
                    // seferlik düşer (ADR-0017): aynı yanıttan gelen itag 18 (360p).
                    progressiveUrl = e.progressiveUrl,
                )
            }
        }
        // **Doğrudan adaptif çift** (HLS yok, tv_samsung): ses + video `StreamTrack` ve
        // üretilmiş DASH manifestleri. Seçim `TrackSelector` ile; açık `video-<itag>`
        // isteği varsa o itag alınır. Manifest üretilemezse progresif/SABR yollarına düşülür.
        if (directOptions.isNotEmpty() && directAudios.isNotEmpty()) {
            // **Ses izleri / dublaj** (2026-12-17): `tv_samsung` doğrudan adresli ses
            // formatları `audioTrack` künyesi taşır (ör. K-AO_1Z-pPI: `tr` özgün + `en-US`
            // dublaj). Aynı gruplama (`AudioTrackSelection`) özgün izi başa alır; varsayılan
            // ses özgün izin en iyi formatıdır, tüm izler kendi DASH manifestiyle taşınır.
            val directAudioInfos =
                directAudios.mapIndexed { index, format ->
                    AudioStreamInfo(
                        index = index,
                        itag = format.itag,
                        codec = format.codecs,
                        bitrate = format.bitrate,
                        audioTrackId = format.audioTrackId,
                        language = format.language,
                        name = format.audioTrackName,
                        kind = format.audioKind,
                        isAutoDubbed = format.isAutoDubbed,
                    )
                }
            val directAudioGroups = AudioTrackSelection.groups(directAudioInfos)
            val defaultAudioMembers =
                directAudioGroups.firstOrNull()?.members?.map { directAudios[it.index] }
                    ?: directAudios
            val audioIndex = TrackSelector.pickAudioIndex(
                defaultAudioMembers.map {
                    TrackSelector.Candidate(
                        itag = it.itag,
                        codec = it.codecs,
                        height = 0,
                        bitrate = it.bitrate,
                    )
                },
            )
            val audioFormat = audioIndex?.let { defaultAudioMembers[it] }
            if (audioFormat != null) {
                val requestedDirect =
                    effectiveOption?.takeIf { it != VideoOption.FAST_START_ID }?.let { id ->
                        directOptions.firstOrNull { it.id == id }
                    }
                val chosenIndex =
                    if (fastStart) {
                        // **Hızlı başlangıç** (tv_samsung doğrudan çift): H.264 + ≤480p öncelikli.
                        TrackSelector.pickFastStartIndex(directCandidates, videoHeightCap(), supportedVideoCodecs)
                    } else {
                        requestedDirect
                            ?.let { chosen ->
                                directCandidates.indexOfFirst {
                                    VideoOption.idOf(it.itag) == chosen.id
                                }.takeIf { it >= 0 }
                            }
                            ?: (preferred as? VideoChoice.Direct)?.index
                            ?: TrackSelector.pickVideoIndex(directCandidates, videoHeightCap(), supportedVideoCodecs)
                    }
                if (chosenIndex != null) {
                    val chosen = directVideos[chosenIndex]
                    val direct = try {
                        val audioTrack = DashManifests.of(
                            DashManifests.adaptiveStream(audioFormat),
                            isVideoOnly = false,
                            e.durationSeconds,
                            languageTag = directAudioGroups.firstOrNull()?.language,
                        )
                        val videoTrack = DashManifests.of(
                            DashManifests.adaptiveStream(chosen),
                            isVideoOnly = true,
                            e.durationSeconds,
                        )
                        val directAudioTracks: List<AudioTrackStreams> =
                            if (directAudioGroups.size > 1) {
                                directAudioGroups
                                    .mapNotNull { group ->
                                        val candidatesInGroup =
                                            group.members.map { directAudios[it.index] }
                                        val best =
                                            TrackSelector.pickAudioIndex(
                                                candidatesInGroup.map {
                                                    TrackSelector.Candidate(
                                                        itag = it.itag,
                                                        codec = it.codecs,
                                                        height = 0,
                                                        bitrate = it.bitrate,
                                                    )
                                                },
                                            )?.let { candidatesInGroup[it] }
                                                ?: return@mapNotNull null
                                        runCatching {
                                            val playable =
                                                DashManifests.of(
                                                    stream = DashManifests.adaptiveStream(best),
                                                    isVideoOnly = false,
                                                    durationSecondsFallback = e.durationSeconds,
                                                    languageTag = group.language,
                                                )
                                            AudioTrackStreams(
                                                track = playable.track,
                                                dashManifest = playable.dashManifest,
                                                language = group.language,
                                                name = group.name,
                                                kind = group.kind,
                                                audioTrackId = group.audioTrackId,
                                                isAutoDubbed = group.isAutoDubbed,
                                            )
                                        }.getOrNull()
                                    }
                                    .let { tracks -> if (tracks.size > 1) tracks else emptyList() }
                            } else {
                                emptyList()
                            }
                        val selectedId = VideoOption.idOf(chosen.itag)
                        VideoStreams(
                            videoId = video,
                            channelId = ChannelId(e.channelId),
                            title = e.title,
                            durationSeconds = e.durationSeconds,
                            audio = audioTrack.track,
                            video = videoTrack.track,
                            audioDashManifest = audioTrack.dashManifest,
                            videoDashManifest = videoTrack.dashManifest,
                            audioTracks = directAudioTracks,
                            subtitles = e.subtitles,
                            videoOptions = allOptions,
                            selectedVideoOption = selectedId,
                            downloadOptions = muxedOptions,
                            isLive = false,
                            isDvr = false,
                            liveHlsUrl = null,
                            progressiveUrl = e.progressiveUrl,
                        )
                    } catch (_: Exception) {
                        null
                    }
                    if (direct != null) return direct
                }
            }
        }

        val progressiveUrl = e.progressiveUrl
        if (progressiveUrl == null) {
            // Ne HLS ne progressive: ilk çözümlemede token üretilmez, dolayısıyla SABR
            // akışı da başlatılamaz (SABR açık seçimde yukarıda döndü).
            throw IllegalStateException(
                "${LogRef.of(video.value)}: yedek akış yok (ne HLS varyantı ne progressive)",
            )
        }
        // Tek dosyalık (muxed) progressive: ses ve görüntü aynı URL'de. `audio` parçası bu
        // yolda kullanılmaz (DASH/progressive-çift dalına girilmez); alanlar boş kalır.
        val audio = StreamTrack(
            url = "",
            itag = 0,
            mimeType = "audio/mp4",
            codecs = "",
            bitrate = 0,
            durationMs = durationMs,
            initRange = null,
            indexRange = null,
            isVideoOnly = false,
        )
        val videoTrack = StreamTrack(
            url = progressiveUrl,
            itag = e.itag,
            mimeType = e.mimeType.ifBlank { "video/mp4" },
            codecs = "",
            bitrate = e.bitrate,
            durationMs = durationMs,
            initRange = null,
            indexRange = null,
            // Muxed dosya: yalnız video değil — sesi de taşır.
            isVideoOnly = false,
            width = e.width,
            height = e.height,
            fps = e.fps,
        )
        return VideoStreams(
            videoId = video,
            channelId = ChannelId(e.channelId),
            title = e.title,
            durationSeconds = e.durationSeconds,
            audio = audio,
            video = videoTrack,
            audioDashManifest = "",
            videoDashManifest = "",
            subtitles = e.subtitles,
            // HLS yoksa menü yalnız SABR adaptif seçeneklerini sunar; seçim yoksa
            // varsayılan davranış progressive itag 18 olarak kalır (selected null).
            videoOptions = if (sabrOptions.isNotEmpty()) allOptions else emptyList(),
            selectedVideoOption = null,
            downloadOptions = muxedOptions,
            isLive = false,
            isDvr = false,
            liveHlsUrl = null,
            progressiveUrl = progressiveUrl,
        )
    }
}

/**
 * Extractor istisnası "oturum aç" demek mi? Mesaj biçimi: `Got error LOGIN_REQUIRED:
 * "Please sign in"` (İngilizce sabit; extractor'ın kendi metni). Ayrı tür
 * ([SignInConfirmNotBotException]) çağıran tarafta tip ile yakalanır.
 */

internal fun isSignInRequired(message: String?): Boolean =
    message?.contains("LOGIN_REQUIRED") == true
