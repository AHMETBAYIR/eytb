package dev.eytb.data

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SabrClientTest {

    private data class Captured(
        val method: String,
        val url: String,
        val headers: Map<String, List<String>>,
        val body: ByteArray?,
    )

    private class FakeFetcher(
        private val responder: (Captured) -> HttpResult,
    ) : HttpFetcher {
        val calls = ArrayList<Captured>()

        override fun execute(
            method: String,
            url: String,
            headers: Map<String, List<String>>,
            body: ByteArray?,
        ): HttpResult {
            val captured = Captured(method, url, headers, body)
            calls += captured
            return responder(captured)
        }
    }

    private val ustreamer = byteArrayOf(0x0a, 0x0b, 0x0c, 0x0d)
    private val cookie = byteArrayOf(0xaa.toByte(), 0xbb.toByte(), 0xcc.toByte())
    private val videoInit = byteArrayOf(0x1a, 0x45, 0xdf.toByte(), 0xa3.toByte())
    private val videoSeg = byteArrayOf(0x1f, 0x43, 0xb6.toByte(), 0x75)
    private val audioInit = byteArrayOf(0x1a, 0x45, 0xdf.toByte(), 0xa3.toByte(), 0x01)

    private fun request(
        playerTimeMs: Long = 0L,
        poToken: ByteArray? = null,
        playbackCookie: ByteArray? = null,
        selectedItags: List<Int> = emptyList(),
        bandwidthEstimate: Int? = null,
    ) = SabrAbrRequest(
        ustreamerConfig = ustreamer,
        clientVersion = "2.20261215.00.00",
        playerTimeMs = playerTimeMs,
        videoItags = listOf(243),
        audioItags = listOf(251),
        poToken = poToken,
        playbackCookie = playbackCookie,
        selectedFormatItags = selectedItags,
        bandwidthEstimate = bandwidthEstimate,
        stickyResolution = 360,
    )

    private fun mediaHeaderPayload(
        headerId: Int,
        itag: Int,
        init: Boolean,
        segmentNum: Int = 0,
    ): ByteArray = SabrProto.encode {
        writeInt32(1, headerId)
        writeString(2, "j6F-bXTR2K0")
        writeInt32(3, itag)
        writeBool(8, init)
        if (!init) writeInt32(9, segmentNum)
        writeBytes(13, SabrProto.encodeFormatId(FormatId(itag)))
    }

    private fun syntheticResponseParts(): List<UmpPart> = listOf(
        UmpPart(SabrUmp.MEDIA_HEADER, mediaHeaderPayload(1, 243, init = true)),
        // Aynı headerId'ye iki MEDIA parçası: sırayla birleştirilmeli.
        UmpPart(SabrUmp.MEDIA, byteArrayOf(1) + videoInit.copyOfRange(0, 2)),
        UmpPart(SabrUmp.MEDIA, byteArrayOf(1) + videoInit.copyOfRange(2, videoInit.size)),
        UmpPart(SabrUmp.MEDIA_HEADER, mediaHeaderPayload(2, 243, init = false, segmentNum = 1)),
        UmpPart(SabrUmp.MEDIA, byteArrayOf(2) + videoSeg),
        UmpPart(SabrUmp.MEDIA_HEADER, mediaHeaderPayload(3, 251, init = true)),
        UmpPart(SabrUmp.MEDIA, byteArrayOf(3) + audioInit),
        UmpPart(
            SabrUmp.NEXT_REQUEST_POLICY,
            SabrProto.encode {
                writeBytes(7, cookie)
                writeString(8, "j6F-bXTR2K0")
            },
        ),
        UmpPart(
            SabrUmp.FORMAT_INITIALIZATION_METADATA,
            SabrProto.encode {
                writeString(1, "j6F-bXTR2K0")
                writeBytes(2, SabrProto.encodeFormatId(FormatId(243)))
                writeString(5, "video/webm; codecs=\"vp9\"")
            },
        ),
        UmpPart(
            SabrUmp.STREAM_PROTECTION_STATUS,
            SabrProto.encode {
                writeInt32(1, 2)
                writeInt32(2, 10)
            },
        ),
    )

    @Test
    fun `send posts protobuf and parses synthetic UMP response`() {
        val parts = syntheticResponseParts()
        val fetcher = FakeFetcher {
            HttpResult(
                code = 200,
                headers = mapOf("Content-Type" to listOf("application/vnd.yt-ump")),
                body = SabrUmp.encode(parts),
                url = it.url,
            )
        }
        val client = SabrClient(fetcher, "TestAgent/1.0")
        val url = "https://rr7---sn-test.googlevideo.com/videoplayback?sabr=1&n=solved"
        val response = client.send(url, request())

        // İstek: yalnız User-Agent + Content-Type, gövde protobuf.
        val captured = fetcher.calls.single()
        assertEquals("POST", captured.method)
        assertEquals(url, captured.url)
        assertEquals(setOf("User-Agent", "Content-Type"), captured.headers.keys)
        assertEquals(listOf("TestAgent/1.0"), captured.headers["User-Agent"])
        assertEquals(listOf("application/octet-stream"), captured.headers["Content-Type"])

        val body = captured.body
        assertNotNull(body)
        val fields = SabrProto.fields(body!!)
        assertArrayEquals(ustreamer, fields.single { it.number == 5 }.asBytes())
        assertEquals(listOf(251), fields.filter { it.number == 16 }.map { FormatId.decode(it.asBytes()).itag })
        assertEquals(listOf(243), fields.filter { it.number == 17 }.map { FormatId.decode(it.asBytes()).itag })
        val context = SabrProto.fields(fields.single { it.number == 19 }.asBytes())
        val clientInfo = SabrProto.fields(context.single { it.number == 1 }.asBytes())
        assertEquals(56, clientInfo.single { it.number == 16 }.asInt())

        // Yanıt: medya başlıkları, birleştirilmiş medya, çerez, koruma durumu, format.
        assertEquals(200, response.httpCode)
        assertTrue(response.ok)
        assertNull(response.error)
        assertNull(response.redirectUrl)
        assertFalse(response.reloadPlayerResponse)
        assertEquals(parts.size, response.partCount)

        assertEquals(listOf(1, 2, 3), response.mediaHeaders.map { it.headerId })
        assertEquals(listOf(243, 243, 251), response.mediaHeaders.map { it.itag })
        assertEquals(listOf(true, false, true), response.mediaHeaders.map { it.isInitializationSegment })
        assertEquals(1, response.mediaHeaders[1].segmentNum)
        assertEquals(setOf(1, 2, 3), response.mediaBytes.keys)
        assertArrayEquals(videoInit, response.mediaBytes[1])
        assertArrayEquals(videoSeg, response.mediaBytes[2])
        assertArrayEquals(audioInit, response.mediaBytes[3])

        assertArrayEquals(cookie, response.nextCookie)
        assertEquals(StreamProtectionStatus(2, 10), response.streamProtectionStatus)
        assertEquals("video/webm; codecs=\"vp9\"", response.formats.single().mimeType)
        assertEquals(243, response.formats.single().formatId?.itag)
    }

    @Test
    fun `second request carries po token playback cookie and follow up state`() {
        val pot = byteArrayOf(0x10, 0x20, 0x30)
        val fetcher = FakeFetcher { captured ->
            HttpResult(
                code = 200,
                headers = mapOf("Content-Type" to listOf("application/vnd.yt-ump")),
                body = SabrUmp.encode(syntheticResponseParts()),
                url = captured.url,
            )
        }
        val client = SabrClient(fetcher, "TestAgent/1.0")
        val url = "https://rr7---sn-test.googlevideo.com/videoplayback?sabr=1&n=solved"
        val first = client.send(url, request())
        val secondRequest = request(
            playerTimeMs = 15_000L,
            poToken = pot,
            playbackCookie = first.nextCookie,
            selectedItags = listOf(243, 251),
            bandwidthEstimate = 1_500_000,
        )
        val second = client.send(url, secondRequest)
        assertEquals(200, second.httpCode)
        assertEquals(2, fetcher.calls.size)

        val fields = SabrProto.fields(fetcher.calls[1].body!!)
        val context = SabrProto.fields(fields.single { it.number == 19 }.asBytes())
        assertArrayEquals(pot, context.single { it.number == 2 }.asBytes())
        assertArrayEquals(cookie, context.single { it.number == 3 }.asBytes())

        val state = SabrProto.fields(fields.single { it.number == 1 }.asBytes())
        assertEquals(15_000L, state.single { it.number == 28 }.asLong())
        assertEquals(1_500_000L, state.single { it.number == 23 }.asLong())
        assertEquals(360, state.single { it.number == 21 }.asInt())

        val selected = fields.filter { it.number == 2 }.map { FormatId.decode(it.asBytes()).itag }
        assertEquals(listOf(243, 251), selected)
        assertEquals(15_000L, fields.single { it.number == 4 }.asLong())
    }

    @Test
    fun `redirect error and reload parts are parsed`() {
        val target = "https://rr2---sn-test.googlevideo.com/videoplayback?sabr=1"
        val body = SabrUmp.encode(
            listOf(
                UmpPart(SabrUmp.SABR_REDIRECT, SabrProto.encode { writeString(1, target) }),
                UmpPart(
                    SabrUmp.SABR_ERROR,
                    SabrProto.encode {
                        writeString(1, "sabr.attestation_required")
                        writeInt32(2, 3)
                    },
                ),
                UmpPart(SabrUmp.RELOAD_PLAYER_RESPONSE, byteArrayOf(0x0a, 0x00)),
            ),
        )
        val fetcher = FakeFetcher {
            HttpResult(200, mapOf("Content-Type" to listOf("application/vnd.yt-ump")), body, it.url)
        }
        val response = SabrClient(fetcher, "TestAgent/1.0").send("https://x.invalid/vp?sig=x", request())
        assertEquals(target, response.redirectUrl)
        assertEquals("sabr.attestation_required", response.error?.type)
        assertEquals(3, response.error?.code)
        assertTrue(response.reloadPlayerResponse)
        assertEquals(3, response.partCount)
        assertFalse(response.ok)
    }

    @Test
    fun `non 200 non ump and transport failures are graceful and leak no url`() {
        val secretUrl = "https://rr7---sn-test.googlevideo.com/videoplayback?sig=SECRET_SIGNATURE&expire=99"
        val forbidden = FakeFetcher { HttpResult(403, emptyMap(), ByteArray(0), it.url) }
        val forbiddenResponse = SabrClient(forbidden, "TestAgent/1.0").send(secretUrl, request())
        assertEquals(403, forbiddenResponse.httpCode)
        assertEquals("sabr.http_error", forbiddenResponse.error?.type)
        assertEquals(403, forbiddenResponse.error?.code)
        assertEquals(0, forbiddenResponse.partCount)
        assertTrue(forbiddenResponse.mediaBytes.isEmpty())
        assertTrue(forbiddenResponse.mediaHeaders.isEmpty())
        assertFalse(forbiddenResponse.ok)
        assertFalse(forbiddenResponse.toString().contains("SECRET_SIGNATURE"))
        assertFalse(forbiddenResponse.error.toString().contains("SECRET_SIGNATURE"))

        val nonUmp = FakeFetcher {
            HttpResult(
                200,
                mapOf("Content-Type" to listOf("text/html")),
                "<html>$secretUrl</html>".toByteArray(),
                it.url,
            )
        }
        val nonUmpResponse = SabrClient(nonUmp, "TestAgent/1.0").send(secretUrl, request())
        assertEquals(200, nonUmpResponse.httpCode)
        assertEquals("sabr.unexpected_content_type", nonUmpResponse.error?.type)
        assertEquals(200, nonUmpResponse.error?.code)
        assertTrue(nonUmpResponse.mediaBytes.isEmpty())
        assertFalse(nonUmpResponse.toString().contains("SECRET_SIGNATURE"))
        assertFalse(nonUmpResponse.ok)

        val throwing = FakeFetcher { throw RuntimeException("boom $secretUrl") }
        val transport = SabrClient(throwing, "TestAgent/1.0").send(secretUrl, request())
        assertEquals(0, transport.httpCode)
        assertEquals("sabr.transport_error", transport.error?.type)
        assertEquals(-1, transport.error?.code)
        assertFalse(transport.toString().contains("SECRET_SIGNATURE"))
        assertFalse(transport.toString().contains("boom"))
    }

    @Test
    fun `truncated ump response is flagged without processing partial media`() {
        val truncated = SabrUmp.encode(syntheticResponseParts()) +
            byteArrayOf(SabrUmp.MEDIA.toByte(), 50) +
            byteArrayOf(1, 2)
        val fetcher = FakeFetcher {
            HttpResult(200, mapOf("Content-Type" to listOf("application/vnd.yt-ump")), truncated, it.url)
        }
        val response = SabrClient(fetcher, "TestAgent/1.0").send("https://x.invalid/vp", request())
        assertEquals(200, response.httpCode)
        assertEquals("sabr.truncated_response", response.error?.type)
        assertFalse(response.ok)
    }
}
