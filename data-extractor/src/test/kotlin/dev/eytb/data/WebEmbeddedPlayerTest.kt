package dev.eytb.data

import com.grack.nanojson.JsonParser
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * `web_embedded` yedeğinin sözleşmesi (ölçülmüş tarif, yt-dlp `_video.py`):
 * embed sayfası `Referer` + `html5=1` ile istenir, `Set-Cookie` çerezleri toplanır,
 * `signatureTimestamp` player JS'inden, `encryptedHostFlags` ytcfg'den gelir, player
 * isteği `thirdParty.embedUrl` + `hl=en` + `timeZone=UTC` ile kurulur ve akış adresindeki
 * `n` (nsig) player JS'iyle çözülür.
 */
class WebEmbeddedPlayerTest {

    private class Call(
        val method: String,
        val url: String,
        val headers: Map<String, List<String>>,
        val body: String,
    )

    private class FakeFetcher(private val respond: (Call) -> HttpResult) : HttpFetcher {
        val calls = mutableListOf<Call>()
        override fun execute(
            method: String,
            url: String,
            headers: Map<String, List<String>>,
            body: ByteArray?,
        ): HttpResult {
            val call = Call(method, url, headers, body?.toString(Charsets.UTF_8).orEmpty())
            calls += call
            return respond(call)
        }
    }

    private class FakeJs(private val output: String?) : JsEvaluator {
        var script: String? = null
        override fun evaluate(script: String, filename: String): String? {
            this.script = script
            return output
        }
    }

    private val embedHtml = """
        <html><script>var ytcfg = {"INNERTUBE_CLIENT_VERSION":"2.20261214.00.00",
        "INNERTUBE_CONTEXT":{"client":{"hl":"tr","gl":"TR","visitorData":"VD123",
        "clientName":"WEB_EMBEDDED_PLAYER","clientVersion":"2.20261214.00.00"},"user":{"x":1}},
        "WEB_PLAYER_CONTEXT_CONFIGS":{"WEB_PLAYER_CONTEXT_CONFIG_ID_EMBEDDED_PLAYER":
        {"encryptedHostFlags":"EHF123","jsUrl":"/s/player/abc/base.js"}},
        "jsUrl":"/s/player/abc/base.js"};</script></html>
    """.trimIndent()

    private val playerJs = """var x = {signatureTimestamp:20796001};"""

    private val playerOk = """
        {"playabilityStatus":{"status":"OK"},
         "streamingData":{"formats":[{"itag":18,
           "url":"https://rr7---sn.googlevideo.com/videoplayback?expire=1\u0026itag=18\u0026n=RAW_N\u0026sig=abc",
           "mimeType":"video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
           "width":640,"height":360,"fps":30,"bitrate":450000}]},
         "videoDetails":{"videoId":"j6F-bXTR2K0","title":"Ornek Video","lengthSeconds":"321",
           "channelId":"UCLVKHszr1tVpK-lZdQrWjEw"}}
    """.trimIndent()

    private val solvedOutput = """{"type":"result","responses":[{"type":"result","data":{"RAW_N":"SOLVED_N"}}]}"""

    private fun responder(call: Call): HttpResult = when {
        call.url.startsWith("https://www.youtube.com/embed/") -> HttpResult(
            code = 200,
            headers = mapOf(
                "Set-Cookie" to listOf(
                    "VISITOR_INFO1_LIVE=abc; Path=/; HttpOnly; Secure",
                    "YSC=xyz; Path=/; Secure",
                ),
            ),
            body = embedHtml.toByteArray(),
            url = call.url,
        )
        call.url.endsWith("/base.js") -> HttpResult(200, emptyMap(), playerJs.toByteArray(), call.url)
        call.url.startsWith("https://www.youtube.com/youtubei/v1/player") ->
            HttpResult(200, emptyMap(), playerOk.toByteArray(), call.url)
        else -> HttpResult(404, emptyMap(), ByteArray(0), call.url)
    }

    @Test
    fun `embed sayfasi Referer ve html5=1 ile istenir, player istegi tarife gore kurulur, n cozulur`() {
        val fetcher = FakeFetcher(::responder)
        val js = FakeJs(solvedOutput)
        val result = WebEmbeddedPlayer(fetcher, YoutubeNsigSolver(js)).fetch(VideoId("j6F-bXTR2K0"))

        assertNotNull(result)
        // n ham değerle kalırsa googlevideo 403 döner; çözülmüş değer adreste olmalı.
        assertFalse(result!!.progressiveUrl.contains("n=RAW_N"))
        assertTrue(result.progressiveUrl.contains("n=SOLVED_N"))
        assertTrue(result.progressiveUrl.contains("sig=abc"))
        assertEquals(18, result.itag)
        assertEquals("video/mp4", result.mimeType)
        assertEquals(640, result.width)
        assertEquals(360, result.height)
        assertEquals(30, result.fps)
        assertEquals(450000, result.bitrate)
        assertEquals("UCLVKHszr1tVpK-lZdQrWjEw", result.channelId)
        assertEquals("Ornek Video", result.title)
        assertEquals(321L, result.durationSeconds)

        // Çözücü scripti: player JS + n değeri + gerçek ejs kütüphaneleri (kaynaklardan).
        val script = js.script
        assertNotNull(script)
        assertTrue(script!!.contains("signatureTimestamp:20796001"))
        assertTrue(script.contains("RAW_N"))
        assertTrue(script.contains("jsc.default("))
        assertTrue(script.contains("deobfuscate_n_param") || script.contains("challenge") || script.length > 100_000)

        // 1) embed sayfasi
        val embed = fetcher.calls[0]
        assertEquals("GET", embed.method)
        assertEquals("https://www.youtube.com/embed/j6F-bXTR2K0?html5=1", embed.url)
        assertEquals(listOf("https://www.reddit.com/"), embed.headers["Referer"])
        assertTrue(embed.headers["User-Agent"]!!.single().contains("Safari"))

        // 2) player JS
        assertEquals("https://www.youtube.com/s/player/abc/base.js", fetcher.calls[1].url)

        // 3) player istegi
        val player = fetcher.calls[2]
        assertEquals("POST", player.method)
        assertEquals("https://www.youtube.com/youtubei/v1/player?prettyPrint=false", player.url)
        assertEquals(listOf("56"), player.headers["X-Youtube-Client-Name"])
        assertEquals(listOf("2.20261214.00.00"), player.headers["X-Youtube-Client-Version"])
        assertEquals(listOf("VD123"), player.headers["X-Goog-Visitor-Id"])
        val cookie = player.headers["Cookie"]!!.single()
        assertTrue(cookie.contains("VISITOR_INFO1_LIVE=abc"))
        assertTrue(cookie.contains("YSC=xyz"))

        val body = JsonParser.`object`().from(player.body)
        val client = body.getObject("context").getObject("client")
        assertEquals("en", client.getString("hl"))
        assertEquals("UTC", client.getString("timeZone"))
        assertEquals(0, client.getInt("utcOffsetMinutes"))
        assertEquals("https://www.reddit.com/", body.getObject("context").getObject("thirdParty").getString("embedUrl"))
        assertEquals("j6F-bXTR2K0", body.getString("videoId"))
        assertTrue(body.getBoolean("contentCheckOk"))
        assertTrue(body.getBoolean("racyCheckOk"))
        val cpc = body.getObject("playbackContext").getObject("contentPlaybackContext")
        assertEquals("HTML5_PREF_WANTS", cpc.getString("html5Preference"))
        assertEquals(20796001, cpc.getInt("signatureTimestamp"))
        assertEquals("EHF123", cpc.getString("encryptedHostFlags"))
    }

    @Test
    fun `JS motoru yoksa n cozulemez ve yedek akis uretilmez`() {
        val fetcher = FakeFetcher(::responder)
        // solver yok: URL'de n var, cozulemez → null (ham adresle 403 alinirdi).
        assertNull(WebEmbeddedPlayer(fetcher).fetch(VideoId("j6F-bXTR2K0")))
    }

    @Test
    fun `status OK degilse ya da format URL yoksa yedek null doner - asil hata cagiranda kalir`() {
        val loginRequired = """
            {"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Oturum acin"},
             "videoDetails":{"videoId":"j6F-bXTR2K0","channelId":"UCx"}}
        """.trimIndent()
        val fetcher = FakeFetcher { call ->
            when {
                call.url.startsWith("https://www.youtube.com/embed/") -> occur(200, embedHtml, call.url)
                call.url.endsWith("base.js") -> occur(200, playerJs, call.url)
                else -> occur(200, loginRequired, call.url)
            }
        }
        assertNull(WebEmbeddedPlayer(fetcher, YoutubeNsigSolver(FakeJs(solvedOutput))).fetch(VideoId("j6F-bXTR2K0")))
    }

    @Test
    fun `ag hatasi yedege sizmaz - fetch null doner`() {
        val fetcher = FakeFetcher { throw java.io.IOException("offline") }
        assertNull(WebEmbeddedPlayer(fetcher).fetch(VideoId("j6F-bXTR2K0")))
    }

    @Test
    fun `jsonObjectAfter dizgi icindeki suslu parantezi ve kacisi dogru gecer`() {
        val html = """xx "INNERTUBE_CONTEXT":{"a":"}\"{x}","b":{"c":1}} yy"""
        val obj = WebEmbeddedPlayer.jsonObjectAfter(html, "\"INNERTUBE_CONTEXT\":")
        assertNotNull(obj)
        assertEquals("}\"{x}", obj!!.getString("a"))
        assertEquals(1, obj.getObject("b").getInt("c"))
    }

    private fun occur(code: Int, body: String, url: String) = HttpResult(code, emptyMap(), body.toByteArray(), url)
}
