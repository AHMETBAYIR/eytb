package dev.eytb.data

import com.grack.nanojson.JsonParser
import dev.eytb.gate.AudioKind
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
 * isteği `thirdParty.embedUrl` + `hl=en` + `timeZone=UTC` ile kurulur, akış adreslerindeki
 * `n` (nsig) player JS'iyle çözülür ve HLS master manifestinden varyantlar ayrıştırılır.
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
        var calls = 0
        override fun evaluate(script: String, filename: String): String? {
            this.script = script
            calls += 1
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
        {"playabilityStatus":{"status":"OK",
           "liveStreamability":{"liveStreamabilityRenderer":{"videoId":"j6F-bXTR2K0","pollDelayMs":"15000"}}},
         "streamingData":{"formats":[{"itag":18,
           "url":"https://rr7---sn.googlevideo.com/videoplayback?expire=1\u0026itag=18\u0026n=RAW_P\u0026sig=abc",
           "mimeType":"video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
           "width":640,"height":360,"fps":30,"bitrate":450000}]},
         "captions":{"playerCaptionsTracklistRenderer":{"captionTracks":[
           {"baseUrl":"https://www.youtube.com/api/timedtext?v=j6F\u0026lang=tr",
            "name":{"runs":[{"text":"Turkish (auto-generated)"}]},
            "languageCode":"tr","kind":"asr","vssId":"a.tr"}]}},
         "videoDetails":{"videoId":"j6F-bXTR2K0","title":"Ornek Video","lengthSeconds":"321",
           "channelId":"UCLVKHszr1tVpK-lZdQrWjEw"}}
    """.trimIndent()

    private val masterPlaylist = """
        #EXTM3U
        #EXT-X-INDEPENDENT-SEGMENTS
        #EXT-X-STREAM-INF:BANDWIDTH=729005,CODECS="mp4a.40.2,avc1.4D401E",RESOLUTION=640x360,FRAME-RATE=30
        https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/93/source/youtube/n/RAW_N/x.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=2781517,CODECS="mp4a.40.2,avc1.640020",RESOLUTION=1280x720,FRAME-RATE=60
        https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/300/source/youtube/n/RAW_N/x.m3u8
    """.trimIndent()

    private val playerWithHls = """
        {"playabilityStatus":{"status":"OK"},
         "streamingData":{"hlsManifestUrl":"https://manifest.googlevideo.com/api/manifest/hls_variant/expire/1/n/RAW_N/itag/0/playlist_type/DVR",
           "formats":[{"itag":18,
           "url":"https://rr7---sn.googlevideo.com/videoplayback?expire=1\u0026itag=18\u0026n=RAW_P\u0026sig=abc",
           "mimeType":"video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
           "width":640,"height":360,"fps":30,"bitrate":450000}]},
         "videoDetails":{"videoId":"j6F-bXTR2K0","title":"Ornek Video","lengthSeconds":"321",
           "channelId":"UCLVKHszr1tVpK-lZdQrWjEw"}}
    """.trimIndent()

    private val solvedOutput =
        """{"type":"result","responses":[{"type":"result","data":{"RAW_N":"SOLVED_N","RAW_P":"SOLVED_P","RAW_SEG":"SOLVED_SEG"}}]}"""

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
        val progressive = result!!.progressiveUrl!!
        assertFalse(progressive.contains("n=RAW_P"))
        assertTrue(progressive.contains("n=SOLVED_P"))
        assertTrue(progressive.contains("sig=abc"))
        assertEquals(18, result.itag)
        assertEquals("video/mp4", result.mimeType)
        assertEquals(640, result.width)
        assertEquals(360, result.height)
        assertEquals(30, result.fps)
        assertEquals(450000, result.bitrate)
        assertEquals("UCLVKHszr1tVpK-lZdQrWjEw", result.channelId)
        assertEquals("VD123", result.visitorData)
        assertEquals("Ornek Video", result.title)
        assertEquals(321L, result.durationSeconds)
        // HLS manifesti yok → varyant yok.
        assertTrue(result.hlsVariants.isEmpty())
        // Gerçek VOD yanıtında `liveStreamability` dolu gelir — canlı sayılmamalı (canary bulgusu).
        assertFalse(result.isLive)
        // Altyazı: captions.captionTracks → TTML adresi (&fmt=ttml eklenmiş), auto etiketi korunur.
        val sub = result.subtitles.single()
        assertTrue(sub.url.endsWith("&fmt=ttml"))
        assertEquals("tr", sub.languageTag)
        assertEquals("Turkish (auto-generated)", sub.label)
        assertTrue(sub.isAutoGenerated)
        assertEquals(dev.eytb.gate.SubtitleTrack.MIME_TTML, sub.mimeType)

        // Çözücü scripti: player JS + n değeri + gerçek ejs kütüphaneleri (kaynaklardan).
        val script = js.script
        assertNotNull(script)
        assertTrue(script!!.contains("signatureTimestamp:20796001"))
        assertTrue(script.contains("RAW_P"))
        assertTrue(script.contains("jsc.default("))
        assertTrue(script.length > 100_000)

        // 1) embed sayfasi
        val embed = fetcher.calls[0]
        assertEquals("GET", embed.method)
        assertEquals("https://www.youtube.com/embed/j6F-bXTR2K0?html5=1", embed.url)
        assertEquals(listOf("https://www.reddit.com/"), embed.headers["Referer"])
        assertTrue(embed.headers["User-Agent"]!!.single().contains("Safari"))
        assertEquals("SOCS=CAI", embed.headers["Cookie"]?.single())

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
        assertTrue(cookie.contains("SOCS=CAI"))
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
    fun `HLS master manifesti cekilir, varyantlar n cozulmus adreslerle ayrıştırılır`() {
        val fetcher = FakeFetcher { call ->
            when {
                call.url.startsWith("https://www.youtube.com/embed/") ->
                    HttpResult(200, emptyMap(), embedHtml.toByteArray(), call.url)
                call.url.endsWith("/base.js") -> HttpResult(200, emptyMap(), playerJs.toByteArray(), call.url)
                call.url.startsWith("https://www.youtube.com/youtubei/v1/player") ->
                    HttpResult(200, emptyMap(), playerWithHls.toByteArray(), call.url)
                call.url.startsWith("https://manifest.googlevideo.com/api/manifest/hls_variant/") ->
                    HttpResult(200, emptyMap(), masterPlaylist.toByteArray(), call.url)
                else -> HttpResult(404, emptyMap(), ByteArray(0), call.url)
            }
        }
        val result = WebEmbeddedPlayer(fetcher, YoutubeNsigSolver(FakeJs(solvedOutput))).fetch(VideoId("j6F-bXTR2K0"))
        assertNotNull(result)
        val variants = result!!.hlsVariants
        assertEquals(2, variants.size)
        assertEquals(listOf(93, 300), variants.map { it.itag })
        assertEquals(listOf(360, 720), variants.map { it.height })
        assertEquals(listOf(640, 1280), variants.map { it.width })
        assertEquals(listOf(30, 60), variants.map { it.fps })
        assertEquals(listOf(729005, 2781517), variants.map { it.bitrate })
        assertTrue(variants.all { it.codec.startsWith("avc1") })
        // Varyant adreslerindeki n çözülmüş olmalı.
        assertTrue(variants.all { it.url.contains("/n/SOLVED_N/") })
        assertFalse(variants.any { it.url.contains("RAW_N") })
        // Eşleme hem master/varyant n'sini hem progresif n'sini taşır.
        assertEquals("SOLVED_N", result.nsig["RAW_N"])
        assertEquals("SOLVED_P", result.nsig["RAW_P"])
        // Master isteği n çözülmüş adrese gitmeli.
        val masterCall = fetcher.calls.first { it.url.contains("hls_variant") }
        assertTrue(masterCall.url.contains("/n/SOLVED_N/"))
        assertFalse(masterCall.url.contains("RAW_N"))
    }

    @Test
    fun `completeNsigAndGetText varyant playlist metnindeki yeni segment n degerini cozer`() {
        val variantPlaylist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXTINF:5.0,
            https://rr7---sn.googlevideo.com/videoplayback/id/x/n/RAW_SEG/itag/300/a
        """.trimIndent()
        val fetcher = FakeFetcher { call ->
            when {
                call.url.contains("hls_playlist") -> HttpResult(200, emptyMap(), variantPlaylist.toByteArray(), call.url)
                else -> HttpResult(404, emptyMap(), ByteArray(0), call.url)
            }
        }
        val nsig = mutableMapOf("RAW_N" to "SOLVED_N")
        val text = WebEmbeddedPlayer(fetcher, YoutubeNsigSolver(FakeJs(solvedOutput)))
            .completeNsigAndGetText("player-js", "https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/300/n/RAW_N/x", nsig)
        assertNotNull(text)
        assertEquals("SOLVED_SEG", nsig["RAW_SEG"])
        assertEquals("SOLVED_N", nsig["RAW_N"])
    }

    @Test
    fun `completeNsigAndGetText cozulmus n ile gunceller ve indirilen playlist metnini doner`() {
        val variantPlaylist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXTINF:5.0,
            https://rr7---sn.googlevideo.com/videoplayback/id/x/n/RAW_SEG/itag/300/a
        """.trimIndent()
        val fetcher = FakeFetcher { call ->
            if (call.url.contains("hls_playlist")) {
                HttpResult(200, emptyMap(), variantPlaylist.toByteArray(), call.url)
            } else {
                HttpResult(404, emptyMap(), ByteArray(0), call.url)
            }
        }
        val nsig = mutableMapOf("RAW_N" to "SOLVED_N")
        val text = WebEmbeddedPlayer(fetcher, YoutubeNsigSolver(FakeJs(solvedOutput)))
            .completeNsigAndGetText("player-js", "https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/300/n/RAW_N/x", nsig)
        assertEquals(variantPlaylist, text)
        assertEquals("SOLVED_SEG", nsig["RAW_SEG"])
        // İndirilemezse null.
        val failing = FakeFetcher { HttpResult(404, emptyMap(), ByteArray(0), it.url) }
        assertNull(
            WebEmbeddedPlayer(failing, YoutubeNsigSolver(FakeJs(solvedOutput)))
                .completeNsigAndGetText("player-js", "https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/300/n/RAW_N/x", mutableMapOf()),
        )
    }

    @Test
    fun `sunucunun dondugu cozulmus n tekrar cozulmez - ikinci cozum cagrisi olmaz`() {
        // Olculdu: cozulmus n ile istenen playlist metni varyant adreslerini de cozulmus n ile tasir.
        val masterSolved = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=729005,CODECS="mp4a.40.2,avc1.4D401E",RESOLUTION=640x360,FRAME-RATE=30
            https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/93/source/youtube/n/SOLVED_N/x.m3u8
        """.trimIndent()
        val fetcher = FakeFetcher { call ->
            when {
                call.url.startsWith("https://www.youtube.com/embed/") ->
                    HttpResult(200, emptyMap(), embedHtml.toByteArray(), call.url)
                call.url.endsWith("/base.js") -> HttpResult(200, emptyMap(), playerJs.toByteArray(), call.url)
                call.url.startsWith("https://www.youtube.com/youtubei/v1/player") ->
                    HttpResult(200, emptyMap(), playerWithHls.toByteArray(), call.url)
                call.url.startsWith("https://manifest.googlevideo.com/api/manifest/hls_variant/") ->
                    HttpResult(200, emptyMap(), masterSolved.toByteArray(), call.url)
                else -> HttpResult(404, emptyMap(), ByteArray(0), call.url)
            }
        }
        val js = FakeJs(solvedOutput)
        val result = WebEmbeddedPlayer(fetcher, YoutubeNsigSolver(js)).fetch(VideoId("j6F-bXTR2K0"))
        assertNotNull(result)
        assertEquals(1, js.calls, "yalnız ilk ham n değerleri çözülmeli; çözülmüş değer tekrar çözülmemeli")
        assertEquals(1, result!!.hlsVariants.size)
        assertTrue(result.hlsVariants.single().url.contains("/n/SOLVED_N/"))
        assertNull(result.nsig["SOLVED_N"], "çözülmüş değer eşlemede ham anahtar olarak yer almamalı")
        assertEquals("SOLVED_N", result.nsig["RAW_N"])
    }

    @Test
    fun `completeNsigAndGetText playlist zaten cozulmus n tasiyorsa ek cozum cagirmaz`() {
        val variantPlaylist = """
            #EXTM3U
            #EXTINF:5.0,
            https://rr7---sn.googlevideo.com/videoplayback/id/x/n/SOLVED_N/itag/300/a
        """.trimIndent()
        val fetcher = FakeFetcher { call ->
            if (call.url.contains("hls_playlist")) {
                HttpResult(200, emptyMap(), variantPlaylist.toByteArray(), call.url)
            } else {
                HttpResult(404, emptyMap(), ByteArray(0), call.url)
            }
        }
        val nsig = mutableMapOf("RAW_N" to "SOLVED_N")
        // Motor sonucu null (çözüm yapılamaz) olsa bile: bilinmeyen n yok → metin dolu, eşleme değişmez.
        val text = WebEmbeddedPlayer(fetcher, YoutubeNsigSolver(FakeJs(null)))
            .completeNsigAndGetText("player-js", "https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/300/n/SOLVED_N/x", nsig)
        assertNotNull(text)
        assertEquals(mapOf("RAW_N" to "SOLVED_N"), nsig)
    }

    @Test
    fun `web_embedded akis vermezse tv_samsung sonra visionos denenir - eski olu istemciler yok`() {
        val loginRequired = """{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Please sign in"}}"""
        val fetched = mutableListOf<String>()
        val names = mutableListOf<String>()
        val fetcher = FakeFetcher { call ->
            when {
                call.url.startsWith("https://www.youtube.com/embed/") ->
                    HttpResult(200, emptyMap(), embedHtml.toByteArray(), call.url)
                call.url.endsWith("/base.js") -> HttpResult(200, emptyMap(), playerJs.toByteArray(), call.url)
                call.url.startsWith("https://www.youtube.com/youtubei/v1/player") -> {
                    val who = call.headers["X-Youtube-Client-Name"]?.single() ?: "?"
                    fetched += who
                    val body = JsonParser.`object`().from(call.body)
                    names += body.getObject("context").getObject("client").getString("clientName").orEmpty()
                    // tv_samsung (7) akış verir; web_embedded (56) ve sonrakiler reddeder.
                    if (who == "7") {
                        HttpResult(200, emptyMap(), playerOk.toByteArray(), call.url)
                    } else {
                        HttpResult(200, emptyMap(), loginRequired.toByteArray(), call.url)
                    }
                }
                else -> HttpResult(404, emptyMap(), ByteArray(0), call.url)
            }
        }
        val result = WebEmbeddedPlayer(fetcher, YoutubeNsigSolver(FakeJs(solvedOutput))).fetch(VideoId("j6F-bXTR2K0"))
        assertNotNull(result)
        assertEquals("tv_samsung", result!!.client)
        assertEquals("UCLVKHszr1tVpK-lZdQrWjEw", result.channelId)
        assertNotNull(result.progressiveUrl)
        // Sıra: web_embedded (56) → tv_samsung (7); sonrakiler denenmedi.
        assertEquals(listOf("56", "7"), fetched)
        assertEquals(listOf("WEB_EMBEDDED_PLAYER", "TVHTML5"), names)
        val tvCall = fetcher.calls.last { it.url.startsWith("https://www.youtube.com/youtubei/v1/player") }
        assertEquals(listOf("5.20260707"), tvCall.headers["X-Youtube-Client-Version"])
        assertTrue(tvCall.headers["User-Agent"]!!.single().contains("Tizen 2.4.0"))
        val client = JsonParser.`object`().from(tvCall.body)
            .getObject("context").getObject("client")
        assertEquals("Samsung", client.getString("deviceMake"))
        assertEquals("UKS9800", client.getString("deviceModel"))
        assertEquals("Tizen", client.getString("osName"))
        assertEquals("2.4.0", client.getString("osVersion"))
    }

    @Test
    fun `butun istemciler ret verirse yedek null doner - eski android_vr ios tv denenmez`() {
        val loginRequired = """{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Please sign in"}}"""
        val fetched = mutableListOf<String>()
        val fetcher = FakeFetcher { call ->
            when {
                call.url.startsWith("https://www.youtube.com/embed/") ->
                    HttpResult(200, emptyMap(), embedHtml.toByteArray(), call.url)
                call.url.endsWith("/base.js") -> HttpResult(200, emptyMap(), playerJs.toByteArray(), call.url)
                call.url.startsWith("https://www.youtube.com/youtubei/v1/player") -> {
                    fetched += call.headers["X-Youtube-Client-Name"]?.single() ?: "?"
                    HttpResult(200, emptyMap(), loginRequired.toByteArray(), call.url)
                }
                else -> HttpResult(404, emptyMap(), ByteArray(0), call.url)
            }
        }
        assertNull(WebEmbeddedPlayer(fetcher, YoutubeNsigSolver(FakeJs(solvedOutput))).fetch(VideoId("j6F-bXTR2K0")))
        // web_embedded → tv_samsung → visionos → mweb; android_vr (28), ios (5), tv (7, eski)
        // zincirde yok: tv_samsung da 7 numarasını kullanır ama sürüm 5.20260707'dir.
        assertEquals(listOf("56", "7", "101", "2"), fetched)
        val versions = fetcher.calls
            .filter { it.url.startsWith("https://www.youtube.com/youtubei/v1/player") }
            .map { it.headers["X-Youtube-Client-Version"]?.single() }
        assertEquals(listOf("2.20261214.00.00", "5.20260707", "1.02", "2.20260708.05.00"), versions)
        val bodies = fetcher.calls
            .filter { it.url.startsWith("https://www.youtube.com/youtubei/v1/player") }
            .map { JsonParser.`object`().from(it.body).getObject("context").getObject("client") }
        assertFalse(bodies.any { it.getString("clientName") == "IOS" })
        assertFalse(bodies.any { it.getString("clientName") == "ANDROID_VR" })
        assertFalse(bodies.any { it.getString("clientName") == "TVHTML5" && it.getString("clientVersion") != "5.20260707" })
    }

    private val tvSamsungDirect = """
        {"playabilityStatus":{"status":"OK"},
         "streamingData":{
           "formats":[{"itag":18,
             "url":"https://rr7---sn.googlevideo.com/videoplayback?expire=1&itag=18&n=RAW_P&sig=abc",
             "mimeType":"video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
             "width":640,"height":360,"fps":30,"bitrate":450000}],
           "adaptiveFormats":[
             {"itag":247,"url":"https://rr1---sn.googlevideo.com/videoplayback?itag=247&n=RAW_V247&sig=v1",
              "mimeType":"video/webm; codecs=\"vp09.00.40.08\"","width":1280,"height":720,"fps":60,
              "bitrate":1500000,"lastModified":"1700000000000000","xtags":"",
              "initRange":{"start":"0","end":"218"},"indexRange":{"start":"219","end":"900"}},
             {"itag":140,"url":"https://rr1---sn.googlevideo.com/videoplayback?itag=140&n=RAW_A140&sig=a1",
              "mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":128000,
              "audioChannels":2,"audioSampleRate":"44100","isDrc":false,
              "initRange":{"start":"0","end":"600"},"indexRange":{"start":"601","end":"1000"}}
           ]},
         "captions":{"playerCaptionsTracklistRenderer":{"captionTracks":[
           {"baseUrl":"https://www.youtube.com/api/timedtext?v=j6F&lang=tr",
            "name":{"simpleText":"Turkish"},"languageCode":"tr","vssId":".tr"}]}},
         "videoDetails":{"videoId":"j6F-bXTR2K0","title":"Ornek Video","lengthSeconds":"321",
           "channelId":"UCLVKHszr1tVpK-lZdQrWjEw"}}
    """.trimIndent()

    private val solvedDirect =
        """{"type":"result","responses":[{"type":"result","data":{"RAW_P":"SOLVED_P","RAW_V247":"SOLVED_V247","RAW_A140":"SOLVED_A140"}}]}"""

    @Test
    fun `tv_samsung dogrudan adaptif formatlari n cozulmus adreslerle Embedded alanlarina doldurur`() {
        val loginRequired = """{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Please sign in"}}"""
        val fetcher = FakeFetcher { call ->
            when {
                call.url.startsWith("https://www.youtube.com/embed/") ->
                    HttpResult(200, emptyMap(), embedHtml.toByteArray(), call.url)
                call.url.endsWith("/base.js") -> HttpResult(200, emptyMap(), playerJs.toByteArray(), call.url)
                call.url.startsWith("https://www.youtube.com/youtubei/v1/player") -> {
                    val who = call.headers["X-Youtube-Client-Name"]?.single()
                    HttpResult(
                        200,
                        emptyMap(),
                        (if (who == "7") tvSamsungDirect else loginRequired).toByteArray(),
                        call.url,
                    )
                }
                else -> HttpResult(404, emptyMap(), ByteArray(0), call.url)
            }
        }
        val js = FakeJs(solvedDirect)
        val result = WebEmbeddedPlayer(fetcher, YoutubeNsigSolver(js)).fetch(VideoId("j6F-bXTR2K0"))
        assertNotNull(result)
        result!!
        assertEquals("tv_samsung", result.client)
        assertTrue(result.hlsVariants.isEmpty(), "tv_samsung HLS dondurmez")
        // Progresif itag 18 yanıtta var ama doğrudan adaptif çift de dolu.
        assertNotNull(result.progressiveUrl)
        assertEquals(listOf(247), result.directVideoFormats.map { it.itag })
        assertEquals(listOf(140), result.directAudioFormats.map { it.itag })
        val video = result.directVideoFormats.single()
        assertTrue(video.url.contains("n=SOLVED_V247"))
        assertFalse(video.url.contains("RAW_V247"))
        assertEquals(1280, video.width)
        assertEquals(720, video.height)
        assertEquals(60, video.fps)
        assertEquals("vp09.00.40.08", video.codecs)
        assertEquals(1_500_000, video.bitrate)
        assertEquals(SabrByteRange(0, 218), video.initRange)
        assertEquals(SabrByteRange(219, 900), video.indexRange)
        assertEquals(1_700_000_000_000_000L, video.lastModified)
        val audio = result.directAudioFormats.single()
        assertTrue(audio.url.contains("n=SOLVED_A140"))
        assertFalse(audio.url.contains("RAW_A140"))
        assertEquals("mp4a.40.2", audio.codecs)
        assertEquals(2, audio.audioChannels)
        assertEquals(44_100, audio.audioSampleRate)
        assertEquals(false, audio.isDrc)
        assertEquals(1, result.subtitles.size)
        // Çözücüye doğrudan adaptif adreslerin n değerleri de girmiş olmalı.
        assertTrue(js.script!!.contains("RAW_V247"))
        assertTrue(js.script!!.contains("RAW_A140"))
        // tv_samsung isteği kendi başlık ve bağlamıyla gitmiş olmalı.
        val tvCall = fetcher.calls.last { it.url.startsWith("https://www.youtube.com/youtubei/v1/player") }
        assertEquals(listOf("7"), tvCall.headers["X-Youtube-Client-Name"])
        assertEquals(listOf("5.20260707"), tvCall.headers["X-Youtube-Client-Version"])
        assertTrue(tvCall.headers["User-Agent"]!!.single().contains("SMART-TV"))
        assertEquals("SOCS=CAI", tvCall.headers["Cookie"]?.single())
        val client = JsonParser.`object`().from(tvCall.body).getObject("context").getObject("client")
        assertEquals("TVHTML5", client.getString("clientName"))
        assertEquals("5.20260707", client.getString("clientVersion"))
        assertEquals("Samsung", client.getString("deviceMake"))
        assertEquals("UKS9800", client.getString("deviceModel"))
        assertEquals("Tizen", client.getString("osName"))
        assertEquals("2.4.0", client.getString("osVersion"))
        assertFalse(client.getString("userAgent")!!.contains("Safari/605"))
    }

    @Test
    fun `web_embedded coklu ses izi verirse tv_samsung tercih edilir - dublaj icin`() {
        // web_embedded yanıtı OK ve oynatılabilir (progressive itag 18) ama ses izleri
        // URL'siz/SABR formatlarda: iki ayrı ses izi (tr özgün + en-US dublaj) taşır.
        val webMultiAudio = """
            {"playabilityStatus":{"status":"OK"},
             "streamingData":{
               "formats":[{"itag":18,
                 "url":"https://rr7---sn.googlevideo.com/videoplayback?expire=1&itag=18&n=RAW_P&sig=abc",
                 "mimeType":"video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
                 "width":640,"height":360,"fps":30,"bitrate":450000}],
               "adaptiveFormats":[
                 {"itag":140,"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":128000,
                  "audioTrack":{"id":"tr.4","displayName":"Turkish original","isAutoDubbed":false},
                  "xtags":"ChEKBWFjb250EghvcmlnaW5hbA"},
                 {"itag":140,"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":128000,
                  "audioTrack":{"id":"en-US.10","displayName":"English (US)","isAutoDubbed":true},
                  "xtags":"Cg8KBWFjb250EgZkdWJiZWQ"}
               ]},
             "videoDetails":{"videoId":"K-AO_1Z-pPI","title":"Kesirler","lengthSeconds":"1331",
               "channelId":"UCLVKHszr1tVpK-lZdQrWjEw"}}
        """.trimIndent()
        val tvMultiAudio = """
            {"playabilityStatus":{"status":"OK"},
             "streamingData":{
               "adaptiveFormats":[
                 {"itag":398,"url":"https://rr1---sn.googlevideo.com/videoplayback?itag=398&n=RAW_V247&sig=v",
                  "mimeType":"video/mp4; codecs=\"av01.0.05M.08\"","width":1280,"height":720,"fps":30,
                  "bitrate":900000,"initRange":{"start":"0","end":"100"},"indexRange":{"start":"101","end":"500"}},
                 {"itag":140,"url":"https://rr1---sn.googlevideo.com/videoplayback?itag=140&n=RAW_A140&sig=a",
                  "mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":128000,
                  "audioChannels":2,"audioSampleRate":"48000",
                  "audioTrack":{"id":"tr.4","displayName":"Turkish original","isAutoDubbed":false},
                  "xtags":"ChEKBWFjb250EghvcmlnaW5hbA",
                  "initRange":{"start":"0","end":"600"},"indexRange":{"start":"601","end":"1000"}},
                 {"itag":140,"url":"https://rr1---sn.googlevideo.com/videoplayback?itag=140&n=RAW_A140&sig=b",
                  "mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":128000,
                  "audioChannels":2,"audioSampleRate":"48000",
                  "audioTrack":{"id":"en-US.10","displayName":"English (US)","isAutoDubbed":true},
                  "xtags":"Cg8KBWFjb250EgZkdWJiZWQ",
                  "initRange":{"start":"0","end":"600"},"indexRange":{"start":"601","end":"1000"}}
               ]},
             "videoDetails":{"videoId":"K-AO_1Z-pPI","title":"Kesirler","lengthSeconds":"1331",
               "channelId":"UCLVKHszr1tVpK-lZdQrWjEw"}}
        """.trimIndent()
        val fetcher = FakeFetcher { call ->
            when {
                call.url.startsWith("https://www.youtube.com/embed/") ->
                    HttpResult(200, emptyMap(), embedHtml.toByteArray(), call.url)
                call.url.endsWith("/base.js") -> HttpResult(200, emptyMap(), playerJs.toByteArray(), call.url)
                call.url.startsWith("https://www.youtube.com/youtubei/v1/player") -> {
                    val who = call.headers["X-Youtube-Client-Name"]?.single()
                    val body = if (who == "7") tvMultiAudio else webMultiAudio
                    HttpResult(200, emptyMap(), body.toByteArray(), call.url)
                }
                else -> HttpResult(404, emptyMap(), ByteArray(0), call.url)
            }
        }
        val result = WebEmbeddedPlayer(fetcher, YoutubeNsigSolver(FakeJs(solvedDirect))).fetch(VideoId("K-AO_1Z-pPI"))

        assertNotNull(result)
        result!!
        assertEquals("tv_samsung", result.client, "çoklu ses izi varken tv_samsung sonucu seçilmeli")
        assertEquals(2, result.directAudioFormats.map { it.audioTrackId }.distinct().size)
        val tr = result.directAudioFormats.first { it.audioTrackId == "tr.4" }
        assertEquals("tr", tr.language)
        assertEquals(AudioKind.ORIGINAL, tr.audioKind)
        assertEquals("Turkish original", tr.audioTrackName)
        val en = result.directAudioFormats.first { it.audioTrackId == "en-US.10" }
        assertEquals("en-US", en.language)
        assertEquals(AudioKind.DUBBED, en.audioKind)
        assertTrue(en.isAutoDubbed)
        // tv_samsung ikinci kez (dublaj için) istendi: web_embedded + tv_samsung iki player çağrısı.
        val players = fetcher.calls.filter { it.url.startsWith("https://www.youtube.com/youtubei/v1/player") }
        assertEquals(listOf("56", "7"), players.map { it.headers["X-Youtube-Client-Name"]?.single() })
    }

    @Test
    fun `visionos HLS yaniti dondurur - basliklar ve baglam alanlari dogru`() {
        val loginRequired = """{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Please sign in"}}"""
        val fetcher = FakeFetcher { call ->
            when {
                call.url.startsWith("https://www.youtube.com/embed/") ->
                    HttpResult(200, emptyMap(), embedHtml.toByteArray(), call.url)
                call.url.endsWith("/base.js") -> HttpResult(200, emptyMap(), playerJs.toByteArray(), call.url)
                call.url.startsWith("https://www.youtube.com/youtubei/v1/player") -> {
                    val who = call.headers["X-Youtube-Client-Name"]?.single()
                    val body = when (who) {
                        "101" -> playerWithHls
                        else -> loginRequired
                    }
                    HttpResult(200, emptyMap(), body.toByteArray(), call.url)
                }
                call.url.startsWith("https://manifest.googlevideo.com/api/manifest/hls_variant/") ->
                    HttpResult(200, emptyMap(), masterPlaylist.toByteArray(), call.url)
                else -> HttpResult(404, emptyMap(), ByteArray(0), call.url)
            }
        }
        val result = WebEmbeddedPlayer(fetcher, YoutubeNsigSolver(FakeJs(solvedOutput))).fetch(VideoId("j6F-bXTR2K0"))
        assertNotNull(result)
        result!!
        assertEquals("visionos", result.client)
        assertEquals(2, result.hlsVariants.size)
        assertTrue(result.hlsVariants.all { it.url.contains("/n/SOLVED_N/") })
        assertFalse(result.hlsVariants.any { it.url.contains("RAW_N") })
        val visionCall = fetcher.calls.last { it.url.startsWith("https://www.youtube.com/youtubei/v1/player") }
        assertEquals(listOf("101"), visionCall.headers["X-Youtube-Client-Name"])
        assertEquals(listOf("1.02"), visionCall.headers["X-Youtube-Client-Version"])
        assertTrue(visionCall.headers["User-Agent"]!!.single().contains("Version/26.0 Safari"))
        val client = JsonParser.`object`().from(visionCall.body)
            .getObject("context").getObject("client")
        assertEquals("VISIONOS", client.getString("clientName"))
        assertEquals("1.02", client.getString("clientVersion"))
        assertEquals("Apple", client.getString("deviceMake"))
        assertEquals("RealityDevice17,1", client.getString("deviceModel"))
        assertEquals("visionOS", client.getString("osName"))
        assertEquals("26.5.23O471", client.getString("osVersion"))
    }

    @Test
    fun `player JS onbellek anahtari id-varyanttir - ayni id+varyant farkli dil yolunda tek indirme`() {
        assertEquals(
            "abc-player_ias",
            WebEmbeddedPlayer.playerJsCacheKey("https://www.youtube.com/s/player/abc/player_ias.vflset/en_US/base.js"),
        )
        assertEquals(
            "abc-player_es6",
            WebEmbeddedPlayer.playerJsCacheKey("/s/player/abc/player_es6.vflset/tr_TR/base.js"),
        )
        assertEquals(
            "https://www.youtube.com/s/player/abc/base.js",
            WebEmbeddedPlayer.playerJsCacheKey("https://www.youtube.com/s/player/abc/base.js"),
        )

        val jsFetches = mutableListOf<String>()
        val fetcher = FakeFetcher { call ->
            when {
                call.url.startsWith("https://www.youtube.com/embed/") -> {
                    val vid = call.url.substringAfter("/embed/").substringBefore('?')
                    val path = when (vid) {
                        "v1" -> "/s/player/abc/player_ias.vflset/en_US/base.js"
                        "v2" -> "/s/player/abc/player_ias.vflset/tr_TR/base.js"
                        else -> "/s/player/abc/player_es6.vflset/en_US/base.js"
                    }
                    HttpResult(200, emptyMap(), embedHtml.replace("/s/player/abc/base.js", path).toByteArray(), call.url)
                }
                call.url.contains("/s/player/") -> {
                    jsFetches += call.url
                    HttpResult(200, emptyMap(), playerJs.toByteArray(), call.url)
                }
                call.url.startsWith("https://www.youtube.com/youtubei/v1/player") ->
                    HttpResult(200, emptyMap(), playerOk.toByteArray(), call.url)
                else -> HttpResult(404, emptyMap(), ByteArray(0), call.url)
            }
        }
        val player = WebEmbeddedPlayer(fetcher, YoutubeNsigSolver(FakeJs(solvedOutput)))
        assertNotNull(player.fetch(VideoId("v1")))
        assertNotNull(player.fetch(VideoId("v2")))
        assertEquals(1, jsFetches.size, "aynı id+varyant farklı yerel ayar yolunda önbellekten gelir")
        assertNotNull(player.fetch(VideoId("v3")))
        assertEquals(2, jsFetches.size, "farklı varyant ayrı anahtar üretir")
    }

    @Test
    fun `diskteki player JS HTTP istegi olmadan kullanilir`() {
        val stored = mapOf("abc-player_ias" to """var x = {signatureTimestamp:20796001}; // DISK""")
        val store = object : PlayerJsStore {
            override fun load(key: String): String? = stored[key]
            override fun save(key: String, js: String) = Unit
        }
        val jsFetches = mutableListOf<String>()
        val fetcher = FakeFetcher { call ->
            when {
                call.url.startsWith("https://www.youtube.com/embed/") -> {
                    val html = embedHtml.replace(
                        "/s/player/abc/base.js",
                        "/s/player/abc/player_ias.vflset/en_US/base.js",
                    )
                    HttpResult(200, emptyMap(), html.toByteArray(), call.url)
                }
                call.url.contains("/s/player/") -> {
                    jsFetches += call.url
                    HttpResult(200, emptyMap(), playerJs.toByteArray(), call.url)
                }
                call.url.startsWith("https://www.youtube.com/youtubei/v1/player") ->
                    HttpResult(200, emptyMap(), playerOk.toByteArray(), call.url)
                else -> HttpResult(404, emptyMap(), ByteArray(0), call.url)
            }
        }
        val result = WebEmbeddedPlayer(fetcher, YoutubeNsigSolver(FakeJs(solvedOutput)), store)
            .fetch(VideoId("j6F-bXTR2K0"))
        assertNotNull(result)
        assertEquals("var x = {signatureTimestamp:20796001}; // DISK", result!!.playerJs)
        assertTrue(jsFetches.isEmpty(), "diskteki JS için HTTP isteği yapılmamalı")
        assertTrue(fetcher.calls.none { it.url.contains("/s/player/") })
    }

    @Test
    fun `indirilen player JS turetilen anahtarla diske kaydedilir`() {
        val saved = linkedMapOf<String, String>()
        val store = object : PlayerJsStore {
            override fun load(key: String): String? = saved[key]
            override fun save(key: String, js: String) {
                saved[key] = js
            }
        }
        val jsFetches = mutableListOf<String>()
        val fetcher = FakeFetcher { call ->
            when {
                call.url.startsWith("https://www.youtube.com/embed/") -> {
                    val html = embedHtml.replace(
                        "/s/player/abc/base.js",
                        "/s/player/abc/player_ias.vflset/en_US/base.js",
                    )
                    HttpResult(200, emptyMap(), html.toByteArray(), call.url)
                }
                call.url.contains("/s/player/") -> {
                    jsFetches += call.url
                    HttpResult(200, emptyMap(), playerJs.toByteArray(), call.url)
                }
                call.url.startsWith("https://www.youtube.com/youtubei/v1/player") ->
                    HttpResult(200, emptyMap(), playerOk.toByteArray(), call.url)
                else -> HttpResult(404, emptyMap(), ByteArray(0), call.url)
            }
        }
        val result = WebEmbeddedPlayer(fetcher, YoutubeNsigSolver(FakeJs(solvedOutput)), store)
            .fetch(VideoId("j6F-bXTR2K0"))
        assertNotNull(result)
        assertEquals(1, jsFetches.size)
        assertEquals("abc-player_ias", saved.keys.single())
        assertEquals(playerJs, saved["abc-player_ias"])
    }

    @Test
    fun `canli yayin yaniti isLive ve hlsMasterUrl tasir`() {
        val live = """
            {"playabilityStatus":{"status":"OK",
               "liveStreamability":{"liveStreamabilityRenderer":{"videoId":"j6F-bXTR2K0"}}},
             "streamingData":{"hlsManifestUrl":"https://manifest.googlevideo.com/api/manifest/hls_variant/expire/1/n/RAW_N/itag/0/x"},
             "videoDetails":{"videoId":"j6F-bXTR2K0","title":"Canli Yayin","lengthSeconds":"0",
               "channelId":"UCLVKHszr1tVpK-lZdQrWjEw","isLive":true}}
        """.trimIndent()
        val fetcher = FakeFetcher { call ->
            when {
                call.url.startsWith("https://www.youtube.com/embed/") ->
                    HttpResult(200, emptyMap(), embedHtml.toByteArray(), call.url)
                call.url.endsWith("/base.js") -> HttpResult(200, emptyMap(), playerJs.toByteArray(), call.url)
                call.url.startsWith("https://www.youtube.com/youtubei/v1/player") ->
                    HttpResult(200, emptyMap(), live.toByteArray(), call.url)
                call.url.startsWith("https://manifest.googlevideo.com/api/manifest/hls_variant/") ->
                    HttpResult(200, emptyMap(), masterPlaylist.toByteArray(), call.url)
                else -> HttpResult(404, emptyMap(), ByteArray(0), call.url)
            }
        }
        val result = WebEmbeddedPlayer(fetcher, YoutubeNsigSolver(FakeJs(solvedOutput))).fetch(VideoId("j6F-bXTR2K0"))
        assertNotNull(result)
        assertTrue(result!!.isLive)
        assertNotNull(result.hlsMasterUrl)
        assertTrue(result.hlsMasterUrl!!.contains("/n/SOLVED_N/"))
        assertFalse(result.hlsMasterUrl!!.contains("RAW_N"))
        assertEquals(2, result.hlsVariants.size)
        // Canlı yanıtta progresif format yok → progressiveUrl null.
        assertNull(result.progressiveUrl)
    }

    @Test
    fun `parseMasterPlaylist yorum satirlarini ve ses kodekini dogru ayiklar`() {
        val player = WebEmbeddedPlayer(FakeFetcher { HttpResult(404, emptyMap(), ByteArray(0), it.url) })
        val variants = player.parseMasterPlaylist(
            """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=5391548,CODECS="mp4a.40.2,avc1.64002A",RESOLUTION=1920x1080,FRAME-RATE=60,VIDEO-RANGE=SDR
            https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/301/source/youtube/n/X/x.m3u8
            #EXTINF:5.0,
            #EXT-X-ENDLIST
            """.trimIndent(),
        )
        assertEquals(1, variants.size)
        val v = variants.single()
        assertEquals(301, v.itag)
        assertEquals(1080, v.height)
        assertEquals(1920, v.width)
        assertEquals(60, v.fps)
        assertEquals("avc1.64002A", v.codec)
        assertEquals(5391548, v.bitrate)
    }

    @Test
    fun `status OK degilse yedek null doner - asil hata cagiranda kalir`() {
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

    @Test
    fun `SABR bilgisi player yanitindan cikarilir, n cozulur, adaptive formatlar ayrilir`() {
        val sabrConfigBytes = byteArrayOf(0x0a, 0x0b, 0x0c, 0x0d)
        val sabrConfigB64 = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(sabrConfigBytes)
        val playerWithSabr = """
            {"playabilityStatus":{"status":"OK"},
             "streamingData":{
               "serverAbrStreamingUrl":"https://rr7---sn.googlevideo.com/videoplayback?sabr=1\u0026rqh=1\u0026n=RAW_SABR",
               "formats":[{"itag":18,
                 "url":"https://rr7---sn.googlevideo.com/videoplayback?expire=1\u0026itag=18\u0026n=RAW_P\u0026sig=abc",
                 "mimeType":"video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
                 "width":640,"height":360,"fps":30,"bitrate":450000}],
               "adaptiveFormats":[
                 {"itag":243,"mimeType":"video/webm; codecs=\"vp09.00.21.08.01.05.01.06.00\"",
                  "width":640,"height":360,"bitrate":459986},
                 {"itag":251,"mimeType":"audio/webm; codecs=\"opus\"",
                  "bitrate":130000,"audioChannels":2,"audioSampleRate":48000},
                 {"itag":140,"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"",
                  "bitrate":128000,"audioChannels":2,"audioSampleRate":44100}
               ]},
             "playerConfig":{"mediaCommonConfig":{"mediaUstreamerRequestConfig":
               {"videoPlaybackUstreamerConfig":"$sabrConfigB64"}}},
             "videoDetails":{"videoId":"j6F-bXTR2K0","title":"Ornek Video","lengthSeconds":"321",
               "channelId":"UCLVKHszr1tVpK-lZdQrWjEw"}}
        """.trimIndent()
        val solvedWithSabr =
            """{"type":"result","responses":[{"type":"result","data":{"RAW_N":"SOLVED_N","RAW_P":"SOLVED_P","RAW_SABR":"SOLVED_SABR"}}]}"""
        val fetcher = FakeFetcher { call ->
            when {
                call.url.startsWith("https://www.youtube.com/embed/") ->
                    HttpResult(200, emptyMap(), embedHtml.toByteArray(), call.url)
                call.url.endsWith("/base.js") -> HttpResult(200, emptyMap(), playerJs.toByteArray(), call.url)
                call.url.startsWith("https://www.youtube.com/youtubei/v1/player") ->
                    HttpResult(200, emptyMap(), playerWithSabr.toByteArray(), call.url)
                else -> HttpResult(404, emptyMap(), ByteArray(0), call.url)
            }
        }
        val js = FakeJs(solvedWithSabr)
        val result = WebEmbeddedPlayer(fetcher, YoutubeNsigSolver(js)).fetch(VideoId("j6F-bXTR2K0"))
        assertNotNull(result)
        result!!
        assertTrue(result.sabrUrl!!.contains("n=SOLVED_SABR"))
        assertFalse(result.sabrUrl!!.contains("RAW_SABR"))
        assertEquals("SOLVED_SABR", result.nsig["RAW_SABR"])
        assertEquals(sabrConfigB64, result.sabrConfigB64)
        assertTrue(java.util.Base64.getUrlDecoder().decode(result.sabrConfigB64).contentEquals(sabrConfigBytes))
        assertEquals("2.20261214.00.00", result.sabrClientVersion)
        assertEquals(listOf(243), result.sabrVideoFormats.map { it.itag })
        assertEquals(listOf(251, 140), result.sabrAudioFormats.map { it.itag })
        assertTrue(js.script!!.contains("RAW_SABR"), "SABR URL'sinin n degeri de cozucuye girmeli")
    }

    private fun occur(code: Int, body: String, url: String) = HttpResult(code, emptyMap(), body.toByteArray(), url)
}
