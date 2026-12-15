package dev.eytb

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import dev.eytb.data.HttpResult
import dev.eytb.data.PoTokenProvider
import java.util.Base64

/**
 * WebPO (BotGuard) PO-token üretimi — `bgutils-js` akışının minimal, saf Kotlin portu.
 *
 * Akış (bgutils 4.0.3 `Challenge.create` + `PoToken.generate` + `WebPoMinter`):
 * 1. `POST /$rpc/google.internal.waa.v1.Waa/Create` gövdesi `[requestKey]` → challenge
 *    (obfuscated `[null, "<descramble>"]` ya da doğrudan `[[…]]`).
 * 2. WebView'da `interpreterJavascript` çalıştırılır → `globalThis[globalName].a(program, …)`
 *    ile VM kurulur, `asyncSnapshotFunction` çağrılır; `botguardResponse` ve
 *    `webPoSignalOutput` (minter fonksiyonu) aynı WebView oturumunda tutulur.
 * 3. `POST /$rpc/google.internal.waa.v1.Waa/GenerateIT` gövdesi
 *    `[requestKey, botguardResponse]` → `[integrityToken, ttl, …]`.
 * 4. WebView'da aynı oturumdaki `webPoSignalOutput[0](integrityTokenBytes)` minter'ı
 *    `visitorData` üzerine çalıştırılır; `Uint8Array` base64url token dizgisine çevrilir.
 *
 * Token **visitorData'ya bağlanır** (streaming PO tokeni; player tokeni videoId'ye bağlanır —
 * bkz. bgutils README "Token Types" ve NewPipe `PoTokenProviderImpl`). Token bellekte
 * visitorData anahtarıyla önbelleklenir (varsayılan 30 dk); hatalar kısa süre (1 dk) negatif
 * önbelleklenir. Üretim `synchronized` tek uçuştur: eşzamanlı `streams()` çağrıları ikinci
 * kez BotGuard çalıştırmaz.
 *
 * Ağ ve JS yan etkileri enjekte edilir: JVM testleri `fetch` ve `jsEval` sahteleriyle akışı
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
) : PoTokenProvider {

    private data class CacheEntry(val token: String?, val expiresAtMs: Long)

    private data class Challenge(
        val interpreterJavascript: String,
        val program: String,
        val globalName: String,
    )

    private val lock = Any()
    private val cache = LinkedHashMap<String, CacheEntry>(8, 0.75f, true)

    override fun token(visitorData: String, videoId: String): String? {
        if (visitorData.isBlank()) return null
        synchronized(lock) {
            val now = nowMs()
            cache[visitorData]?.let { entry ->
                if (now < entry.expiresAtMs) return entry.token
                cache.remove(visitorData)
            }
            val token = runCatching { generate(visitorData) }.getOrNull()
            val entry = CacheEntry(
                token = token,
                expiresAtMs = now + if (token != null) tokenTtlMs else negativeTtlMs,
            )
            cache[visitorData] = entry
            trimCache()
            return token
        }
    }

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

    private fun generate(visitorData: String): String? {
        return try {
            val challenge = fetchChallenge() ?: return null
            val botguardResponse = jsEval(buildInitScript(challenge), FILENAME_INIT)
                ?.takeIf { it.isNotBlank() }
                ?: return null
            val integrityToken = fetchIntegrityToken(botguardResponse) ?: return null
            // GVS, streaming token'ı visitorData blob'unun içindeki 11 karakterlik kimliğe
            // bağlar; blob'un tamamına bağlamak 60 s sonra reddedilir (Flow `VisitorId`).
            val minted = jsEval(buildMintScript(integrityToken, gvsBinding(visitorData)), FILENAME_MINT)
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it != "null" && it != "undefined" }
                ?: return null
            minted
        } finally {
            runCatching { closeJs() }
        }
    }

    private fun fetchChallenge(): Challenge? {
        val response = post(CREATE_URL, "[" + JsonWriter.string(requestKey) + "]") ?: return null
        val text = String(response.body, Charsets.UTF_8)
        return parseChallenge(text)
    }

    private fun fetchIntegrityToken(botguardResponse: String): String? {
        val body = "[" + JsonWriter.string(requestKey) + "," + JsonWriter.string(botguardResponse) + "]"
        val response = post(GENERATE_IT_URL, body) ?: return null
        val text = String(response.body, Charsets.UTF_8)
        val root = runCatching { JsonParser.array().from(text) }.getOrNull() ?: return null
        val token = runCatching { root.getString(0) }.getOrNull()
        return token?.takeIf { it.isNotBlank() }
    }

    private fun post(url: String, body: String): HttpResult? {
        val result = fetch(
            "POST",
            url,
            WAA_HEADERS,
            body.toByteArray(Charsets.UTF_8),
        )
        if (result.code !in 200..299 || result.body.isEmpty()) return null
        return result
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
            .replace("__INTERPRETER__", interpreter)
            .replace("__PROGRAM__", program)
            .replace("__GLOBAL_NAME__", globalName)
    }

    private fun buildMintScript(integrityToken: String, visitorData: String): String {
        return MINT_SCRIPT
            .replace("__INTEGRITY_TOKEN__", JsonWriter.string(integrityToken))
            .replace("__CONTENT_BINDING__", JsonWriter.string(visitorData))
    }

    companion object {
        /** `youtubei-js` web örneği + NewPipe `PoTokenWebView` içindeki web request key. */
        const val REQUEST_KEY = "O43z0dpjhgX20SCx4KAo"
        const val GOOG_API_KEY = "AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw"
        const val GOOG_BASE_URL = "https://jnn-pa.googleapis.com"
        const val WAA_RPC_BASE = "$GOOG_BASE_URL/\$rpc/google.internal.waa.v1.Waa"
        const val CREATE_URL = "$WAA_RPC_BASE/Create"
        const val GENERATE_IT_URL = "$WAA_RPC_BASE/GenerateIT"
        const val USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36(KHTML, like Gecko)"
        const val TOKEN_TTL_MS = 30 * 60 * 1000L
        const val NEGATIVE_TTL_MS = 60 * 1000L
        private const val CACHE_MAX = 16
        const val FILENAME_INIT = "webpo-init"
        const val FILENAME_MINT = "webpo-mint"
        private const val VISITOR_ID_START = 2
        private const val VISITOR_ID_LENGTH = 11
        private val VISITOR_ID_PATTERN = Regex("[A-Za-z0-9_-]{$VISITOR_ID_LENGTH}")

        private val WAA_HEADERS: Map<String, List<String>> = linkedMapOf(
            "content-type" to listOf("application/json+protobuf"),
            "x-goog-api-key" to listOf(GOOG_API_KEY),
            "x-user-agent" to listOf("grpc-web-javascript/0.1"),
            "user-agent" to listOf(USER_AGENT),
        )

        /**
         * BotGuard VM yükleme + snapshot. bgutils 4.0.3 `BotGuardClient.load()` ve
         * `snapshot()` sırasının portu: `vm.a` callback'i (vmSetupCallback) gecikmeli
         * çağrılabileceği için deferred promise ile beklenir; `webPoSignalOutput` aynı
         * WebView oturumunda `globalThis.__eytbWebPo` altında mint adımına bırakılır.
         */
        private const val INIT_SCRIPT = """
(async () => {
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
         * `contentBinding` (visitorData) bağlı WebPO token üretir; base64url döndürür.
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
