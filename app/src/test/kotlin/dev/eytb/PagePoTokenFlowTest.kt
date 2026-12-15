package dev.eytb

import com.grack.nanojson.JsonParser
import dev.eytb.data.HttpResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Sayfa attestation akışı orkestrasyonu — sahte `fetch`/`jsEval` ile JVM'de:
 * ana sayfa GET'i (UA/cookie/başlıklar) → `PageBootstrap` → interpreter GET'i →
 * EVENT_ID prelude'lu init → WAA GenerateIT → videoya bağlı mint → önbellek;
 * sayfa başarısızsa jnn yedeği; hata/negatif önbellek.
 */
class PagePoTokenFlowTest {

    private data class Call(
        val method: String,
        val url: String,
        val headers: Map<String, List<String>>,
        val body: ByteArray?,
    )

    private val interpreterUrl = "https://www.google.com/js/bg/abc.js"
    private val challenge =
        """{\x22bgChallenge\x22:{\x22program\x22:\x22PROG\x22,\x22globalName\x22:\x22trayride\x22,""" +
            """\x22interpreterUrl\x22:{\x22privateDoNotAccessOrElseTrustedResourceUrlWrappedValue\x22:\x22//www.google.com/js/bg/abc.js\x22}}}"""

    private fun page(
        flags: String = "a=1&html5_generate_content_po_token=true",
        visitorData: String = "CgtWaXNpdG9y%3D",
    ): String =
        """
        <html><script>ytcfg.set({"EVENT_ID":"evt-1"});</script>
        <script>ytcfg.set({"EVENT_ID":"evt-page","VISITOR_DATA":"$visitorData",
          "INNERTUBE_CONTEXT":{"client":{"clientName":"WEB","clientVersion":"2.20261214.11.00"}},
          "WEB_PLAYER_CONTEXT_CONFIGS":{"WEB_PLAYER_CONTEXT_CONFIG_ID_KEVLAR_WATCH":{"serializedExperimentFlags":"$flags"}}});</script>
        <script>window.ytAtN({'R': '$challenge', 'S': 1});</script></html>
        """.trimIndent()

    private fun header(headers: Map<String, List<String>>, name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()

    @Test
    fun `sayfa akisi home GET, interpreter GET, EVENT_ID prelude, GenerateIT ve videoId mint`() {
        val calls = ArrayList<Call>()
        val initScripts = ArrayList<String>()
        val mintScripts = ArrayList<String>()
        var closed = 0
        val ua = "TestWebViewUA/131"
        val fetch: (String, String, Map<String, List<String>>, ByteArray?) -> HttpResult = { method, url, headers, body ->
            calls += Call(method, url, headers, body)
            when (url) {
                WebPoTokenProvider.HOME_URL ->
                    HttpResult(200, emptyMap(), page().toByteArray(), url)
                interpreterUrl ->
                    HttpResult(200, emptyMap(), "INTERPRETER_BODY".toByteArray(), url)
                WebPoTokenProvider.GENERATE_IT_URL ->
                    HttpResult(200, emptyMap(), """["INTEGRITY_PAGE",43200,null,"x"]""".toByteArray(), url)
                else -> error("beklenmeyen URL: $url")
            }
        }
        val provider = WebPoTokenProvider(
            fetch = fetch,
            jsEval = { script, filename ->
                when (filename) {
                    WebPoTokenProvider.FILENAME_INIT -> {
                        initScripts += script
                        "PAGE_BG_RESPONSE"
                    }
                    WebPoTokenProvider.FILENAME_MINT -> {
                        mintScripts += script
                        "PAGE_TOKEN_1"
                    }
                    else -> error("beklenmeyen dosya: $filename")
                }
            },
            closeJs = { closed += 1 },
            nowMs = { 1_000L },
            browserUserAgent = ua,
        )

        val token = provider.token("EMBED_VISITOR", "VIDEO_123")

        assertEquals("PAGE_TOKEN_1", token)
        assertEquals(1, closed)
        assertEquals(3, calls.size)

        val home = calls[0]
        assertEquals("GET", home.method)
        assertEquals(WebPoTokenProvider.HOME_URL, home.url)
        assertEquals(ua, header(home.headers, "user-agent"))
        assertEquals("en-US", header(home.headers, "accept-language"))
        assertEquals("PREF=hl=en&gl=US&app=desktop", header(home.headers, "cookie"))
        assertNull(home.body)

        val interpreter = calls[1]
        assertEquals("GET", interpreter.method)
        assertEquals(interpreterUrl, interpreter.url)
        assertEquals(ua, header(interpreter.headers, "user-agent"))

        val generate = calls[2]
        assertEquals("POST", generate.method)
        assertEquals(WebPoTokenProvider.GENERATE_IT_URL, generate.url)
        assertEquals(ua, header(generate.headers, "user-agent"))
        assertEquals("application/json+protobuf", header(generate.headers, "content-type"))
        assertEquals("AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw", header(generate.headers, "x-goog-api-key"))
        val genBody = JsonParser.array().from(String(generate.body!!, Charsets.UTF_8))
        assertEquals("O43z0dpjhgX20SCx4KAo", genBody.getString(0))
        assertEquals("PAGE_BG_RESPONSE", genBody.getString(1))

        val init = initScripts.single()
        assertTrue(init.contains("INTERPRETER_BODY"))
        assertTrue(init.contains("PROG"))
        assertTrue(init.contains("trayride"))
        assertTrue(init.contains("window.yt.config_.EVENT_ID = \"evt-page\""))
        val mint = mintScripts.single()
        assertTrue(mint.contains("INTEGRITY_PAGE"))
        assertTrue(mint.contains("VIDEO_123"), "CONTENT bağlaması videoId'yi kullanmalı")
        assertFalse(mint.contains("EMBED_VISITOR"), "gömme visitorData'sı bağlanmamalı")
    }

    @Test
    fun `session bayragi tokeni sayfanin visitorData'sina baglar`() {
        val mintScripts = ArrayList<String>()
        val provider = WebPoTokenProvider(
            fetch = { _, url, _, _ ->
                when (url) {
                    WebPoTokenProvider.HOME_URL -> HttpResult(200, emptyMap(), page(flags = "html5_generate_session_po_token=true").toByteArray(), url)
                    interpreterUrl -> HttpResult(200, emptyMap(), "INTERP".toByteArray(), url)
                    WebPoTokenProvider.GENERATE_IT_URL -> HttpResult(200, emptyMap(), """["IT",43200,null,"x"]""".toByteArray(), url)
                    else -> error(url)
                }
            },
            jsEval = { script, filename ->
                when (filename) {
                    WebPoTokenProvider.FILENAME_INIT -> "BG"
                    WebPoTokenProvider.FILENAME_MINT -> {
                        mintScripts += script
                        "PAGE_SESSION_TOKEN"
                    }
                    else -> error(filename)
                }
            },
        )

        assertEquals("PAGE_SESSION_TOKEN", provider.token("EMBED_VISITOR", "VIDEO_123"))
        assertTrue(mintScripts.single().contains("CgtWaXNpdG9y="))
    }

    @Test
    fun `sayfa tokeni visitorData ve video basina onbelleklenir`() {
        var now = 0L
        var pageGets = 0
        var mints = 0
        val provider = WebPoTokenProvider(
            fetch = { _, url, _, _ ->
                when (url) {
                    WebPoTokenProvider.HOME_URL -> {
                        pageGets += 1
                        HttpResult(200, emptyMap(), page().toByteArray(), url)
                    }
                    interpreterUrl -> HttpResult(200, emptyMap(), "INTERP".toByteArray(), url)
                    WebPoTokenProvider.GENERATE_IT_URL -> HttpResult(200, emptyMap(), """["IT",43200,null,"x"]""".toByteArray(), url)
                    else -> error(url)
                }
            },
            jsEval = { _, filename ->
                if (filename == WebPoTokenProvider.FILENAME_INIT) "BG" else "TOKEN_${++mints}"
            },
            nowMs = { now },
        )

        assertEquals("TOKEN_1", provider.token("V1", "video1"))
        assertEquals("TOKEN_1", provider.token("V1", "video1"))
        assertEquals(1, pageGets, "aynı video TTL içinde tekrar ana sayfaya çıkmaz")
        assertEquals(1, mints)

        // Farklı video: içerik bağlamalı token yeniden üretilmeli.
        assertEquals("TOKEN_2", provider.token("V1", "video2"))
        assertEquals(2, pageGets)
        assertEquals(2, mints)

        // Ömür sunucudan (43200 sn = 12 sa): 30 dk sonrası hâlâ önbellekten.
        now = WebPoTokenProvider.TOKEN_TTL_MS + 1
        assertEquals("TOKEN_1", provider.token("V1", "video1"))
        assertEquals(2, mints, "sunucu ömrü dolmadı: yeniden mint yok")

        now = 1_000L + 43_200L * 1000L + 1
        assertEquals("TOKEN_3", provider.token("V1", "video1"))
        assertEquals(3, mints)
    }

    @Test
    fun `sayfa akisi basarisizsa jnn yedegi kullanilir`() {
        val calls = ArrayList<Call>()
        val challengeArray = """["msg",[null,null,null,null,null,"JNN_INTERP"],null,"hash","JNN_PROG","trayride",null,"blob"]"""
        val provider = WebPoTokenProvider(
            fetch = { _, url, headers, body ->
                calls += Call("", url, headers, body)
                when (url) {
                    WebPoTokenProvider.HOME_URL -> HttpResult(503, emptyMap(), ByteArray(0), url)
                    WebPoTokenProvider.CREATE_URL -> HttpResult(200, emptyMap(), "[$challengeArray]".toByteArray(), url)
                    WebPoTokenProvider.GENERATE_IT_URL -> HttpResult(200, emptyMap(), """["JNN_IT",43200,null,"x"]""".toByteArray(), url)
                    else -> error(url)
                }
            },
            jsEval = { _, filename ->
                if (filename == WebPoTokenProvider.FILENAME_INIT) "BG" else "JNN_TOKEN"
            },
            onDebug = { },
        )

        assertEquals("JNN_TOKEN", provider.token("V1", "video1"))
        assertTrue(calls.any { it.url == WebPoTokenProvider.HOME_URL })
        assertTrue(calls.any { it.url == WebPoTokenProvider.CREATE_URL })
        assertTrue(calls.any { it.url == WebPoTokenProvider.GENERATE_IT_URL })
    }

    @Test
    fun `hicbir akis token uretemezse negatif onbellek ve sizinti yok`() {
        var now = 0L
        var homeGets = 0
        var createGets = 0
        val provider = WebPoTokenProvider(
            fetch = { _, url, _, _ ->
                when (url) {
                    WebPoTokenProvider.HOME_URL -> {
                        homeGets += 1
                        HttpResult(200, emptyMap(), page().toByteArray(), url)
                    }
                    interpreterUrl -> HttpResult(500, emptyMap(), "SECRET_BODY".toByteArray(), url)
                    WebPoTokenProvider.CREATE_URL -> {
                        createGets += 1
                        throw IllegalStateException("SECRET_RESPONSE")
                    }
                    else -> error(url)
                }
            },
            jsEval = { _, _ -> throw RuntimeException("SECRET_JS_TOKEN") },
            nowMs = { now },
            onDebug = { },
        )

        assertNull(provider.token("V_FAIL", "video"))
        assertEquals(1, homeGets)
        assertEquals(1, createGets)
        assertNull(provider.token("V_FAIL", "video"))
        assertEquals(1, homeGets, "negatif TTL içinde ana sayfa tekrar çekilmez")
        assertEquals(1, createGets)
        assertFalse(provider.toString().contains("SECRET"))

        now = WebPoTokenProvider.NEGATIVE_TTL_MS + 1
        assertNull(provider.token("V_FAIL", "video"))
        assertEquals(2, homeGets, "negatif TTL dolunca yeniden denenir")
        assertEquals(2, createGets)
    }
}
