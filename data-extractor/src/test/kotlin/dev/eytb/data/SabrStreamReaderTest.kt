package dev.eytb.data

import dev.eytb.gate.SabrStreams
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64

/**
 * Saf SABR okuyucusu: sentetik UMP yanıtlarıyla init + kümelerin iki çağrıda birleşmesi,
 * çerez yankısı, `selectedFormatIds`, headerId→itag süzgeci, yönlendirme ve `status=3`.
 */
class SabrStreamReaderTest {

    private data class Captured(
        val method: String,
        val url: String,
        val headers: Map<String, List<String>>,
        val body: ByteArray?,
    )

    private class FakeFetcher(
        private val responder: (Captured, Int) -> HttpResult,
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
            return responder(captured, calls.size)
        }
    }

    private val configBytes = byteArrayOf(0x0a, 0x0b, 0x0c, 0x0d)
    private val configB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(configBytes)
    private val url = "https://rr7---sn-test.googlevideo.com/videoplayback?sabr=1&n=SOLVED_SABR"
    private val cookie1 = byteArrayOf(0x11, 0x22)
    private val cookie2 = byteArrayOf(0x33, 0x44)

    private fun streams() = SabrStreams(
        url = url,
        ustreamerConfigB64 = configB64,
        clientVersion = "2.20261215.00.00",
        videoItag = 243,
        audioItag = 251,
        videoMime = "video/webm",
        audioMime = "audio/webm",
        videoHeight = 360,
        videoCodec = "vp09.00.21.08.01.05.01.06.00",
        videoWidth = 640,
        videoBitrate = 400_000,
        audioCodec = "opus",
        audioBitrate = 130_000,
        audioSampleRate = 48_000,
        audioChannels = 2,
    )

    private fun headerPayload(
        headerId: Int,
        itag: Int,
        init: Boolean,
        startMs: Long = 0L,
        durationMs: Long = 0L,
        segmentNum: Int = 0,
    ): ByteArray = SabrProto.encode {
        writeInt32(1, headerId)
        writeString(2, "j6F-bXTR2K0")
        writeInt32(3, itag)
        writeBool(8, init)
        if (!init) {
            writeInt32(9, segmentNum)
            writeInt64(11, startMs)
            writeInt64(12, durationMs)
        }
        writeBytes(13, SabrProto.encodeFormatId(FormatId(itag)))
    }

    private fun media(headerId: Int, vararg bytes: Int): ByteArray =
        byteArrayOf(headerId.toByte()) + ByteArray(bytes.size) { bytes[it].toByte() }

    private fun response(
        url: String,
        parts: List<UmpPart>,
    ): HttpResult = HttpResult(
        code = 200,
        headers = mapOf("Content-Type" to listOf("application/vnd.yt-ump")),
        body = SabrUmp.encode(parts),
        url = url,
    )

    private fun cookiePolicy(cookie: ByteArray): UmpPart = UmpPart(
        SabrUmp.NEXT_REQUEST_POLICY,
        SabrProto.encode {
            writeBytes(7, cookie)
            writeString(8, "j6F-bXTR2K0")
        },
    )

    private fun protection(status: Int): UmpPart = UmpPart(
        SabrUmp.STREAM_PROTECTION_STATUS,
        SabrProto.encode {
            writeInt32(1, status)
            writeInt32(2, 10)
        },
    )

    @Test
    fun `init and clusters across two calls are assembled per itag with cookie and selected formats`() {
        val fetcher = FakeFetcher { captured, call ->
            when (call) {
                1 -> response(
                    captured.url,
                    listOf(
                        UmpPart(SabrUmp.MEDIA_HEADER, headerPayload(1, 243, init = true)),
                        UmpPart(SabrUmp.MEDIA_HEADER, headerPayload(2, 251, init = true)),
                        UmpPart(SabrUmp.MEDIA_HEADER, headerPayload(3, 243, init = false, 0, 4000, 1)),
                        UmpPart(SabrUmp.MEDIA_HEADER, headerPayload(4, 251, init = false, 0, 4000, 1)),
                        UmpPart(SabrUmp.MEDIA, media(1, 1, 2)),
                        UmpPart(SabrUmp.MEDIA, media(2, 9, 9)),
                        UmpPart(SabrUmp.MEDIA, media(3, 3, 4)),
                        UmpPart(SabrUmp.MEDIA, media(4, 8, 8)),
                        cookiePolicy(cookie1),
                        protection(2),
                    ),
                )
                2 -> response(
                    captured.url,
                    listOf(
                        UmpPart(SabrUmp.MEDIA_HEADER, headerPayload(5, 243, init = false, 4000, 4000, 2)),
                        UmpPart(SabrUmp.MEDIA_HEADER, headerPayload(6, 251, init = false, 4000, 4000, 2)),
                        UmpPart(SabrUmp.MEDIA, media(5, 5, 6)),
                        UmpPart(SabrUmp.MEDIA, media(6, 7, 7)),
                        cookiePolicy(cookie2),
                        protection(2),
                    ),
                )
                else -> response(
                    captured.url,
                    listOf(cookiePolicy(cookie2), protection(2)),
                )
            }
        }
        val reader = SabrStreamReader(SabrClient(fetcher, "TestAgent/1.0"), streams(), itag = 243)
        reader.open(0)

        val out = ByteArrayOutputStream()
        val buffer = ByteArray(2)
        while (true) {
            val n = reader.read(buffer, 0, buffer.size)
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6), out.toByteArray())
        assertEquals(3, fetcher.calls.size)

        // İlk istek: selectedFormatIds boş, çerez yok, playerTimeMs=0.
        val firstBody = SabrProto.fields(fetcher.calls[0].body!!)
        assertTrue(firstBody.filter { it.number == 2 }.isEmpty())
        assertEquals(0L, SabrProto.fields(firstBody.single { it.number == 1 }.asBytes())
            .single { it.number == 28 }.asLong())
        assertArrayEquals(configBytes, firstBody.single { it.number == 5 }.asBytes())
        assertEquals(listOf(251), firstBody.filter { it.number == 16 }.map { FormatId.decode(it.asBytes()).itag })
        assertEquals(listOf(243), firstBody.filter { it.number == 17 }.map { FormatId.decode(it.asBytes()).itag })
        val firstContext = SabrProto.fields(firstBody.single { it.number == 19 }.asBytes())
        assertTrue(firstContext.none { it.number == 3 })

        // İkinci istek: init görülmüş iki format selectedFormatIds'te, çerez cookie1,
        // playerTimeMs ilk medya başlığından (0+4000).
        val secondBody = SabrProto.fields(fetcher.calls[1].body!!)
        assertEquals(
            setOf(243, 251),
            secondBody.filter { it.number == 2 }.map { FormatId.decode(it.asBytes()).itag }.toSet(),
        )
        assertEquals(4000L, secondBody.single { it.number == 4 }.asLong())
        val secondState = SabrProto.fields(secondBody.single { it.number == 1 }.asBytes())
        assertEquals(4000L, secondState.single { it.number == 28 }.asLong())
        val secondContext = SabrProto.fields(secondBody.single { it.number == 19 }.asBytes())
        assertArrayEquals(cookie1, secondContext.single { it.number == 3 }.asBytes())

        // Üçüncü istek (EOF öncesi): playerTimeMs 8000, çerez cookie2.
        val thirdBody = SabrProto.fields(fetcher.calls[2].body!!)
        assertEquals(8000L, thirdBody.single { it.number == 4 }.asLong())
        val thirdContext = SabrProto.fields(thirdBody.single { it.number == 19 }.asBytes())
        assertArrayEquals(cookie2, thirdContext.single { it.number == 3 }.asBytes())
    }

    @Test
    fun `open startTimeMs ilk istegi hedef zamanla gonderir`() {
        val fetcher = FakeFetcher { captured, _ -> response(captured.url, emptyList()) }
        val reader = SabrStreamReader(SabrClient(fetcher, "TestAgent/1.0"), streams(), itag = 243)
        reader.open(position = 0L, startTimeMs = 267_382L)
        assertThrows<IOException> { reader.read(ByteArray(4), 0, 4) }
        assertEquals(1, fetcher.calls.size)
        val body = SabrProto.fields(fetcher.calls[0].body!!)
        assertEquals(267_382L, body.single { it.number == 4 }.asLong(), "mediaStartTimeMs hedef olmalı")
        val state = SabrProto.fields(body.single { it.number == 1 }.asBytes())
        assertEquals(267_382L, state.single { it.number == 28 }.asLong(), "clientAbrState.playerTimeMs hedef olmalı")
    }

    @Test
    fun `audio reader receives only its own itag bytes from the same response`() {
        val fetcher = FakeFetcher { captured, _ ->
            response(
                captured.url,
                listOf(
                    UmpPart(SabrUmp.MEDIA_HEADER, headerPayload(1, 243, init = true)),
                    UmpPart(SabrUmp.MEDIA_HEADER, headerPayload(2, 251, init = true)),
                    UmpPart(SabrUmp.MEDIA, media(1, 1, 2)),
                    UmpPart(SabrUmp.MEDIA, media(2, 9, 8)),
                    cookiePolicy(cookie1),
                ),
            )
        }
        val reader = SabrStreamReader(SabrClient(fetcher, "TestAgent/1.0"), streams(), itag = 251)
        reader.open(0)
        val buffer = ByteArray(8)
        val n = reader.read(buffer, 0, buffer.size)
        assertEquals(2, n)
        assertArrayEquals(byteArrayOf(9, 8), buffer.copyOf(n))
        assertEquals(1, fetcher.calls.size)
    }

    @Test
    fun `status 3 fails with attestation required and no url in message`() {
        val fetcher = FakeFetcher { captured, _ ->
            response(
                captured.url,
                listOf(protection(StreamProtectionStatus.STATUS_ATTESTATION_REQUIRED)),
            )
        }
        val reader = SabrStreamReader(SabrClient(fetcher, "TestAgent/1.0"), streams(), itag = 243)
        reader.open(0)
        val error = assertThrows<IOException> { reader.read(ByteArray(8), 0, 8) }
        assertEquals("sabr: attestation required", error.message)
        assertFalse(error.message!!.contains("http"))
        assertFalse(error.message!!.contains("googlevideo"))
    }

    @Test
    fun `redirect updates url and retries once`() {
        val redirect = "https://redirect.googlevideo.com/videoplayback?sabr=1&n=SOLVED_SABR"
        val fetcher = FakeFetcher { captured, call ->
            if (call == 1) {
                response(
                    captured.url,
                    listOf(
                        UmpPart(
                            SabrUmp.SABR_REDIRECT,
                            SabrProto.encode { writeString(1, redirect) },
                        ),
                    ),
                )
            } else {
                response(
                    captured.url,
                    listOf(
                        UmpPart(SabrUmp.MEDIA_HEADER, headerPayload(1, 243, init = true)),
                        UmpPart(SabrUmp.MEDIA, media(1, 7, 8)),
                        cookiePolicy(cookie1),
                    ),
                )
            }
        }
        val reader = SabrStreamReader(SabrClient(fetcher, "TestAgent/1.0"), streams(), itag = 243)
        reader.open(0)
        val buffer = ByteArray(8)
        assertEquals(2, reader.read(buffer, 0, 8))
        assertArrayEquals(byteArrayOf(7, 8), buffer.copyOf(2))
        assertEquals(2, fetcher.calls.size)
        assertEquals(url, fetcher.calls[0].url)
        assertEquals(redirect, fetcher.calls[1].url)
    }

    @Test
    fun `sabr error is sanitized and reload player response fails cleanly`() {
        val errorFetcher = FakeFetcher { captured, _ ->
            response(
                captured.url,
                listOf(
                    UmpPart(
                        SabrUmp.SABR_ERROR,
                        SabrProto.encode {
                            writeString(1, "sabr.malformed_config")
                            writeInt32(2, 2)
                        },
                    ),
                ),
            )
        }
        val reader = SabrStreamReader(SabrClient(errorFetcher, "TestAgent/1.0"), streams(), itag = 243)
        reader.open(0)
        val error = assertThrows<IOException> { reader.read(ByteArray(8), 0, 8) }
        assertEquals("sabr: sabr.malformed_config (code 2)", error.message)

        val reloadFetcher = FakeFetcher { captured, _ ->
            response(captured.url, listOf(UmpPart(SabrUmp.RELOAD_PLAYER_RESPONSE, ByteArray(0))))
        }
        val reload = SabrStreamReader(SabrClient(reloadFetcher, "TestAgent/1.0"), streams(), itag = 243)
        reload.open(0)
        val reloadError = assertThrows<IOException> { reload.read(ByteArray(8), 0, 8) }
        assertTrue(reloadError.message!!.contains("reload player response"))
        assertNotNull(reloadError.message)
    }

    /**
     * **Sunucu reddi** (2026-12-16, cihazda "video oynatılmıyor" — OK9-Q8P6s-s): SABR bazı
     * videolarda hiç medya vermiyor; yanıt yalnız `SABR_CONTEXT_UPDATE` + `SNACKBAR_MESSAGE` +
     * **boş çerezli** `NEXT_REQUEST_POLICY`. Eskiden boş çerez "ilerleme" sayılıyor, ikinci
     * istekten sonra sessizce EOF dönüyordu; ExoPlayer boş veriyi konteyner sanıp hata veriyordu.
     */
    @Test
    fun `server refusal with empty cookie is an error before any media, not end of stream`() {
        val refusal = listOf(
            UmpPart(SabrUmp.SABR_CONTEXT_UPDATE, byteArrayOf(0x08, 0x05, 0x10, 0x04)),
            UmpPart(SabrUmp.SNACKBAR_MESSAGE, byteArrayOf(0x08, 0x01)),
            UmpPart(SabrUmp.NEXT_REQUEST_POLICY, byteArrayOf(0x3a, 0x00)), // alan 7, uzunluk 0
        )
        val fetcher = FakeFetcher { captured, _ -> response(captured.url, refusal) }
        val reader = SabrStreamReader(SabrClient(fetcher, "TestAgent/1.0"), streams(), itag = 243)
        reader.open(0)
        val error = assertThrows<IOException> { reader.read(ByteArray(8), 0, 8) }
        assertEquals("sabr: empty media response", error.message)
        assertEquals(1, fetcher.calls.size, "boş çerez ilerleme değildir: ikinci istek atılmaz")
        assertFalse(error.message!!.contains("googlevideo"))
    }

    @Test
    fun `server refusal with rotating cookie fails with no media before any byte`() {
        // Reddin başka biçimi: çerez her yanıtta değişiyor ama medya hiç gelmiyor. Döngü yok:
        // `maxConsecutiveEmpty` boş yanıttan sonra medya yoksa hata, sessiz EOF değil.
        val fetcher = FakeFetcher { captured, n ->
            response(captured.url, listOf(cookiePolicy(byteArrayOf(n.toByte()))))
        }
        val reader = SabrStreamReader(SabrClient(fetcher, "TestAgent/1.0"), streams(), itag = 243)
        reader.open(0)
        val error = assertThrows<IOException> { reader.read(ByteArray(8), 0, 8) }
        assertEquals("sabr: no media", error.message)
    }
}
