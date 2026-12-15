package dev.eytb.data

import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import dev.eytb.policy.VideoId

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
 * 5. `streamingData.formats`'tan progresif format (itag 18, 360p, ses+görüntü birlikte) alınır;
 *    adresteki `n` (nsig) parametresi player JS'iyle çözülür — ham değerle googlevideo 403
 *    döner (bkz. [YoutubeNsigSolver]).
 *
 * Her istek [HttpFetcher]'dan geçer: `Offline` bayrağı, imzalı URL gizliliği (loglama yok) ve
 * zaman sayacı (`ServerTimeFetcher`) yedeğe de uygulanır. Adresler loglanmaz; çözülmüş akış
 * adresi `VideoStreams` içinde oynatıcıya gider, kalıcılaşmaz.
 */
internal class WebEmbeddedPlayer(
    private val fetcher: HttpFetcher,
    private val solver: YoutubeNsigSolver? = null,
) {

    /** Yedeğin verdiği akış bilgisi. [progressiveUrl] imzalı (n çözülmüş) adrestir — loglanmaz. */
    data class Embedded(
        val progressiveUrl: String,
        val itag: Int,
        val mimeType: String,
        val width: Int,
        val height: Int,
        val fps: Int,
        val bitrate: Int,
        val channelId: String,
        val title: String,
        val durationSeconds: Long,
    )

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
            ),
            body = null,
        )
        if (embed.code !in 200..299 || embed.body.isEmpty()) return null
        val html = String(embed.body, Charsets.UTF_8)

        val context = jsonObjectAfter(html, "\"INNERTUBE_CONTEXT\":") ?: return null
        val client = context.getObject("client") ?: return null
        val clientVersion = stringField(html, "INNERTUBE_CLIENT_VERSION") ?: return null
        val jsUrl = stringField(html, "jsUrl") ?: return null
        val encryptedHostFlags =
            jsonObjectAfter(html, "\"WEB_PLAYER_CONTEXT_CONFIGS\":")
                ?.getObject("WEB_PLAYER_CONTEXT_CONFIG_ID_EMBEDDED_PLAYER")
                ?.getString("encryptedHostFlags")
        val cookies = cookiesOf(embed.headers)
        val playerJs = fetchPlayerJs(jsUrl) ?: return null
        val sts = STS.find(playerJs)?.groupValues?.getOrNull(1)?.toIntOrNull()

        // yt-dlp'nin `_extract_context` yaptığı gibi: dil/saat dilimi sabit; gömülü bağlam.
        client.put("hl", "en")
        client.put("timeZone", "UTC")
        client.put("utcOffsetMinutes", 0)
        client.put("acceptHeader", ACCEPT)
        val thirdParty = context.getObject("thirdParty") ?: JsonObject()
        thirdParty.put("embedUrl", EMBED_REFERER)
        context.put("thirdParty", thirdParty)

        val contentPlaybackContext = JsonObject().apply {
            put("html5Preference", "HTML5_PREF_WANTS")
            if (sts != null) put("signatureTimestamp", sts)
            if (!encryptedHostFlags.isNullOrBlank()) put("encryptedHostFlags", encryptedHostFlags)
        }
        val body = JsonObject().apply {
            put("context", context)
            put("videoId", video.value)
            put("playbackContext", JsonObject().apply { put("contentPlaybackContext", contentPlaybackContext) })
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }

        val headers = linkedMapOf(
            "Content-Type" to listOf("application/json"),
            "User-Agent" to listOf(UA),
            "Accept" to listOf(ACCEPT),
            "Accept-Language" to listOf(ACCEPT_LANG),
            "Sec-Fetch-Mode" to listOf("navigate"),
            "X-Youtube-Client-Name" to listOf(CLIENT_NUMBER),
            "X-Youtube-Client-Version" to listOf(clientVersion),
            "Origin" to listOf("https://www.youtube.com"),
            "X-Goog-Visitor-Id" to listOf(client.getString("visitorData").orEmpty()),
        )
        if (cookies.isNotEmpty()) headers["Cookie"] = listOf(cookies)

        val response = fetcher.execute(
            method = "POST",
            url = "$PLAYER_URL?prettyPrint=false",
            headers = headers,
            body = JsonWriter.string(body).toByteArray(Charsets.UTF_8),
        )
        if (response.code !in 200..299 || response.body.isEmpty()) return null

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
            ?: return null
        val rawUrl = format.getString("url")?.takeIf { it.isNotBlank() } ?: return null
        val url = deobfuscate(playerJs, rawUrl) ?: return null

        return Embedded(
            progressiveUrl = url,
            itag = format.getInt("itag"),
            mimeType = format.getString("mimeType").orEmpty().substringBefore(';').trim(),
            width = format.getInt("width"),
            height = format.getInt("height"),
            fps = format.getInt("fps"),
            bitrate = format.getInt("bitrate"),
            channelId = channelId,
            title = details.getString("title").orEmpty(),
            durationSeconds = details.getString("lengthSeconds")?.toLongOrNull() ?: 0L,
        )
    }

    /**
     * Adresteki `n` (nsig) parametresini player JS'iyle çözer.
     * Sorgu biçimi (`?n=` / `&n=`) ve yol biçimi (`/n/<değer>/`, HLS adresleri) desteklenir.
     * Adreste `n` yoksa adres olduğu gibi döner; `n` var ama çözülemezse `null` (ham adresle
     * googlevideo zaten 403 verir — uydurma değer konmaz).
     */
    private fun deobfuscate(playerJs: String, url: String): String? {
        val query = N_QUERY.find(url)
        if (query != null) {
            val raw = query.groupValues[1]
            val solved = solve(playerJs, raw) ?: return null
            val prefix = query.value.dropLast(raw.length)
            return url.substring(0, query.range.first) + prefix + solved + url.substring(query.range.last + 1)
        }
        val path = N_PATH.find(url)
        if (path != null) {
            val raw = path.groupValues[1]
            val solved = solve(playerJs, raw) ?: return null
            return url.replace("/n/$raw/", "/n/$solved/")
        }
        return url
    }

    private fun solve(playerJs: String, raw: String): String? =
        solver?.solve(playerJs, listOf(raw))?.get(raw)

    /** Player JS'ini indirir; indirilemezse `null`. */
    private fun fetchPlayerJs(jsUrl: String): String? {
        val url = if (jsUrl.startsWith("http")) jsUrl else "https://www.youtube.com$jsUrl"
        val response = fetcher.execute(
            method = "GET",
            url = url,
            headers = mapOf("User-Agent" to listOf(UA)),
            body = null,
        )
        if (response.code !in 200..299 || response.body.isEmpty()) return null
        return String(response.body, Charsets.UTF_8)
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

        private val STS = Regex("""(?:signatureTimestamp|sts)\s*:\s*(\d{5,8})""")
        private val N_QUERY = Regex("""[?&]n=([^&]+)""")
        private val N_PATH = Regex("""/n/([^/]+)/""")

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
