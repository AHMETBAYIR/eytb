package dev.eytb.data

import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import dev.eytb.gate.NsigUrls
import dev.eytb.gate.SubtitleTrack
import dev.eytb.policy.VideoId
import java.util.Base64

/**
 * **web_embedded yedeği** — YouTube "oturum doğrulaması istiyor" (LOGIN_REQUIRED) ya da
 * "oynatılamaz" (UNPLAYABLE) dediğinde extractor'ın asıl istemcisi (VisionOS) akış veremez.
 *
 * Ölçüldü (2026-12-15, cihaz + curl): Murat Özdemir kanalının videoları VisionOS/WEB/TV
 * istemcilerinde `LOGIN_REQUIRED` dönüyor; **gömme oynatıcı istemcisi** (`WEB_EMBEDDED_PLAYER`,
 * istemci no 56) aynı video için `status=OK` + akış veriyor — hesapsız, PoToken'sız.
 * yt-dlp de bu yüzden `web_embedded` istemcisini yedek olarak kullanıyor
 * (`_video.py`: "web_embedded can work around sign-in request present on some non-agegated
 * videos").
 *
 * Akış (yt-dlp `_video.py` web_embedded mantığı, 2026-12):
 * 1. `GET /embed/<video>?html5=1` — `Referer: https://www.reddit.com/` (YouTube dışı herhangi
 *    bir adres: "gömülü" bağlam sinyali). Yanıttaki `Set-Cookie` çerezleri toplanır.
 * 2. Sayfadan `INNERTUBE_CONTEXT` (client bağlamı), `INNERTUBE_CLIENT_VERSION`, `jsUrl` ve
 *    `WEB_PLAYER_CONTEXT_CONFIGS…encryptedHostFlags` okunur.
 * 3. `GET jsUrl` → player JS'i (hem `signatureTimestamp` hem `n` çözümü için).
 * 4. `POST /youtubei/v1/player?prettyPrint=false` — `WEB_EMBEDDED_PLAYER` bağlamı +
 *    `thirdParty.embedUrl`, `contentPlaybackContext` (html5Preference, sts, encryptedHostFlags),
 *    `contentCheckOk`, `racyCheckOk`; `X-Goog-Visitor-Id` ve çerezler taşınır.
 * 5. `streamingData`: **HLS** master manifesti (`hlsManifestUrl`) ve **progresif** format
 *    (itag 18, 360p, ses+görüntü birlikte). Adreslerdeki `n` (nsig) parametreleri player JS'iyle
 *    çözülür (ham değerle googlevideo 403 döner; bkz. [YoutubeNsigSolver]).
 * 6. HLS varsa: master manifesti çekilir, varyantlar (144p…1080p) ayrıştırılır, varyant
 *    adreslerindeki `n` değerleri de çözülür. **Seçilen varyantın** playlist metnindeki
 *    segment `n` değerleri çağıran tarafta [completeNsigAndGetText] ile çözülür.
 *
 * Her istek [HttpFetcher]'dan geçer: `Offline` bayrağı, imzalı URL gizliliği (loglama yok) ve
 * zaman sayacı (`ServerTimeFetcher`) yedeğe de uygulanır. Adresler loglanmaz; çözülmüş akış
 * adresi `VideoStreams` içinde oynatıcıya gider, kalıcılaşmaz.
 */
internal class WebEmbeddedPlayer(
    private val fetcher: HttpFetcher,
    private val solver: YoutubeNsigSolver? = null,
    /** Player JS'inin kalıcı deposu (cross-launch); varsayılan bellek dışına yazmaz. */
    private val playerJsStore: PlayerJsStore = PlayerJsStore.None,
) {

    /** HLS varyantı — master manifestteki `#EXT-X-STREAM-INF` satırından. */
    data class Variant(
        val itag: Int,
        val width: Int,
        val height: Int,
        val fps: Int,
        /** Video kodek ailesi (ör. `avc1.640020`); ses kodeki ayıklanır. */
        val codec: String,
        val bitrate: Int,
        /** Varyant playlist adresi; `n` değerleri çözülmüş. */
        val url: String,
    )

    /**
     * Yedeğin verdiği akış bilgisi. Adresler imzalıdır (n çözülmüş) — loglanmaz.
     * [progressiveUrl] itag 18 (360p) tek dosyalık akıştır; HLS yoksa kullanılır.
     */
    data class Embedded(
        val progressiveUrl: String?,
        val itag: Int,
        val mimeType: String,
        val width: Int,
        val height: Int,
        val fps: Int,
        val bitrate: Int,
        val channelId: String,
        val title: String,
        val durationSeconds: Long,
        val hlsVariants: List<Variant> = emptyList(),
        /** `n` eşlemesi (`ham → çözülmüş`); oynatıcı playlist/parça adreslerini bununla değiştirir. */
        val nsig: Map<String, String> = emptyMap(),
        /** Player JS'i — seçilen varyantın playlist n değerlerini çözmek için [completeNsigAndGetText]. */
        val playerJs: String = "",
        /** Akışı hangi istemci verdi (`web_embedded`, `tv_samsung`, `visionos`, `mweb`). */
        val client: String = "web_embedded",
        /** Embed bağlamındaki `INNERTUBE_CONTEXT.client.visitorData` — WebPO streaming token bağlaması. */
        val visitorData: String? = null,
        /** Altyazı parçaları (`captions…captionTracks` → TTML; ADR-0020). Boş olabilir. */
        val subtitles: List<SubtitleTrack> = emptyList(),
        /**
         * **Canlı yayın mı** (ADR-0021)? `playabilityStatus.liveStreamability` ya da
         * `videoDetails.isLive`. Canlıda yedek, normal canlı yolu gibi master HLS ile oynar;
         * kalite menüsü ve indirme sunulmaz (normal canlıdaki sözleşme).
         */
        val isLive: Boolean = false,
        /** Master HLS manifesti (`hlsManifestUrl`, n çözülmüş) — canlı yedekte `liveHlsUrl`. */
        val hlsMasterUrl: String? = null,
        /** SABR (`serverAbrStreamingUrl`) — `n` çözülmüş adres; yoksa `null`. */
        val sabrUrl: String? = null,
        /** `videoPlaybackUstreamerConfig` baytları Base64 (URL-safe) olarak. */
        val sabrConfigB64: String? = null,
        /** SABR isteğindeki `StreamerContext.clientInfo.clientVersion`. */
        val sabrClientVersion: String = "",
        /** URL'siz `adaptiveFormats` video adayları (VP9/AV1 filtrelemesi çağıranda). */
        val sabrVideoFormats: List<SabrFormatInfo> = emptyList(),
        /** URL'siz `adaptiveFormats` ses adayları (Opus tercihi çağıranda). */
        val sabrAudioFormats: List<SabrFormatInfo> = emptyList(),
        /**
         * Doğrudan adresli (`url`) `adaptiveFormats` video adayları — `tv_samsung` yanıtı.
         * Adreslerdeki `n` çözülmüştür; DASH manifesti bunlardan üretilir.
         */
        val directVideoFormats: List<SabrFormatInfo> = emptyList(),
        /** Doğrudan adresli `adaptiveFormats` ses adayları (`n` çözülmüş). */
        val directAudioFormats: List<SabrFormatInfo> = emptyList(),
    )

    /** Bir InnerTube istemci kimliği — `web_embedded` dışındaki ek denemeler için. */
    private class ExtraClient(
        val key: String,
        val name: String,
        val version: String,
        val number: String,
        val userAgent: String,
        val extra: Map<String, Any> = emptyMap(),
    )

    /** Player yanıtından süzülen akış bilgisi (istemciden bağımsız). */
    private data class Parsed(
        val channelId: String,
        val title: String,
        val durationSeconds: Long,
        val progressiveUrl: String?,
        val itag: Int,
        val mimeType: String,
        val width: Int,
        val height: Int,
        val fps: Int,
        val bitrate: Int,
        val hlsVariants: List<Variant>,
        val nsig: Map<String, String>,
        val subtitles: List<SubtitleTrack>,
        val isLive: Boolean,
        val hlsMasterUrl: String?,
        val sabrUrl: String? = null,
        val sabrConfigB64: String? = null,
        val sabrClientVersion: String = "",
        val sabrVideoFormats: List<SabrFormatInfo> = emptyList(),
        val sabrAudioFormats: List<SabrFormatInfo> = emptyList(),
        val directVideoFormats: List<SabrFormatInfo> = emptyList(),
        val directAudioFormats: List<SabrFormatInfo> = emptyList(),
        val visitorData: String? = null,
        /** `adaptiveFormats` içindeki **ayrı ses izi** sayısı (dublajı olan video > 1). */
        val audioTrackCount: Int = 1,
    )

    /**
     * **Player JS önbelleği** (ADR-0018): `jsUrl` → 2 MB'lık `base.js` metni. YouTube player
     * JS'i bir oturumda aynı kalır (`jsUrl` sürüm hash'i taşır); yedek videolar arasında
     * geçişte 2 MB indirme + gecikme tekrarlanmaz. Son 2 URL tutulur; jsUrl değişince eski
     * kayıt kendiliğinden düşer (sınır aşılınca temizlenir).
     */
    private val playerJsCache = LinkedHashMap<String, String>()

    /** Asla istisna fırlatmaz: yedek yol başarısızsa `null` (çağıran asıl hatayı kullanır). */
    fun fetch(video: VideoId): Embedded? = runCatching { fetchOrNull(video) }.getOrNull()

    private fun fetchOrNull(video: VideoId): Embedded? {
        val embed = fetcher.execute(
            method = "GET",
            url = "$EMBED_BASE/${video.value}?html5=1",
            headers = mapOf(
                "User-Agent" to listOf(UA),
                "Accept-Language" to listOf(ACCEPT_LANG),
                "Referer" to listOf(EMBED_REFERER),
                // yt-dlp misafir oturumda SOCS=CAI gönderiyor; gömme sayfası çerezsiz
                // istekte bu onay çerezini bekliyor.
                "Cookie" to listOf(SOCS_COOKIE),
            ),
            body = null,
        )
        if (embed.code !in 200..299 || embed.body.isEmpty()) return null
        val html = String(embed.body, Charsets.UTF_8)

        val context = jsonObjectAfter(html, "\"INNERTUBE_CONTEXT\":") ?: return null
        val client = context.getObject("client") ?: return null
        val visitorData = client.getString("visitorData").orEmpty()
        val clientVersion = stringField(html, "INNERTUBE_CLIENT_VERSION") ?: return null
        val jsUrl = stringField(html, "jsUrl") ?: return null
        val encryptedHostFlags =
            jsonObjectAfter(html, "\"WEB_PLAYER_CONTEXT_CONFIGS\":")
                ?.getObject("WEB_PLAYER_CONTEXT_CONFIG_ID_EMBEDDED_PLAYER")
                ?.getString("encryptedHostFlags")
        val cookies = cookiesOf(embed.headers)
        val playerJs = fetchPlayerJs(jsUrl) ?: return null
        val sts = STS.find(playerJs)?.groupValues?.getOrNull(1)?.toIntOrNull()

        // **1) web_embedded** (birincil yedek): embed bağlamı + gömülü bağlam alanları.
        // yt-dlp'nin `_extract_context` yaptığı gibi: dil/saat dilimi sabit; gömülü bağlam.
        client.put("hl", "en")
        client.put("timeZone", "UTC")
        client.put("utcOffsetMinutes", 0)
        client.put("acceptHeader", ACCEPT)
        val thirdParty = context.getObject("thirdParty") ?: JsonObject()
        thirdParty.put("embedUrl", EMBED_REFERER)
        context.put("thirdParty", thirdParty)

        val embedPlaybackContext = JsonObject().apply {
            put("html5Preference", "HTML5_PREF_WANTS")
            if (sts != null) put("signatureTimestamp", sts)
            if (!encryptedHostFlags.isNullOrBlank()) put("encryptedHostFlags", encryptedHostFlags)
        }
        val embedBody = JsonObject().apply {
            put("context", context)
            put("videoId", video.value)
            put("playbackContext", JsonObject().apply { put("contentPlaybackContext", embedPlaybackContext) })
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }
        val embedHeaders = linkedMapOf(
            "Content-Type" to listOf("application/json"),
            "User-Agent" to listOf(UA),
            "Accept" to listOf(ACCEPT),
            "Accept-Language" to listOf(ACCEPT_LANG),
            "Sec-Fetch-Mode" to listOf("navigate"),
            "X-Youtube-Client-Name" to listOf(CLIENT_NUMBER),
            "X-Youtube-Client-Version" to listOf(clientVersion),
            "Origin" to listOf("https://www.youtube.com"),
            "X-Goog-Visitor-Id" to listOf(visitorData),
        )
        // SOCS=CAI yanıtın Set-Cookie'siyle birleştirilir; yanıt aynı adı verdiyse o korunur.
        embedHeaders["Cookie"] = listOf(mergedCookies(cookies))

        val embedResponse = runCatching {
            fetcher.execute(
                method = "POST",
                url = "$PLAYER_URL?prettyPrint=false",
                headers = embedHeaders,
                body = JsonWriter.string(embedBody).toByteArray(Charsets.UTF_8),
            )
        }.getOrNull()
        parseResponse(embedResponse, playerJs, clientVersion, visitorData)?.let { parsed ->
            // **Dublajlı yedek video** (2026-12-17, K-AO_1Z-pPI): `web_embedded` yanıtı birden
            // çok ses izi taşıyorsa (ör. Türkçe özgün + İngilizce dublaj) o izler URL'siz/SABR
            // formatlardır — tek ses oynatılabilir. `tv_samsung` aynı videoda ses izlerini
            // **doğrudan adresli** adaptif formatlar olarak verir (dublaj menüsü için şart).
            // Yalnız bu durumda denenir; başarısızsa web_embedded sonucu korunur.
            if (parsed.audioTrackCount > 1) {
                val tv = EXTRA_CLIENTS.firstOrNull { it.key == TV_SAMSUNG_KEY }
                val tvResponse = tv?.let {
                    runCatching { requestAsClient(it, video, visitorData, sts) }.getOrNull()
                }
                val tvParsed = if (tv != null && tvResponse != null) {
                    runCatching { parseResponse(tvResponse, playerJs, tv.version, visitorData) }.getOrNull()
                } else {
                    null
                }
                val tvTracks = tvParsed?.directAudioFormats.orEmpty()
                    .mapNotNull { it.audioTrackId?.takeIf { id -> id.isNotBlank() } }
                    .distinct()
                if (tv != null && tvParsed != null && tvTracks.size > 1) {
                    return toEmbedded(tvParsed, playerJs, client = tv.key)
                }
            }
            return toEmbedded(parsed, playerJs, client = "web_embedded")
        }

        // **2) Ek InnerTube istemcileri**: web_embedded akış veremezse (status != OK, akış yok
        // ya da istek hatası) sırayla denenir. Ölçüm (2026-12-15, Murat videosu): bu videoda
        // hepsi LOGIN_REQUIRED döndü — zincir ucuz bir sigortadır; başka bir video/başka bir
        // gün web_embedded takılıp bunlardan biri akış verirse yedek yine çalışır.
        for (extra in EXTRA_CLIENTS) {
            val response = runCatching { requestAsClient(extra, video, visitorData, sts) }.getOrNull()
            val parsed = runCatching { parseResponse(response, playerJs, extra.version, visitorData) }.getOrNull() ?: continue
            return toEmbedded(parsed, playerJs, client = extra.key)
        }
        return null
    }

    /** [ExtraClient] ile player isteği (embed sayfası yok; ortak `visitorData` + `sts`). */
    private fun requestAsClient(
        extra: ExtraClient,
        video: VideoId,
        visitorData: String,
        sts: Int?,
    ): HttpResult {
        val altClient = JsonObject().apply {
            put("clientName", extra.name)
            put("clientVersion", extra.version)
            put("hl", "en")
            put("gl", "TR")
            put("visitorData", visitorData)
            put("userAgent", extra.userAgent)
            extra.extra.forEach { (key, value) -> put(key, value) }
        }
        val playbackContext = JsonObject().apply {
            put("html5Preference", "HTML5_PREF_WANTS")
            if (sts != null) put("signatureTimestamp", sts)
        }
        val body = JsonObject().apply {
            put("context", JsonObject().apply { put("client", altClient) })
            put("videoId", video.value)
            put("playbackContext", JsonObject().apply { put("contentPlaybackContext", playbackContext) })
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }
        val headers = linkedMapOf(
            "Content-Type" to listOf("application/json"),
            "User-Agent" to listOf(extra.userAgent),
            "Accept" to listOf("*/*"),
            "X-Youtube-Client-Name" to listOf(extra.number),
            "X-Youtube-Client-Version" to listOf(extra.version),
            "Origin" to listOf("https://www.youtube.com"),
            "X-Goog-Visitor-Id" to listOf(visitorData),
            "Cookie" to listOf(SOCS_COOKIE),
        )
        return fetcher.execute(
            method = "POST",
            url = "$PLAYER_URL?prettyPrint=false",
            headers = headers,
            body = JsonWriter.string(body).toByteArray(Charsets.UTF_8),
        )
    }

    /**
     * Player yanıtını akış bilgisine çevirir; kullanışlı akış yoksa `null`.
     * Ortak kural: `playabilityStatus.status == OK`, `videoDetails.channelId` dolu,
     * en az bir kullanılabilir akış (HLS varyantı ya da progressive) ve adreslerdeki
     * `n` değerleri çözülebilmiş.
     */
    private fun parseResponse(
        response: HttpResult?,
        playerJs: String,
        clientVersion: String,
        visitorData: String = "",
    ): Parsed? {
        if (response == null || response.code !in 200..299 || response.body.isEmpty()) return null
        val json = JsonParser.`object`().from(String(response.body, Charsets.UTF_8))
        val status = json.getObject("playabilityStatus")?.getString("status")
        if (status != "OK") return null
        val streaming = json.getObject("streamingData") ?: return null
        val details = json.getObject("videoDetails") ?: return null
        val channelId = details.getString("channelId")?.takeIf { it.isNotBlank() } ?: return null

        val formats = streaming.getArray("formats")
        val format = formats
            ?.filterIsInstance<JsonObject>()
            ?.firstOrNull { it.getInt("itag") == 18 && it.getString("url")?.isNotBlank() == true }
            ?: formats?.filterIsInstance<JsonObject>()
                ?.firstOrNull { it.getString("url")?.isNotBlank() == true }
        val rawProgressive = format?.getString("url")?.takeIf { it.isNotBlank() }
        val rawHls = streaming.getString("hlsManifestUrl")?.takeIf { it.isNotBlank() }
        // SABR: sunucu adresi (`serverAbrStreamingUrl`) + `videoPlaybackUstreamerConfig` +
        // URL'siz adaptif formatlar. SABR URL'si de `n` taşır; çözülmeden 403 döner.
        val sabrConfig = SabrConfig.fromPlayerResponse(json)
        val rawSabr = sabrConfig?.serverAbrStreamingUrl?.takeIf { it.isNotBlank() }
        // Doğrudan adresli adaptif formatlar (tv_samsung): SABR URL'si olmasa da okunur.
        val adaptiveFormats = SabrConfig.adaptiveFormatsOf(streaming)
        val rawDirect = adaptiveFormats.filter { it.url.isNotBlank() }

        // n (nsig): progresif URL + HLS manifesti + SABR URL'si + doğrudan adaptif adresler
        // (varsa) tek çözüm çağrısında.
        val nsig = LinkedHashMap<String, String>()
        solveBestEffort(
            playerJs,
            listOfNotNull(rawProgressive, rawHls, rawSabr) + rawDirect.map { it.url },
            nsig,
        )

        val progressiveUrl = rawProgressive
            ?.takeIf { usable(it, nsig) }
            ?.let { NsigUrls.rewrite(it, nsig) }

        val hlsMaster = rawHls?.takeIf { usable(it, nsig) }?.let { NsigUrls.rewrite(it, nsig) }
        val variants = if (hlsMaster != null) {
            loadHlsVariants(playerJs, hlsMaster, nsig)
        } else {
            emptyList()
        }
        val sabrUrl = rawSabr?.takeIf { usable(it, nsig) }?.let { NsigUrls.rewrite(it, nsig) }
        val sabrConfigB64 = if (sabrUrl != null) {
            sabrConfig?.videoPlaybackUstreamerConfig
                ?.takeIf { it.isNotEmpty() }
                ?.let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
        } else {
            null
        }
        // Doğrudan adaptif formatlar: `n` çözülemeyen adres kullanılamaz (ham n → 403).
        val solvedDirect = rawDirect
            .filter { usable(it.url, nsig) }
            .map { it.copy(url = NsigUrls.rewrite(it.url, nsig)) }
        val directVideos = solvedDirect.filter {
            it.mimeType.startsWith("video/", ignoreCase = true)
        }
        val directAudios = solvedDirect.filter {
            it.mimeType.startsWith("audio/", ignoreCase = true)
        }
        val hasDirectPair = directVideos.isNotEmpty() && directAudios.isNotEmpty()

        if (
            progressiveUrl == null && variants.isEmpty() && hlsMaster == null &&
            sabrUrl == null && !hasDirectPair
        ) {
            return null
        }

        // Canlı yayın: **yalnız `videoDetails.isLive == true`** güvenilir işarettir. Ölçüldü
        // (2026-12-15): `playabilityStatus.liveStreamability` VOD yanıtında da dolu geliyor —
        // onu canlı saymak VOD yedeğini canlı yoluna sokup bozuyordu (canary yakaladı).
        val isLive = details.getBoolean("isLive", false)

        return Parsed(
            channelId = channelId,
            title = details.getString("title").orEmpty(),
            durationSeconds = details.getString("lengthSeconds")?.toLongOrNull() ?: 0L,
            progressiveUrl = progressiveUrl,
            itag = format?.getInt("itag") ?: 0,
            mimeType = format?.getString("mimeType").orEmpty().substringBefore(';').trim(),
            width = format?.getInt("width") ?: 0,
            height = format?.getInt("height") ?: 0,
            fps = format?.getInt("fps") ?: 0,
            bitrate = format?.getInt("bitrate") ?: 0,
            hlsVariants = variants,
            nsig = nsig,
            subtitles = parseCaptions(json),
            isLive = isLive,
            hlsMasterUrl = hlsMaster,
            sabrUrl = sabrUrl,
            sabrConfigB64 = sabrConfigB64,
            sabrClientVersion = if (sabrUrl != null) clientVersion else "",
            sabrVideoFormats = if (sabrUrl != null) {
                sabrConfig?.formats.orEmpty().filter { it.mimeType.startsWith("video/", ignoreCase = true) }
            } else {
                emptyList()
            },
            sabrAudioFormats = if (sabrUrl != null) {
                sabrConfig?.formats.orEmpty().filter { it.mimeType.startsWith("audio/", ignoreCase = true) }
            } else {
                emptyList()
            },
            directVideoFormats = directVideos,
            directAudioFormats = directAudios,
            visitorData = visitorData.takeIf { it.isNotBlank() },
            audioTrackCount = audioTrackCountOf(adaptiveFormats),
        )
    }

    /**
     * `captions.playerCaptionsTracklistRenderer.captionTracks` → [SubtitleTrack] (ADR-0020).
     *
     * `baseUrl` çıplak hâlde `text/xml` transcript döndürür (Media3 anlamaz); `Subtitles.ofRaw`
     * `&fmt=ttml` ekler (ölçüldü 2026-12-15: `<tt …>` gövdesi). Ad `name.simpleText` ya da
     * `name.runs[0].text`'ten; otomatik parça `kind == "asr"` ya da `vssId` `a.` ile başlamasından.
     * Ayrıştırma asla patlamaz: bozuk parça düşer, altyazı listesi boş kalabilir.
     */
    private fun parseCaptions(json: JsonObject): List<SubtitleTrack> {
        val tracks = json.getObject("captions")
            ?.getObject("playerCaptionsTracklistRenderer")
            ?.getArray("captionTracks")
            ?: return emptyList()
        val raw = tracks.filterIsInstance<JsonObject>().mapNotNull { track ->
            val base = track.getString("baseUrl")?.trim()?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            val language = track.getString("languageCode")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val name = track.getObject("name")?.let { n ->
                n.getString("simpleText")?.takeIf { it.isNotBlank() }
                    ?: (n.getArray("runs")?.firstOrNull() as? JsonObject)?.getString("text")?.takeIf { it.isNotBlank() }
            } ?: track.getString("trackName")?.takeIf { it.isNotBlank() } ?: language
            val auto = track.getString("kind")?.equals("asr", ignoreCase = true) == true ||
                track.getString("vssId")?.startsWith("a.") == true
            Subtitles.RawCaption(baseUrl = base, languageTag = language, name = name, isAutoGenerated = auto)
        }
        return Subtitles.ofRaw(raw)
    }

    /**
     * `adaptiveFormats` içindeki ayrı ses izi sayısı: `audioTrack.id` farklı olan ses
     * formatları. Kimlik yoksa 1 (tek iz) sayılır — dublaj ancak kimlikle kanıtlanır.
     */
    private fun audioTrackCountOf(formats: List<SabrFormatInfo>): Int {
        val ids = formats
            .filter { it.mimeType.startsWith("audio/", ignoreCase = true) }
            .mapNotNull { it.audioTrackId?.takeIf { id -> id.isNotBlank() } }
            .distinct()
        return if (ids.size > 1) ids.size else 1
    }

    private fun toEmbedded(parsed: Parsed, playerJs: String, client: String): Embedded =
        Embedded(
            progressiveUrl = parsed.progressiveUrl,
            itag = parsed.itag,
            mimeType = parsed.mimeType,
            width = parsed.width,
            height = parsed.height,
            fps = parsed.fps,
            bitrate = parsed.bitrate,
            channelId = parsed.channelId,
            title = parsed.title,
            durationSeconds = parsed.durationSeconds,
            hlsVariants = parsed.hlsVariants,
            nsig = parsed.nsig,
            playerJs = playerJs,
            client = client,
            visitorData = parsed.visitorData,
            subtitles = parsed.subtitles,
            isLive = parsed.isLive,
            hlsMasterUrl = parsed.hlsMasterUrl,
            sabrUrl = parsed.sabrUrl,
            sabrConfigB64 = parsed.sabrConfigB64,
            sabrClientVersion = parsed.sabrClientVersion,
            sabrVideoFormats = parsed.sabrVideoFormats,
            sabrAudioFormats = parsed.sabrAudioFormats,
            directVideoFormats = parsed.directVideoFormats,
            directAudioFormats = parsed.directAudioFormats,
        )

    /**
     * HLS master manifestini indirip varyantları ayrıştırır ve varyant adreslerindeki `n`
     * değerlerini çözer (genelde master URL'yle aynı değerdir; yine de yeni değerler çözülür).
     * İndirilemez/boşsa boş liste (çağıran progresif yedeğe düşer).
     */
    private fun loadHlsVariants(
        playerJs: String,
        masterUrl: String,
        nsig: MutableMap<String, String>,
    ): List<Variant> {
        val response = fetcher.execute(
            method = "GET",
            url = masterUrl,
            headers = mapOf("User-Agent" to listOf(UA)),
            body = null,
        )
        if (response.code !in 200..299 || response.body.isEmpty()) return emptyList()
        val parsed = parseMasterPlaylist(String(response.body, Charsets.UTF_8))
        if (parsed.isEmpty()) return emptyList()
        solveBestEffort(playerJs, parsed.map { it.url }, nsig)
        return parsed
            .filter { usable(it.url, nsig) }
            .map { it.copy(url = NsigUrls.rewrite(it.url, nsig)) }
    }

    /**
     * Seçilen varyantın playlist metnini indirir, bilinmeyen `n` değerlerini (segment URL'leri)
     * çözer, [nsig]'e ekler ve metni (n çözülmüş adresin gövdesi) döndürür — çağıran bu metni
     * `VideoStreams.hlsPrefetchedPlaylists` ile oynatıcıya taşıyıp aynı playlist'in ikinci kez
     * indirilmesini önleyebilir. İndirilemezse ya da bilinmeyen `n` tamamen çözülemezse `null`.
     */
    fun completeNsigAndGetText(
        playerJs: String,
        playlistUrl: String,
        nsig: MutableMap<String, String>,
    ): String? {
        val response = fetcher.execute(
            method = "GET",
            url = NsigUrls.rewrite(playlistUrl, nsig),
            headers = mapOf("User-Agent" to listOf(UA)),
            body = null,
        )
        if (response.code !in 200..299 || response.body.isEmpty()) return null
        val text = String(response.body, Charsets.UTF_8)
        val unknown = text.split('\n')
            .map { it.trim() }
            .filter { it.startsWith("http") }
            .flatMap { NsigUrls.values(it) }
            .filter { !covered(it, nsig) }
            .distinct()
        if (unknown.isEmpty()) return text
        val solved = solver?.solve(playerJs, unknown) ?: return null
        nsig.putAll(solved)
        return if (unknown.all { it in nsig }) text else null
    }

    /** Adres(ler)deki bilinmeyen `n` değerlerini çözer; çözülemeyen olursa sessiz kalır (usable süzer). */
    private fun solveBestEffort(playerJs: String, urls: List<String>, nsig: MutableMap<String, String>) {
        val raws = urls.flatMap { NsigUrls.values(it) }.filter { !covered(it, nsig) }.distinct()
        if (raws.isEmpty()) return
        val solved = solver?.solve(playerJs, raws) ?: return
        nsig.putAll(solved)
    }

    /**
     * `n` değeri ya ham haliyle eşlemede (çözülecek) ya da **çözülmüş haliyle** (adreste hazır).
     *
     * Ölçüldü (2026-12-15): YouTube, çözülmüş `n` ile istenen playlist metninde varyant/segment
     * adreslerini **çözülmüş değerle** döndürüyor. Çözülmüş değeri "yeni ham değer" sanıp bir
     * daha çözmek yanlış değer üretir ve segment 403 yer.
     */
    private fun covered(value: String, nsig: Map<String, String>): Boolean =
        value in nsig || value in nsig.values

    /** Adresteki tüm `n` değerleri çözülmüş (ya da ham ve çözülebilir) mı? (hiç yoksa da evet) */
    private fun usable(url: String, nsig: Map<String, String>): Boolean =
        NsigUrls.values(url).all { covered(it, nsig) }

    /**
     * HLS master playlist metninden varyantları ayrıştırır:
     * `#EXT-X-STREAM-INF:BANDWIDTH=…,CODECS="…",RESOLUTION=WxH,FRAME-RATE=…` satırının ardından
     * gelen adres satırı. Video kodeki ses kodekinden (`mp4a`/`opus`) ayrılır; itag adresteki
     * `/itag/<n>/` parçasından okunur (YouTube master URL'leri itag taşır).
     */
    internal fun parseMasterPlaylist(text: String): List<Variant> {
        val out = ArrayList<Variant>()
        var bandwidth = 0
        var width = 0
        var height = 0
        var fps = 0
        var codec = ""
        for (rawLine in text.split('\n')) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val attrs = line.removePrefix("#EXT-X-STREAM-INF:")
                bandwidth = BANDWIDTH.find(attrs)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                val res = RESOLUTION.find(attrs)
                width = res?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                height = res?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
                fps = FRAME_RATE.find(attrs)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.toInt() ?: 0
                val codecs = CODECS.find(attrs)?.groupValues?.getOrNull(1).orEmpty()
                codec = codecs.split(',')
                    .map { it.trim() }
                    .firstOrNull {
                        it.isNotEmpty() &&
                            !it.contains("mp4a", ignoreCase = true) &&
                            !it.contains("opus", ignoreCase = true)
                    }
                    .orEmpty()
            } else if (!line.startsWith("#") && line.startsWith("http")) {
                val itag = ITAG.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (itag != null && height > 0) {
                    out += Variant(
                        itag = itag,
                        width = width,
                        height = height,
                        fps = fps,
                        codec = codec,
                        bitrate = bandwidth,
                        url = line,
                    )
                }
            }
        }
        return out
    }

    /**
     * Player JS'ini getirir; indirilemezse `null`. Sıra: bellek ([playerJsCache]) → kalıcı
     * depo ([playerJsStore]) → HTTP. Ağdan gelen metin hem belleğe hem diske yazılır
     * (cross-launch cold-start: sonraki süreçte 2 MB yeniden indirilmez).
     */
    private fun fetchPlayerJs(jsUrl: String): String? {
        val cacheKey = playerJsCacheKey(jsUrl)
        synchronized(playerJsCache) {
            playerJsCache[cacheKey]?.let { return it }
        }
        val fromDisk = runCatching { playerJsStore.load(cacheKey) }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
        if (fromDisk != null) {
            rememberPlayerJs(cacheKey, fromDisk)
            return fromDisk
        }
        val url = if (jsUrl.startsWith("http")) jsUrl else "https://www.youtube.com$jsUrl"
        val response = fetcher.execute(
            method = "GET",
            url = url,
            headers = mapOf("User-Agent" to listOf(UA)),
            body = null,
        )
        if (response.code !in 200..299 || response.body.isEmpty()) return null
        val code = String(response.body, Charsets.UTF_8)
        rememberPlayerJs(cacheKey, code)
        runCatching { playerJsStore.save(cacheKey, code) }
        return code
    }

    /** Bellek önbelleğine yazar; sınır aşılınca eski kayıtları temizler (en fazla 2). */
    private fun rememberPlayerJs(cacheKey: String, code: String) {
        synchronized(playerJsCache) {
            if (playerJsCache.size >= PLAYER_JS_CACHE_MAX && !playerJsCache.containsKey(cacheKey)) {
                playerJsCache.clear()
            }
            playerJsCache[cacheKey] = code
        }
    }

    companion object {
        private const val EMBED_BASE = "https://www.youtube.com/embed"
        private const val PLAYER_URL = "https://www.youtube.com/youtubei/v1/player"

        /**
         * Gömmeye verilen dış kaynak adresi (yt-dlp sabiti: "can be any valid non-YouTube URL").
         * Embed sayfası bu `Referer` ile istenir; bağlamda `thirdParty.embedUrl` de bu değerdir.
         */
        private const val EMBED_REFERER = "https://www.reddit.com/"
        private const val UA =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 " +
                "(KHTML, like Gecko) Version/15.5 Safari/605.1.15,gzip(gfe)"
        private const val ACCEPT = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        private const val ACCEPT_LANG = "en-us,en;q=0.5"
        private const val CLIENT_NUMBER = "56"
        private const val PLAYER_JS_CACHE_MAX = 2

        /** Misafir oturum onay çerezi (yt-dlp misafir isteklerinde gönderiyor). */
        internal const val SOCS_COOKIE = "SOCS=CAI"

        /** `Set-Cookie` çerezleriyle SOCS=CAI'yi tek `Cookie` başlığına birleştirir. */
        internal fun mergedCookies(cookies: String): String {
            val parts = cookies.split(';').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.any { it.substringBefore('=').trim().equals("SOCS", ignoreCase = true) }) {
                return parts.joinToString("; ")
            }
            return (listOf(SOCS_COOKIE) + parts).joinToString("; ")
        }

        /** `/s/player/<id>/<dosya>.vflset/...` → `<id>-<dosya>`; kalıp yoksa tam URL. */
        internal fun playerJsCacheKey(jsUrl: String): String {
            val m = PLAYER_JS_KEY.find(jsUrl) ?: return jsUrl
            val id = m.groupValues[1]
            val variant = m.groupValues[2]
            return "$id-$variant"
        }

        private val PLAYER_JS_KEY = Regex("""/s/player/([^/]+)/([^/]+)\.vflset/""")

        private val STS = Regex("""(?:signatureTimestamp|sts)\s*:\s*(\d{5,8})""")

        /**
         * `web_embedded` akış veremezse sırayla denenen InnerTube istemcileri.
         *
         * Kaynak: yt-dlp `_base.py` `INNERTUBE_CLIENTS` (2026-12). İstemci sürümleri YouTube'la
         * birlikte değişir; eski bir sürüm `LOGIN_REQUIRED`/`UNSUPPORTED_CLIENT` döner ve zincir
         * sonraki adıma geçer — bu yüzden burada olmaları risk değil, ucuz bir sigortadır.
         * Ölçüm (2026-12-15, Murat videosu): bu videoda hepsi LOGIN_REQUIRED döndü; yalnız
         * `web_embedded` akış verdi.
         */
        private const val TV_SAMSUNG_KEY = "tv_samsung"

        private val EXTRA_CLIENTS = listOf(
            // tv_samsung — yt-dlp varsayılanı (TVHTML5 5.20260707 / 7, Samsung UKS9800, Tizen
            // 2.4.0). Ölçüldü (2026-12-16): normal videolarda doğrudan adresli adaptif
            // formatlar veriyor (avc1/vp9/av01 + opus/mp4a), HLS yok. Kapılı videoda
            // (j6F-bXTR2K0) LOGIN_REQUIRED döner; web_embedded ilk sırada kalır.
            ExtraClient(
                key = "tv_samsung",
                name = "TVHTML5",
                version = "5.20260707",
                number = "7",
                userAgent = "Mozilla/5.0 (SMART-TV; Linux; Tizen 2.4.0) AppleWebKit/538.1 " +
                    "(KHTML, like Gecko) Version/2.4.0 TV Safari/538.1",
                extra = mapOf(
                    "deviceMake" to "Samsung",
                    "deviceModel" to "UKS9800",
                    "osName" to "Tizen",
                    "osVersion" to "2.4.0",
                ),
            ),
            // visionos — yt-dlp varsayılanı (VISIONOS 1.02 / 101, RealityDevice17,1). Yalnız
            // HLS (`hlsManifestUrl`: avc1 + vp09) verir; `n` player JS ile çözülür.
            ExtraClient(
                key = "visionos",
                name = "VISIONOS",
                version = "1.02",
                number = "101",
                userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 " +
                    "(KHTML, like Gecko) Version/26.0 Safari/605.1.15",
                extra = mapOf(
                    "deviceMake" to "Apple",
                    "deviceModel" to "RealityDevice17,1",
                    "osName" to "visionOS",
                    "osVersion" to "26.5.23O471",
                ),
            ),
            // mweb — token'lı çalışma yolu; son çare olarak korunur.
            ExtraClient(
                key = "mweb",
                name = "MWEB",
                version = "2.20260708.05.00",
                number = "2",
                userAgent = "Mozilla/5.0 (iPad; CPU OS 16_7_10 like Mac OS X) " +
                    "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.6 Mobile/15E148 Safari/604.1,gzip(gfe)",
            ),
        )
        private val BANDWIDTH = Regex("""BANDWIDTH=(\d+)""")
        private val RESOLUTION = Regex("""RESOLUTION=(\d+)x(\d+)""")
        private val FRAME_RATE = Regex("""FRAME-RATE=([\d.]+)""")
        private val CODECS = Regex("""CODECS="([^"]*)"""")
        private val ITAG = Regex("""/itag/(\d+)/""")

        /** SABR POST'larında gömme istemcinin Safari UA'sı (REPORT §3: web_embedded UA'sı). */
        internal const val SABR_USER_AGENT: String = UA

        /** `"KEY":"değer"` biçimindeki düz alanı okur (kaçışsız; sayı/URL alanları). */
        internal fun stringField(html: String, key: String): String? =
            Regex("\"$key\":\"([^\"]+)\"").find(html)?.groupValues?.getOrNull(1)

        /**
         * `marker`dan sonraki ilk JSON nesnesini ({…}) süslü parantez sayarak keser ve parse
         * eder. Dizgi içindeki kaçışlar ve süslü parantezler hesaba katılır. Alan yoksa/bozuksa
         * `null` (uydurma yok).
         */
        internal fun jsonObjectAfter(html: String, marker: String): JsonObject? {
            val markerAt = html.indexOf(marker)
            if (markerAt < 0) return null
            val start = html.indexOf('{', markerAt + marker.length)
            if (start < 0) return null
            var depth = 0
            var inString = false
            var escaped = false
            var end = -1
            var i = start
            while (i < html.length) {
                val c = html[i]
                if (inString) {
                    if (escaped) escaped = false
                    else if (c == '\\') escaped = true
                    else if (c == '"') inString = false
                } else {
                    when (c) {
                        '"' -> inString = true
                        '{' -> depth += 1
                        '}' -> {
                            depth -= 1
                            if (depth == 0) {
                                end = i + 1
                                break
                            }
                        }
                    }
                }
                i += 1
            }
            if (end < 0) return null
            return runCatching { JsonParser.`object`().from(html.substring(start, end)) }.getOrNull()
        }

        /** Yanıt başlıklarındaki `Set-Cookie` çerezlerini `ad=değer; …` istek başlığına çevirir. */
        internal fun cookiesOf(headers: Map<String, List<String>>): String =
            headers.entries
                .filter { it.key.equals("set-cookie", ignoreCase = true) }
                .flatMap { it.value }
                .mapNotNull { raw ->
                    val pair = raw.substringBefore(';').trim()
                    if (pair.contains('=') && pair.substringBefore('=').isNotBlank()) pair else null
                }
                .distinctBy { it.substringBefore('=') }
                .joinToString("; ")
    }
}
