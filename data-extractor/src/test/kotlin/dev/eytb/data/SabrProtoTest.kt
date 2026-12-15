package dev.eytb.data

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SabrProtoTest {

    private val ustreamer = byteArrayOf(0x0a, 0x0b, 0x0c, 0x0d)

    private fun sampleRequest() = SabrAbrRequest(
        ustreamerConfig = ustreamer,
        clientVersion = "2.20261215.00.00",
        playerTimeMs = 12_000L,
        mediaStartTimeMs = 9_000L,
        videoItags = listOf(243),
        audioItags = listOf(251),
        poToken = byteArrayOf(0x01, 0x02, 0x03),
        playbackCookie = byteArrayOf(0x09, 0x08, 0x07),
        selectedFormatItags = listOf(243, 251),
        bandwidthEstimate = 1_500_000,
        stickyResolution = 360,
        clientName = 56,
        hl = "en",
        osName = "Windows",
        osVersion = "10.0",
        visibility = 2,
        playbackRate = 1.0f,
        enabledTrackTypesBitfield = 0,
    )

    @Test
    fun `encodeAbrRequest fields match verified wire map`() {
        val body = SabrProto.encodeAbrRequest(sampleRequest())
        val fields = SabrProto.fields(body)

        assertArrayEquals(ustreamer, fields.single { it.number == 5 }.asBytes())
        assertEquals(9_000L, fields.single { it.number == 4 }.asLong())

        // field 16 audio, field 17 video (FormatId: field 1 itag int32)
        val audio = fields.single { it.number == 16 }
        val video = fields.single { it.number == 17 }
        assertEquals(251, FormatId.decode(audio.asBytes()).itag)
        assertEquals(243, FormatId.decode(video.asBytes()).itag)
        assertEquals(251, SabrProto.fields(audio.asBytes()).single { it.number == 1 }.asInt())
        assertEquals(243, SabrProto.fields(video.asBytes()).single { it.number == 1 }.asInt())

        // field 2 selectedFormatIds (client'ın init'ini aldığı biçimler)
        val selected = fields.filter { it.number == 2 }.map { FormatId.decode(it.asBytes()).itag }
        assertEquals(listOf(243, 251), selected)

        // field 19 StreamerContext
        val contextFields = SabrProto.fields(fields.single { it.number == 19 }.asBytes())
        val clientInfo = SabrProto.fields(contextFields.single { it.number == 1 }.asBytes())
        assertEquals("en", clientInfo.single { it.number == 1 }.asString())
        assertEquals(56, clientInfo.single { it.number == 16 }.asInt())
        assertEquals("2.20261215.00.00", clientInfo.single { it.number == 17 }.asString())
        assertEquals("Windows", clientInfo.single { it.number == 18 }.asString())
        assertEquals("10.0", clientInfo.single { it.number == 19 }.asString())
        assertArrayEquals(byteArrayOf(0x01, 0x02, 0x03), contextFields.single { it.number == 2 }.asBytes())
        assertArrayEquals(byteArrayOf(0x09, 0x08, 0x07), contextFields.single { it.number == 3 }.asBytes())

        // field 1 ClientAbrState
        val state = SabrProto.fields(fields.single { it.number == 1 }.asBytes())
        assertEquals(12_000L, state.single { it.number == 28 }.asLong())
        assertEquals(360, state.single { it.number == 21 }.asInt())
        assertEquals(1_500_000L, state.single { it.number == 23 }.asLong())
        assertEquals(2, state.single { it.number == 34 }.asInt())
        val rate = state.single { it.number == 35 }
        assertEquals(SabrProto.WIRE_FIXED32, rate.wireType)
        assertEquals(1.0f, rate.asFloat())
        assertEquals(0, state.single { it.number == 40 }.asInt())
    }

    @Test
    fun `mediaStartTimeMs defaults to playerTimeMs and abr state can be omitted`() {
        val request = SabrAbrRequest(
            ustreamerConfig = ustreamer,
            clientVersion = "2.20261215.00.00",
            playerTimeMs = 15_000L,
            audioItags = listOf(251),
            videoItags = listOf(243),
            poToken = null,
            playbackCookie = null,
            includeAbrState = false,
        )
        val fields = SabrProto.fields(SabrProto.encodeAbrRequest(request))
        assertEquals(15_000L, fields.single { it.number == 4 }.asLong())
        assertTrue(fields.none { it.number == 1 })
        // poToken/cookie sağlanmadıysa StreamerContext'te yok.
        val contextFields = SabrProto.fields(fields.single { it.number == 19 }.asBytes())
        assertTrue(contextFields.none { it.number == 2 })
        assertTrue(contextFields.none { it.number == 3 })
        assertNotNull(contextFields.singleOrNull { it.number == 1 })

        // selectedFormatIds boş ilk istekte gönderilmez.
        assertTrue(fields.none { it.number == 2 })
    }

    @Test
    fun `format id carries itag lastModified and xtags`() {
        val format = FormatId(itag = 251, lastModified = 1_652_616_485_380_067L, xtags = "acodec=opus")
        val fields = SabrProto.fields(format.encode())
        assertEquals(251, fields.single { it.number == 1 }.asInt())
        assertEquals(1_652_616_485_380_067L, fields.single { it.number == 2 }.asLong())
        assertEquals("acodec=opus", fields.single { it.number == 3 }.asString())
        assertEquals(format, FormatId.decode(format.encode()))
    }

    @Test
    fun `buffered ranges encode field 3 shape`() {
        val request = sampleRequest().copy(
            bufferedRanges = listOf(
                SabrBufferedRange(
                    formatId = FormatId(243),
                    startTimeMs = 0L,
                    durationMs = 15_000L,
                    startSegmentIndex = 1,
                    endSegmentIndex = 3,
                ),
            ),
        )
        val range = SabrProto.fields(SabrProto.encodeAbrRequest(request)).single { it.number == 3 }
        val rangeFields = SabrProto.fields(range.asBytes())
        assertEquals(243, FormatId.decode(rangeFields.single { it.number == 1 }.asBytes()).itag)
        assertEquals(15_000L, rangeFields.single { it.number == 3 }.asLong())
        assertEquals(1, rangeFields.single { it.number == 4 }.asInt())
        assertEquals(3, rangeFields.single { it.number == 5 }.asInt())
    }

    @Test
    fun `decode StreamProtectionStatus`() {
        // status=2, maxRetries=10 elle yazılmış tel baytları
        val status = StreamProtectionStatus.decode(byteArrayOf(0x08, 0x02, 0x10, 0x0a))
        assertEquals(2, status.status)
        assertEquals(10, status.maxRetries)
        assertEquals(StreamProtectionStatus.STATUS_ATTESTATION_PENDING, status.status)
    }

    @Test
    fun `decode MediaHeader with nested format id and time range`() {
        val wire = SabrProto.encode {
            writeInt32(1, 5)
            writeString(2, "j6F-bXTR2K0")
            writeInt32(3, 243)
            writeUInt64(4, 1_652_616_514_065_371L)
            writeString(5, "xtag")
            writeInt64(6, 1_197L)
            writeInt32(7, 1)
            writeBool(8, true)
            writeInt32(9, 2)
            writeInt64(10, 235_790L)
            writeInt64(11, 1_000L)
            writeInt64(12, 5_000L)
            writeBytes(13, SabrProto.encodeFormatId(FormatId(243, 123L, "x")))
            writeInt64(14, 126_068L)
            writeBytes(15, SabrProto.encode {
                writeInt64(1, 1_000L)
                writeInt64(2, 5_000L)
                writeInt32(3, 1_000)
            })
            writeUInt64(16, 999L)
            writeInt64(17, 7L)
            writeInt64(18, 8L)
        }
        val header = MediaHeader.decode(wire)
        assertEquals(5, header.headerId)
        assertEquals("j6F-bXTR2K0", header.videoId)
        assertEquals(243, header.itag)
        assertEquals(1_652_616_514_065_371L, header.lmt)
        assertEquals("xtag", header.xtags)
        assertEquals(1_197L, header.segmentByteRangeStart)
        assertEquals(1, header.compressionType)
        assertTrue(header.isInitializationSegment)
        assertEquals(2, header.segmentNum)
        assertEquals(235_790L, header.bitrateBps)
        assertEquals(1_000L, header.startMs)
        assertEquals(5_000L, header.durationMs)
        assertEquals(FormatId(243, 123L, "x"), header.formatId)
        assertEquals(126_068L, header.segmentLengthBytes)
        assertEquals(TimeRange(1_000L, 5_000L, 1_000), header.timeRange)
        assertEquals(999L, header.segmentLmt)
        assertEquals(7L, header.offsetFromStartOfSegment)
        assertEquals(8L, header.partialBytesToReturn)
    }

    @Test
    fun `decode NextRequestPolicy SabrRedirect SabrError and FormatInitializationMetadata`() {
        val policyWire = SabrProto.encode {
            writeInt32(1, 5_000)
            writeInt32(2, 10_000)
            writeInt32(3, 1_000)
            writeInt32(4, 250)
            writeInt32(5, 2_000)
            writeInt32(6, 4_000)
            writeBytes(7, byteArrayOf(0xaa.toByte(), 0xbb.toByte(), 0xcc.toByte()))
            writeString(8, "j6F-bXTR2K0")
            writeBool(9, true)
        }
        val policy = NextRequestPolicy.decode(policyWire)
        assertEquals(5_000L, policy.targetAudioReadaheadMs)
        assertEquals(10_000L, policy.targetVideoReadaheadMs)
        assertEquals(1_000L, policy.maxTimeSinceLastRequestMs)
        assertEquals(250L, policy.backoffTimeMs)
        assertEquals(2_000L, policy.minAudioReadaheadMs)
        assertEquals(4_000L, policy.minVideoReadaheadMs)
        assertArrayEquals(byteArrayOf(0xaa.toByte(), 0xbb.toByte(), 0xcc.toByte()), policy.playbackCookie)
        assertEquals("j6F-bXTR2K0", policy.videoId)
        assertTrue(policy.sendInitialSabrRequest)
        assertNull(NextRequestPolicy.decode(ByteArray(0)).playbackCookie)

        val redirect = SabrRedirect.decode(
            SabrProto.encode { writeString(1, "https://rr1.example.invalid/videoplayback?sabr=1") },
        )
        assertEquals("https://rr1.example.invalid/videoplayback?sabr=1", redirect.url)

        val error = SabrError.decode(SabrProto.encode {
            writeString(1, "sabr.malformed_config")
            writeInt32(2, 2)
        })
        assertEquals("sabr.malformed_config", error.type)
        assertEquals(2, error.code)

        val initWire = SabrProto.encode {
            writeString(1, "j6F-bXTR2K0")
            writeBytes(2, SabrProto.encodeFormatId(FormatId(243, 99L)))
            writeInt64(3, 289_900L)
            writeInt64(4, 42L)
            writeString(5, "video/webm; codecs=\"vp9\"")
            writeInt64(9, 289_900_000L)
            writeInt64(10, 1_000L)
            writeString(11, "clip")
            writeBytes(12, byteArrayOf(1, 2, 3))
        }
        val init = FormatInitializationMetadata.decode(initWire)
        assertEquals("j6F-bXTR2K0", init.videoId)
        assertEquals(FormatId(243, 99L), init.formatId)
        assertEquals(289_900L, init.endTimeMs)
        assertEquals(42L, init.endSegmentNum)
        assertEquals("video/webm; codecs=\"vp9\"", init.mimeType)
        assertEquals(289_900_000L, init.endTimeTicks)
        assertEquals(1_000L, init.endTimeTimescale)
        assertEquals("clip", init.clipId)
        assertArrayEquals(byteArrayOf(1, 2, 3), init.formatStream)
    }

    @Test
    fun `reader skips fixed64 unknown fields and rejects malformed input`() {
        val wire = SabrProto.encode { writeInt32(1, 7) } +
            byteArrayOf(((2 shl 3) or SabrProto.WIRE_FIXED64).toByte(), 1, 2, 3, 4, 5, 6, 7, 8) +
            SabrProto.encode { writeString(3, "ok") }
        val fields = SabrProto.fields(wire)
        assertEquals(7, fields.single { it.number == 1 }.asInt())
        assertEquals("ok", fields.single { it.number == 3 }.asString())
        assertEquals(SabrProto.WIRE_FIXED64, fields.single { it.number == 2 }.wireType)

        val malformed = byteArrayOf(0x0a, 0x05, 0x01) // length 5, yalnız 1 bayt
        assertFalse(runCatching { SabrProto.fields(malformed) }.isSuccess)
    }
}
