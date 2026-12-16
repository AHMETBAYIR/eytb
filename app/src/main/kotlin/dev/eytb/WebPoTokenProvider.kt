package dev.eytb

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import dev.eytb.data.HttpResult
import dev.eytb.data.PoTokenProvider
import java.util.Base64

/**
 * WebPO (BotGuard) PO-token üretimi.
 *
 * İki akış denenir; **önce sayfa attestation'ı** (Flow `PageBootstrap`/`PagePoToken`,
 * commit `1ee128f`), olmazsa eski `jnn-pa` `Waa/Create` akışı yedek kalır:
 *
 * 1. **Sayfa akışı (tercih edilen):** `GET https://www.youtube.com/?app=desktop&persist_app=1`
 *    (tarayıcı UA, `Accept-Language: en-US`, sabit `Cookie: PREF=hl=en&gl=US&app=desktop`;
 *    çerez **saklanmaz**, yanıttaki `Set-Cookie` yok sayılır) → [PageBootstrap.parse]:
 *    `ytcfg.set` içinden `INNERTUBE_CONTEXT` (ziyaretçi + istemci sürümü), `EVENT_ID`,
 *    cihaz bayrakları (`html5_generate_content_po_token` → videoId'ye, session → ziyaretçiye
 *    bağlama) ve `window.ytAtN` içindeki BotGuard challenge'ı (`program`, `globalName`,
 *    gömülü interpreter ya da `interpreterUrl`). WebView sayfa origin'inde
 *    (`https://www.youtube.com`) önce `window.yt.config_.EVENT_ID` kurulur, interpreter
 *    çalıştırılır, `vm.a(program, …)` + `asyncSnapshotFunction` ile `botguardResponse`
 *    ve `webPoSignalOutput` alınır. `POST WAA/GenerateIT` `[requestKey, botguardResponse]`
 *    → integrity token → aynı WebView'da `webPoSignalOutput[0]` minter'ı ile bağlama
 *    kimliği (içerik → videoId, oturum → sayfanın visitorData'sı) üzerine base64url token.
 * 2. **jnn yedeği:** `POST WAA/Create` `[requestKey]` → açık challenge → WebView init/snapshot
 *    → `POST WAA/GenerateIT` → minter'ı 11 karakterlik ziyaretçi kimliğine bağla. Bu token
 *    WEB SABR'da 60 s'de "attestation pending" kalabilir; sayfa akışı başarısızsa token'sız
 *    kalmamak için korunur.
 *
 * Token **bellekte** önbelleklenir: sayfa token'ı videoId'ye bağlı olabildiğinden anahtar
 * `visitorData|videoId`'dir; jnn yedeği `visitorData` başına önbelleklenir. Ömür **sunucunun
 * `GenerateIT` yanıtındaki `estimatedTtlSecs`** (gerçekte ~12 sa; üst sınır 24 sa); alan yoksa
 * ya da anlamsızsa öntanımlı 30 dk. Hatalar kısa süre (1 dk) negatif önbelleklenir. Üretim `synchronized` tek uçuştur.
 * Ağ ve JS yan etkileri enjekte edilir: JVM testleri `fetch`/`jsEval` sahteleriyle akışı
 * emülatörsüz doğrular; üründe `fetch` `AppContainer.fetcher`'a, `jsEval` Android WebView
 * oturumuna ([WebViewPoEvaluator]) bağlanır. Hata mesajları/loglar token/yanıt gövdesi
 * taşımaz; `token()` asla istisna fırlatmaz.
 */
class WebPoTokenProvider(
    private val fetch: (method: String, url: String, headers: Map<String, List<String>>, body: ByteArray?) -> HttpResult,
    private val jsEval: (script: String, filename: String) -> String?,
    private val closeJs: () -> Unit = {},
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val requestKey: String = REQUEST_KEY,
    private val tokenTtlMs: Long = TOKEN_TTL_MS,
    private val negativeTtlMs: Long = NEGATIVE_TTL_MS,
    /** Sayfa GET'i, interpreter GET'i ve WAA POST'larında kullanılan UA; WebView ile aynı olmalı. */
    private val browserUserAgent: String = USER_AGENT,
    /** Sayfa challenge'ı akışını dener; kapatılırsa doğrudan jnn yedeği kullanılır. */
    private val pageAttestationEnabled: Boolean = true,
    /** Yalnız uzunluk/durum bilgisi taşıyan tanı satırları (token/HTML asla). */
    private val onDebug: (String) -> Unit = {},
) : PoTokenProvider {

    private data class CacheEntry(val token: String?, val expiresAtMs: Long)

    private data class Challenge(
        val interpreterJavascript: String,
        val program: String,
        val globalName: String,
        val prelude: String = "",
    )

    private data class PageResult(
        val token: String,
        val binding: PageBootstrap.Binding,
        /** Sunucunun bildirdiği integrity-token ömrü (sn); yoksa [TOKEN_TTL_MS] kullanılır. */
        val ttlSecs: Long? = null,
    ) {
        /** Ömrü ms'ye çevirir; geçersiz/aşırı değerlerde [fallback] (güvenli öntanımlı). */
        fun ttlMs(fallback: Long): Long =
            ttlMsOf(ttlSecs, fallback)
    }

    /** JNN yedeği üretim sonucu — token + sunucu ömrü. */
    private data class JnnResult(val token: String, val ttlSecs: Long? = null) {
        fun ttlMs(fallback: Long): Long =
            ttlMsOf(ttlSecs, fallback)
    }

    private val lock = Any()
    private val cache = LinkedHashMap<String, CacheEntry>(16, 0.75f, true)

    override fun token(visitorData: String, videoId: String): String? {
        if (visitorData.isBlank()) return null
        synchronized(lock) {
            val now = nowMs()
            val pageKey = pageCacheKey(visitorData, videoId)
            val jnnKey = jnnCacheKey(visitorData)
            if (pageAttestationEnabled) {
                cache[pageKey]?.let { entry ->
                    if (now < entry.expiresAtMs) return entry.token
                    cache.remove(pageKey)
                }
            }
            cache[jnnKey]?.let { entry ->
                if (now < entry.expiresAtMs) return entry.token
                cache.remove(jnnKey)
            }
            val negativeKey = negativeCacheKey(visitorData, videoId)
            cache[negativeKey]?.let { entry ->
                if (now < entry.expiresAtMs) return null
                cache.remove(negativeKey)
            }

            val page =
                if (pageAttestationEnabled) {
                    runCatching { generateFromPage(videoId) }
                        .onFailure { onDebug("page akışı hata: ${it.javaClass.simpleName}") }
                        .getOrNull()
                } else {
                    null
                }
            val token: String?
            val key: String
            var ttlMs = tokenTtlMs
            if (page != null) {
                token = page.token
                key = pageKey
                ttlMs = page.ttlMs(tokenTtlMs)
                onDebug(
                    "page token hazır: binding=${page.binding} uzunluk=${page.token.length} " +
                        "ttl=${ttlMs / 1000}s",
                )
            } else {
                if (pageAttestationEnabled) onDebug("page token yok, jnn yedeğine düşülüyor")
                val jnn =
                    runCatching { generateFromJnn(visitorData) }
                        .onFailure { onDebug("jnn akışı hata: ${it.javaClass.simpleName}") }
                        .getOrNull()
                token = jnn?.token
                key = jnnKey
                ttlMs = jnn?.ttlMs(tokenTtlMs) ?: tokenTtlMs
                if (token != null) {
                    onDebug("jnn token hazır: uzunluk=${token.length} ttl=${ttlMs / 1000}s")
                }
            }
            if (token != null) {
                cache[key] = CacheEntry(token = token, expiresAtMs = now + ttlMs)
                cache.remove(negativeKey)
                trimCache()
                return token
            }
            cache[negativeKey] = CacheEntry(token = null, expiresAtMs = now + negativeTtlMs)
            trimCache()
            return null
        }
    }

    // ---- Sayfa attestation akışı (Flow PageBootstrap/PagePoToken) ----

    private fun generateFromPage(videoId: String): PageResult? {
        val html = fetchHomePage() ?: return null
        val boot =
            runCatching { PageBootstrap.parse(html, clientName = "WEB", watchConfigId = WATCH_CONFIG_ID) }
                .getOrElse {
                    onDebug("page ayrıştırma hatası: ${it.javaClass.simpleName}")
                    return null
                }
        if (boot.binding == PageBootstrap.Binding.NONE) {
            onDebug("page bağlama yok (binding=NONE)")
            return null
        }
        val interpreter =
            boot.interpreterJavascript?.takeIf { it.isNotBlank() }
                ?: boot.interpreterUrl?.let { downloadInterpreter(it) }
                ?: run {
                    onDebug("page interpreter yok")
                    return null
                }
        val bindingIdentifier =
            when (boot.binding) {
                PageBootstrap.Binding.CONTENT -> videoId
                PageBootstrap.Binding.SESSION -> boot.visitorData
                PageBootstrap.Binding.NONE -> return null
            }
        onDebug(
            "page bootstrap: binding=${boot.binding} program=${boot.program.length}B " +
                "interpreter=${interpreter.length}B event=${boot.eventId.isNotEmpty()}",
        )
        return try {
            val challenge =
                Challenge(
                    interpreterJavascript = interpreter,
                    program = boot.program,
                    globalName = boot.globalName,
                    prelude = pagePrelude(boot.eventId),
                )
            val botguardResponse =
                jsEval(buildInitScript(challenge), FILENAME_INIT)
                    ?.takeIf { it.isNotBlank() }
                    ?: return null
            val integrity = fetchIntegrityToken(botguardResponse) ?: return null
            val minted =
                jsEval(buildMintScript(integrity.token, bindingIdentifier), FILENAME_MINT)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() && it != "null" && it != "undefined" }
                    ?: return null
            PageResult(minted, boot.binding, integrity.ttlSecs)
        } finally {
            runCatching { closeJs() }
        }
    }

    private fun fetchHomePage(): String? {
        val headers =
            mapOf(
                "User-Agent" to listOf(browserUserAgent),
                "Accept-Language" to listOf(HOME_ACCEPT_LANGUAGE),
                "Cookie" to listOf(HOME_COOKIE),
            )
        val response = fetch("GET", HOME_URL, headers, null)
        if (response.code !in 200..299 || response.body.isEmpty()) {
            onDebug("page GET http=${response.code} gövde=${response.body.size}B")
            return null
        }
        return String(response.body, Charsets.UTF_8)
    }

    private fun downloadInterpreter(url: String): String? {
        val response =
            fetch(
                "GET",
                url,
                mapOf("User-Agent" to listOf(browserUserAgent)),
                null,
            )
        if (response.code !in 200..299 || response.body.isEmpty()) {
            onDebug("interpreter GET http=${response.code} gövde=${response.body.size}B")
            return null
        }
        return String(response.body, Charsets.UTF_8)
    }

    private fun pagePrelude(eventId: String): String =
        "window.yt = window.yt || {}; window.yt.config_ = window.yt.config_ || {}; " +
            "window.yt.config_.EVENT_ID = ${JsonWriter.string(eventId)};"

    // ---- jnn Waa/Create yedeği ----

    private fun generateFromJnn(visitorData: String): JnnResult? {
        return try {
            val challenge = fetchChallenge() ?: return null
            val botguardResponse =
                jsEval(buildInitScript(challenge), FILENAME_INIT)
                    ?.takeIf { it.isNotBlank() }
                    ?: return null
            val integrity = fetchIntegrityToken(botguardResponse) ?: return null
            // GVS, streaming token'ı visitorData blob'unun içindeki 11 karakterlik kimliğe
            // bağlar; blob'un tamamına bağlamak 60 s sonra reddedilir (Flow `VisitorId`).
            val minted =
                jsEval(buildMintScript(integrity.token, gvsBinding(visitorData)), FILENAME_MINT)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() && it != "null" && it != "undefined" }
                    ?: return null
            JnnResult(minted, integrity.ttlSecs)
        } finally {
            runCatching { closeJs() }
        }
    }

    private fun fetchChallenge(): Challenge? {
        val response = post(CREATE_URL, "[" + JsonWriter.string(requestKey) + "]") ?: return null
        val text = String(response.body, Charsets.UTF_8)
        return parseChallenge(text)
    }

    private data class IntegrityToken(val token: String, val ttlSecs: Long?)

    /**
     * `POST WAA/GenerateIT` → `[integrityToken, estimatedTtlSecs, …]`. Sunucu ömrü
     * **kullanılır** (0.9.1; önceden sabit 30 dk sayılıyordu, gerçekte ~12 saatti — her
     * 30 dakikada bir gereksiz ana-sayfa + WebView turu demekti). Ömür alanı yoksa ya da
     * anlamsızsa (≤0 ya da [MAX_TTL_SECS] üstü) sabit öntanımlıya düşülür.
     */
    private fun fetchIntegrityToken(botguardResponse: String): IntegrityToken? {
        val body = "[" + JsonWriter.string(requestKey) + "," + JsonWriter.string(botguardResponse) + "]"
        val response = post(GENERATE_IT_URL, body) ?: return null
        val text = String(response.body, Charsets.UTF_8)
        val root = runCatching { JsonParser.array().from(text) }.getOrNull() ?: return null
        val token = runCatching { root.getString(0) }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val ttl = runCatching { root.getLong(1) }.getOrNull()
        return IntegrityToken(token, ttl)
    }

    private fun post(url: String, body: String): HttpResult? {
        val result =
            fetch(
                "POST",
                url,
                waaHeaders(),
                body.toByteArray(Charsets.UTF_8),
            )
        if (result.code !in 200..299 || result.body.isEmpty()) return null
        return result
    }

    private fun waaHeaders(): Map<String, List<String>> =
        linkedMapOf(
            "content-type" to listOf("application/json+protobuf"),
            "x-goog-api-key" to listOf(GOOG_API_KEY),
            "x-user-agent" to listOf("grpc-web-javascript/0.1"),
            "user-agent" to listOf(browserUserAgent),
        )

    // ---- Ortak yardımcılar ----

    private fun pageCacheKey(visitorData: String, videoId: String): String = "page:$visitorData|$videoId"

    private fun jnnCacheKey(visitorData: String): String = "jnn:$visitorData"

    private fun negativeCacheKey(visitorData: String, videoId: String): String = "neg:$visitorData|$videoId"

    private fun gvsBinding(visitorData: String): String = extractVisitorId(visitorData) ?: visitorData

    /** `visitorData` base64url protobuf'unun ilk alanındaki 11 karakterlik ziyaretçi kimliği. */
    private fun extractVisitorId(visitorData: String): String? {
        return try {
            val decoded = java.net.URLDecoder.decode(visitorData, Charsets.UTF_8.name()).trimEnd('=')
            val padded = decoded.padEnd(decoded.length + (4 - decoded.length % 4) % 4, '=')
            val bytes = Base64.getUrlDecoder().decode(padded)
            if (bytes.size < VISITOR_ID_START + VISITOR_ID_LENGTH) return null
            val id = String(bytes, VISITOR_ID_START, VISITOR_ID_LENGTH, Charsets.UTF_8)
            id.takeIf { VISITOR_ID_PATTERN.matches(it) }
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun trimCache() {
        while (cache.size > CACHE_MAX) {
            val eldest = cache.keys.firstOrNull() ?: break
            cache.remove(eldest)
        }
    }

    private fun parseChallenge(raw: String): Challenge? {
        val root = runCatching { JsonParser.array().from(raw) }.getOrNull() ?: return null
        val data: JsonArray = when {
            root.size > 1 && root[1] is String -> {
                val descrambled = descrambleChallenge(root.getString(1)) ?: return null
                runCatching { JsonParser.array().from(descrambled) }.getOrNull() ?: return null
            }
            root.size > 0 && root[0] is JsonArray -> root.getArray(0) ?: return null
            else -> return null
        }
        val interpreterJavascript = findWrappedScript(data) ?: return null
        val program = runCatching { data.getString(4) }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val globalName = runCatching { data.getString(5) }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        return Challenge(interpreterJavascript, program, globalName)
    }

    /** `wrappedScript` `[null, …, "<script>"]` dizisinin ilk boş olmayan dizgisini alır. */
    private fun findWrappedScript(data: JsonArray): String? {
        val direct = runCatching { data.getString(1) }.getOrNull()
        if (!direct.isNullOrBlank()) return direct
        val wrapped = runCatching { data.getArray(1, null) }.getOrNull() ?: return null
        for (i in 0 until wrapped.size) {
            val value = wrapped[i]
            if (value is String && value.isNotEmpty()) return value
        }
        return null
    }

    /**
     * `bgutils` descramble: challenge base64'ünü `-_.` → `+/=` eşle, çöz, her bayta 97 ekle,
     * UTF-8 metin olarak JSON dizisi gibi yorumla.
     */
    private fun descrambleChallenge(scrambled: String): String? {
        val mapped = buildString(scrambled.length) {
            for (ch in scrambled.trim()) {
                append(
                    when (ch) {
                        '-', '+' -> '+'
                        '_' -> '/'
                        '.' -> '='
                        else -> ch
                    },
                )
            }
        }
        if (mapped.isEmpty()) return null
        val padded = mapped + "=".repeat((4 - mapped.length % 4) % 4)
        val bytes = runCatching { Base64.getDecoder().decode(padded) }.getOrNull()
            ?: runCatching { Base64.getUrlDecoder().decode(padded) }.getOrNull()
            ?: return null
        val shifted = ByteArray(bytes.size) { index ->
            ((bytes[index].toInt() and 0xff) + 97).and(0xff).toByte()
        }
        return String(shifted, Charsets.UTF_8)
    }

    private fun buildInitScript(challenge: Challenge): String {
        val interpreter = JsonWriter.string(challenge.interpreterJavascript)
        val program = JsonWriter.string(challenge.program)
        val globalName = JsonWriter.string(challenge.globalName)
        return INIT_SCRIPT
            .replace("__PRELUDE__", challenge.prelude)
            .replace("__INTERPRETER__", interpreter)
            .replace("__PROGRAM__", program)
            .replace("__GLOBAL_NAME__", globalName)
    }

    private fun buildMintScript(integrityToken: String, identifier: String): String {
        return MINT_SCRIPT
            .replace("__INTEGRITY_TOKEN__", JsonWriter.string(integrityToken))
            .replace("__CONTENT_BINDING__", JsonWriter.string(identifier))
    }

    companion object {
        /** `youtubei-js` web örneği + NewPipe `PoTokenWebView` içindeki web request key. */
        const val REQUEST_KEY = "O43z0dpjhgX20SCx4KAo"
        const val GOOG_API_KEY = "AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw"
        const val GOOG_BASE_URL = "https://jnn-pa.googleapis.com"
        const val WAA_RPC_BASE = "$GOOG_BASE_URL/\$rpc/google.internal.waa.v1.Waa"
        const val CREATE_URL = "$WAA_RPC_BASE/Create"
        const val GENERATE_IT_URL = "$WAA_RPC_BASE/GenerateIT"
        const val HOME_URL = "https://www.youtube.com/?app=desktop&persist_app=1"
        const val HOME_COOKIE = "PREF=hl=en&gl=US&app=desktop"
        const val HOME_ACCEPT_LANGUAGE = "en-US"
        const val WATCH_CONFIG_ID = "WEB_PLAYER_CONTEXT_CONFIG_ID_KEVLAR_WATCH"
        const val USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36(KHTML, like Gecko)"
        const val TOKEN_TTL_MS = 30 * 60 * 1000L
        const val NEGATIVE_TTL_MS = 60 * 1000L

        /** Sunucunun bildirdiği ömür için üst sınır (sn): 24 sa. Üstü anlamsız → öntanımlı. */
        const val MAX_TTL_SECS = 24 * 60 * 60L
        private const val CACHE_MAX = 32
        const val FILENAME_INIT = "webpo-init"
        const val FILENAME_MINT = "webpo-mint"
        private const val VISITOR_ID_START = 2
        private const val VISITOR_ID_LENGTH = 11
        private val VISITOR_ID_PATTERN = Regex("[A-Za-z0-9_-]{$VISITOR_ID_LENGTH}")

        /**
         * BotGuard VM yükleme + snapshot. bgutils 4.0.3 `BotGuardClient.load()` ve
         * `snapshot()` sırasının portu: `vm.a` callback'i (vmSetupCallback) gecikmeli
         * çağrılabileceği için deferred promise ile beklenir; `webPoSignalOutput` aynı
         * WebView oturumunda `globalThis.__eytbWebPo` altında mint adımına bırakılır.
         * `__PRELUDE__` sayfa challenge'ında `window.yt.config_.EVENT_ID` kurar; jnn'de boştur.
         */
        private const val INIT_SCRIPT = """
(async () => {
  __PRELUDE__
  new Function(__INTERPRETER__)();
  const vm = globalThis[__GLOBAL_NAME__];
  if (!vm || !vm.a) throw new Error('botguard vm unavailable');
  let resolveVmFunctions;
  const vmFunctionsPromise = new Promise(function(resolve) { resolveVmFunctions = resolve; });
  const telemetry = function() {};
  const loggerFunctions = [function(){}, function(){}, function(){}, function(){}, function(){}];
  const ret = await vm.a(__PROGRAM__, function(asyncSnapshotFunction, shutdownFunction, passEventFunction, checkCameraFunction) {
    resolveVmFunctions({
      asyncSnapshotFunction: asyncSnapshotFunction,
      shutdownFunction: shutdownFunction,
      passEventFunction: passEventFunction,
      checkCameraFunction: checkCameraFunction
    });
  }, true, undefined, telemetry, [[], []], undefined, false, loggerFunctions);
  const syncSnapshotFunction = ret && ret[0];
  const vmFunctions = await Promise.race([
    vmFunctionsPromise,
    new Promise(function(_, reject) { setTimeout(function() { reject(new Error('vm functions timeout')); }, 10000); })
  ]);
  if (!vmFunctions || !vmFunctions.asyncSnapshotFunction) throw new Error('snapshot function unavailable');
  const webPoSignalOutput = [];
  const botguardResponse = await new Promise(function(resolve, reject) {
    let done = false;
    const timer = setTimeout(function() {
      if (!done) { done = true; reject(new Error('snapshot timeout')); }
    }, 15000);
    try {
      vmFunctions.asyncSnapshotFunction(function(response) {
        if (done) return;
        done = true;
        clearTimeout(timer);
        resolve(response);
      }, [undefined, undefined, webPoSignalOutput, undefined]);
    } catch (e) {
      if (!done) { done = true; clearTimeout(timer); reject(e); }
    }
  });
  globalThis.__eytbWebPo = { webPoSignalOutput: webPoSignalOutput };
  return String(botguardResponse);
})()
"""

        /**
         * Aynı WebView oturumundaki `webPoSignalOutput[0]` minter'ı ile integrity token'dan
         * `contentBinding` bağlı WebPO token üretir; base64url döndürür.
         */
        private const val MINT_SCRIPT = """
(async () => {
  const state = globalThis.__eytbWebPo;
  if (!state || !state.webPoSignalOutput || !state.webPoSignalOutput[0]) throw new Error('PMD:Undefined');
  function b64ToU8(s) {
    s = s.replace(/-/g, '+').replace(/_/g, '/').replace(/\./g, '=');
    while (s.length % 4 !== 0) s += '=';
    const bin = atob(s);
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  }
  const mintCallback = await state.webPoSignalOutput[0](b64ToU8(__INTEGRITY_TOKEN__));
  if (typeof mintCallback !== 'function') throw new Error('APF:Failed');
  const result = await mintCallback(new TextEncoder().encode(__CONTENT_BINDING__));
  if (!result) throw new Error('YNJ:Undefined');
  if (!(result instanceof Uint8Array)) throw new Error('ODM:Invalid');
  let binary = '';
  for (let i = 0; i < result.length; i++) binary += String.fromCharCode(result[i]);
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_');
})()
"""
    }
}

/**
 * Sunucu ömrü (`estimatedTtlSecs`) → ms. Geçersiz (≤ 0) ya da aşırıysa (üst sınır
 * [WebPoTokenProvider.MAX_TTL_SECS]) güvenli öntanımlıya düşer. Sayfa akışı ve JNN yedeği
 * aynı kuralı kullanır — iki kopya iki farklı ömür demekti.
 */
private fun ttlMsOf(ttlSecs: Long?, fallback: Long): Long =
    ttlSecs?.takeIf { it > 0 && it <= WebPoTokenProvider.MAX_TTL_SECS }?.let { it * 1000L } ?: fallback
