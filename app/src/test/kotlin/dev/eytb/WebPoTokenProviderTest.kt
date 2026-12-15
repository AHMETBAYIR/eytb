package dev.eytb

import com.grack.nanojson.JsonParser
import dev.eytb.data.HttpResult
import java.util.Base64
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * `WebPoTokenProvider` akış orkestrasyonu — sahte `fetch` + `jsEval` ile JVM'de:
 * Create → WebView init/snapshot → GenerateIT → WebView mint sırası, istek/başlık/gövde
 * şekli, visitorData önbelleği/TTL, negatif önbellek ve hata sızıntısı yokluğu.
 */
class WebPoTokenProviderTest {

    private data class Call(
        val method: String,
        val url: String,
        val headers: Map<String, List<String>>,
        val body: ByteArray?,
    )

    private val challengeArrayJson =
        """["msg",[null,null,null,null,null,"INTERPRETER_JS_BODY"],null,"hash","PROGRAM_TEXT","trayride",null,"blob"]"""

    /** Sunucunun gerçek biçimi: `[null, "<descramble>"])`. */
    private fun scrambledChallengeResponse(challengeJson: String = challengeArrayJson): String {
        val shifted = ByteArray(challengeJson.toByteArray(Charsets.UTF_8).size) { index ->
            val b = challengeJson.toByteArray(Charsets.UTF_8)[index].toInt() and 0xff
            ((b - 97) and 0xff).toByte()
        }
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(shifted)
        return "[null,\"$encoded\"]"
    }

    private fun header(headers: Map<String, List<String>>, name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()

    @Test
    fun `happy path Create init GenerateIT mint sirasiyla calisir ve token doner`() {
        val calls = ArrayList<Call>()
        val initScripts = ArrayList<String>()
        val mintScripts = ArrayList<String>()
        var closed = 0
        val fetch: (String, String, Map<String, List<String>>, ByteArray?) -> HttpResult = { method, url, headers, body ->
            calls += Call(method, url, headers, body)
            when (url) {
                WebPoTokenProvider.CREATE_URL ->
                    HttpResult(200, emptyMap(), scrambledChallengeResponse().toByteArray(), url)
                WebPoTokenProvider.GENERATE_IT_URL ->
                    HttpResult(200, emptyMap(), """["INTEGRITY_TOKEN_1",43200,null,"fallback"]""".toByteArray(), url)
                else -> error("beklenmeyen URL: $url")
            }
        }
        val provider = WebPoTokenProvider(
            fetch = fetch,
            jsEval = { script, filename ->
                when (filename) {
                    WebPoTokenProvider.FILENAME_INIT -> {
                        initScripts += script
                        "BOTGUARD_RESPONSE"
                    }
                    WebPoTokenProvider.FILENAME_MINT -> {
                        mintScripts += script
                        "WEBPO_TOKEN_1"
                    }
                    else -> error("beklenmeyen dosya: $filename")
                }
            },
            closeJs = { closed += 1 },
            nowMs = { 1_000L },
            pageAttestationEnabled = false,
        )

        val token = provider.token("VISITOR_1", "VIDEO_1")

        assertEquals("WEBPO_TOKEN_1", token)
        assertEquals(2, calls.size)
        assertEquals(1, closed)

        val create = calls[0]
        assertEquals("POST", create.method)
        assertEquals(
            "https://jnn-pa.googleapis.com/\$rpc/google.internal.waa.v1.Waa/Create",
            create.url,
        )
        assertEquals("application/json+protobuf", header(create.headers, "content-type"))
        assertEquals("AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw", header(create.headers, "x-goog-api-key"))
        assertEquals("grpc-web-javascript/0.1", header(create.headers, "x-user-agent"))
        assertTrue(header(create.headers, "user-agent")!!.contains("Mozilla/5.0"))
        val createBody = JsonParser.array().from(String(create.body!!, Charsets.UTF_8))
        assertEquals(1, createBody.size)
        assertEquals("O43z0dpjhgX20SCx4KAo", createBody.getString(0))

        val generate = calls[1]
        assertEquals("POST", generate.method)
        assertEquals(
            "https://jnn-pa.googleapis.com/\$rpc/google.internal.waa.v1.Waa/GenerateIT",
            generate.url,
        )
        assertEquals("application/json+protobuf", header(generate.headers, "content-type"))
        assertEquals("AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw", header(generate.headers, "x-goog-api-key"))
        assertEquals("grpc-web-javascript/0.1", header(generate.headers, "x-user-agent"))
        val generateBody = JsonParser.array().from(String(generate.body!!, Charsets.UTF_8))
        assertEquals(2, generateBody.size)
        assertEquals("O43z0dpjhgX20SCx4KAo", generateBody.getString(0))
        assertEquals("BOTGUARD_RESPONSE", generateBody.getString(1))

        assertEquals(1, initScripts.size)
        assertTrue(initScripts.single().contains("INTERPRETER_JS_BODY"))
        assertTrue(initScripts.single().contains("PROGRAM_TEXT"))
        assertTrue(initScripts.single().contains("trayride"))
        // BotGuard yanıtı / token loglanmaz; script'te yalnız integrity token ve binding olur.
        assertEquals(1, mintScripts.size)
        assertTrue(mintScripts.single().contains("INTEGRITY_TOKEN_1"))
        assertTrue(mintScripts.single().contains("VISITOR_1"))
    }

    @Test
    fun `plain challenge dizisi de ayristirilir`() {
        var generateCalls = 0
        val provider = WebPoTokenProvider(
            fetch = { _, url, _, _ ->
                if (url == WebPoTokenProvider.CREATE_URL) {
                    HttpResult(200, emptyMap(), "[$challengeArrayJson]".toByteArray(), url)
                } else {
                    generateCalls += 1
                    HttpResult(200, emptyMap(), """["IT",43200,null,"x"]""".toByteArray(), url)
                }
            },
            jsEval = { _, filename ->
                if (filename == WebPoTokenProvider.FILENAME_INIT) "BG" else "TOK"
            },
            pageAttestationEnabled = false,
        )
        assertEquals("TOK", provider.token("V", "video"))
        assertEquals(1, generateCalls)
    }

    @Test
    fun `token visitorData basina onbelleklenir ve TTL sonrasi yeniden uretilir`() {
        var now = 0L
        var fetchCount = 0
        var mintCount = 0
        val provider = WebPoTokenProvider(
            fetch = { _, url, _, _ ->
                fetchCount += 1
                if (url == WebPoTokenProvider.CREATE_URL) {
                    HttpResult(200, emptyMap(), scrambledChallengeResponse().toByteArray(), url)
                } else {
                    HttpResult(200, emptyMap(), """["IT",43200,null,"x"]""".toByteArray(), url)
                }
            },
            jsEval = { _, filename ->
                if (filename == WebPoTokenProvider.FILENAME_INIT) {
                    "BG"
                } else {
                    mintCount += 1
                    "TOKEN_$mintCount"
                }
            },
            nowMs = { now },
            pageAttestationEnabled = false,
        )

        assertEquals("TOKEN_1", provider.token("VISITOR_A", "video1"))
        assertEquals("TOKEN_1", provider.token("VISITOR_A", "video2"))
        assertEquals(2, fetchCount, "aynı visitorData TTL içinde ağa tekrar çıkmaz")
        assertEquals(1, mintCount)

        assertEquals("TOKEN_2", provider.token("VISITOR_B", "video1"))
        assertEquals(4, fetchCount)
        assertEquals(2, mintCount)

        // Ömür artık sunucudan: 43200 sn = 12 sa. 30 dk sonrası hâlâ önbellekten gelir.
        now = WebPoTokenProvider.TOKEN_TTL_MS + 1
        assertEquals("TOKEN_1", provider.token("VISITOR_A", "video1"))
        assertEquals(4, fetchCount, "sunucu ömrü dolmadı: ağa çıkılmaz")

        now = 43_200L * 1000L + 1
        assertEquals("TOKEN_3", provider.token("VISITOR_A", "video1"))
        assertEquals(6, fetchCount)
        assertEquals(3, mintCount)
    }

    @Test
    fun `GenerateIT omur alani yoksa ya da anlamsizsa ontanimli 30 dk kullanilir`() {
        var now = 0L
        var ttlJson = """["IT"]"""
        var mintCount = 0
        val provider = WebPoTokenProvider(
            fetch = { _, url, _, _ ->
                if (url == WebPoTokenProvider.CREATE_URL) {
                    HttpResult(200, emptyMap(), scrambledChallengeResponse().toByteArray(), url)
                } else {
                    HttpResult(200, emptyMap(), ttlJson.toByteArray(), url)
                }
            },
            jsEval = { _, filename ->
                if (filename == WebPoTokenProvider.FILENAME_INIT) "BG" else { mintCount += 1; "TOKEN_$mintCount" }
            },
            nowMs = { now },
            pageAttestationEnabled = false,
        )
        // Alan yok → 30 dk.
        assertEquals("TOKEN_1", provider.token("V", "vid"))
        now = WebPoTokenProvider.TOKEN_TTL_MS + 1
        assertEquals("TOKEN_2", provider.token("V", "vid"))

        // Aşırı değer (24 sa üstü) → öntanımlı; 0 → öntanımlı.
        now = 0L
        ttlJson = """["IT", 99999999]"""
        assertEquals("TOKEN_3", provider.token("V2", "vid"))
        now = WebPoTokenProvider.TOKEN_TTL_MS + 1
        assertEquals("TOKEN_4", provider.token("V2", "vid"))
        ttlJson = """["IT", 0]"""
        assertEquals("TOKEN_5", provider.token("V3", "vid"))
        now = WebPoTokenProvider.TOKEN_TTL_MS * 2 + 1
        assertEquals("TOKEN_6", provider.token("V3", "vid"))
    }

    @Test
    fun `hata negatif onbelleklenir ve kisa sure sonra yeniden denenir`() {
        var now = 0L
        var fail = true
        var fetchCount = 0
        val provider = WebPoTokenProvider(
            fetch = { _, url, _, _ ->
                fetchCount += 1
                if (fail) throw IllegalStateException("SECRET_RESPONSE_BODY")
                if (url == WebPoTokenProvider.CREATE_URL) {
                    HttpResult(200, emptyMap(), scrambledChallengeResponse().toByteArray(), url)
                } else {
                    HttpResult(200, emptyMap(), """["IT",43200,null,"x"]""".toByteArray(), url)
                }
            },
            jsEval = { _, filename ->
                if (filename == WebPoTokenProvider.FILENAME_INIT) "BG" else "TOK_AFTER_RETRY"
            },
            nowMs = { now },
            pageAttestationEnabled = false,
        )

        assertNull(provider.token("VISITOR_FAIL", "video"))
        assertEquals(1, fetchCount)
        assertNull(provider.token("VISITOR_FAIL", "video"))
        assertEquals(1, fetchCount, "negatif TTL içinde tekrar denenmez")

        now = WebPoTokenProvider.NEGATIVE_TTL_MS + 1
        fail = false
        assertEquals("TOK_AFTER_RETRY", provider.token("VISITOR_FAIL", "video"))
        assertEquals(3, fetchCount, "negatif TTL dolunca yeniden denenir (Create + GenerateIT)")
    }

    @Test
    fun `js hatasi veya bos girdi token uretmez ve istisna sizdirmaz`() {
        val provider = WebPoTokenProvider(
            fetch = { _, url, _, _ ->
                if (url == WebPoTokenProvider.CREATE_URL) {
                    HttpResult(200, emptyMap(), scrambledChallengeResponse().toByteArray(), url)
                } else {
                    HttpResult(200, emptyMap(), """["IT",43200,null,"x"]""".toByteArray(), url)
                }
            },
            jsEval = { _, _ -> throw RuntimeException("SECRET_JS_TOKEN") },
            pageAttestationEnabled = false,
        )
        assertNull(provider.token("VISITOR_X", "video"))
        assertNull(provider.token("", "video"))
        assertFalse(provider.toString().contains("SECRET_JS_TOKEN"))
    }
}
