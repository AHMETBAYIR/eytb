package dev.eytb.data

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SabrUmpTest {

    @Test
    fun `custom varint round trips boundary values`() {
        val values = listOf(
            0L, 1L, 127L, 128L, 16_383L, 16_384L,
            2_097_151L, 2_097_152L, 268_435_455L, 268_435_456L,
            1_234_567_890L, 0x7FFF_FFFFL, 0xFFFF_FFFFL,
        )
        for (value in values) {
            val encoded = SabrUmp.writeVarint(value)
            val decoded = SabrUmp.readVarint(encoded, 0)
            assertEquals(value, decoded?.value, "değer $value")
            assertEquals(encoded.size, decoded?.nextOffset, "değer $value")
        }
    }

    @Test
    fun `custom varint uses report byte layout`() {
        assertEquals(listOf(0x00), hex(SabrUmp.writeVarint(0)))
        assertEquals(listOf(0x7f), hex(SabrUmp.writeVarint(127)))
        assertEquals(listOf(0x80, 0x02), hex(SabrUmp.writeVarint(128)))
        assertEquals(listOf(0xbf, 0xff), hex(SabrUmp.writeVarint(16_383)))
        assertEquals(listOf(0xc0, 0x00, 0x02), hex(SabrUmp.writeVarint(16_384)))
        assertEquals(listOf(0xdf, 0xff, 0xff), hex(SabrUmp.writeVarint(2_097_151)))
        assertEquals(listOf(0xe0, 0x00, 0x00, 0x02), hex(SabrUmp.writeVarint(2_097_152)))
        assertEquals(
            listOf(0xef, 0xff, 0xff, 0xff),
            hex(SabrUmp.writeVarint(268_435_455)),
        )
        assertEquals(
            listOf(0xf0, 0x00, 0x00, 0x00, 0x10),
            hex(SabrUmp.writeVarint(268_435_456)),
        )
        assertEquals(
            listOf(0xf0, 0x78, 0x56, 0x34, 0x12),
            hex(SabrUmp.writeVarint(0x1234_5678)),
        )
        // 0xFFFFFFFF gibi işaretsiz 32 bit değer 5 baytlık yoldan geçer.
        assertEquals(
            listOf(0xf0, 0xff, 0xff, 0xff, 0xff),
            hex(SabrUmp.writeVarint(0xFFFF_FFFFL)),
        )
    }

    private fun hex(bytes: ByteArray): List<Int> = bytes.map { it.toInt() and 0xff }

    @Test
    fun `truncated varint header returns null`() {
        assertNull(SabrUmp.readVarint(ByteArray(0), 0))
        assertNull(SabrUmp.readVarint(byteArrayOf(0x80.toByte()), 0))
        assertNull(SabrUmp.readVarint(byteArrayOf(0xc0.toByte(), 0x01), 0))
        assertNull(SabrUmp.readVarint(byteArrayOf(0xe0.toByte(), 0x01, 0x02), 0))
        assertNull(SabrUmp.readVarint(byteArrayOf(0xf0.toByte(), 0x01, 0x02, 0x03), 0))
    }

    @Test
    fun `parts parse with synthetic media header media and next request policy`() {
        val headerPayload = byteArrayOf(0x08, 0x01, 0x18, 0xf3.toByte(), 0x01)
        val mediaPayload = byteArrayOf(7) + byteArrayOf(0x1a, 0x45, 0xdf.toByte(), 0xa3.toByte())
        val policyPayload = byteArrayOf(0x3a, 0x03, 0x01, 0x02, 0x03)
        val raw = SabrUmp.encodePart(SabrUmp.MEDIA_HEADER, headerPayload) +
            SabrUmp.encodePart(SabrUmp.MEDIA, mediaPayload) +
            SabrUmp.encodePart(SabrUmp.NEXT_REQUEST_POLICY, policyPayload)

        val parts = SabrUmp.parse(raw)
        assertEquals(3, parts.size)
        assertAllPartsPresent(parts)

        assertEquals(SabrUmp.MEDIA_HEADER, parts[0].type)
        assertArrayEquals(headerPayload, parts[0].payload)
        assertFalse(parts[0].partial)

        assertEquals(SabrUmp.MEDIA, parts[1].type)
        assertArrayEquals(mediaPayload, parts[1].payload)
        val split = SabrUmp.splitMedia(parts[1].payload)
        assertEquals(7, split?.first)
        assertArrayEquals(byteArrayOf(0x1a, 0x45, 0xdf.toByte(), 0xa3.toByte()), split?.second)
        assertEquals(7, SabrUmp.mediaHeaderId(parts[1].payload))
        assertArrayEquals(
            byteArrayOf(0x1a, 0x45, 0xdf.toByte(), 0xa3.toByte()),
            SabrUmp.mediaBytes(parts[1].payload),
        )

        assertEquals(SabrUmp.NEXT_REQUEST_POLICY, parts[2].type)
        assertArrayEquals(policyPayload, parts[2].payload)
        assertEquals(SabrUmp.NEXT_REQUEST_POLICY, 35)
    }

    private fun assertAllPartsPresent(parts: List<UmpPart>) {
        assertTrue(parts.all { !it.partial })
        assertEquals(SabrUmp.MEDIA_HEADER, 20)
        assertEquals(SabrUmp.MEDIA, 21)
        assertEquals(SabrUmp.MEDIA_END, 22)
        assertEquals(SabrUmp.FORMAT_INITIALIZATION_METADATA, 42)
        assertEquals(SabrUmp.SABR_REDIRECT, 43)
        assertEquals(SabrUmp.SABR_ERROR, 44)
        assertEquals(SabrUmp.STREAM_PROTECTION_STATUS, 58)
        assertEquals(SabrUmp.PROBE_SUCCESS, 72)
    }

    @Test
    fun `multi byte part size round trips`() {
        val payload = ByteArray(300) { (it and 0xff).toByte() }
        val encoded = SabrUmp.encodePart(SabrUmp.MEDIA, payload)
        // Uzunluk 300 → iki baytlık UMP varint: 0xac 0x04 (300 = 0x2c | 0x80, 300 >> 6 = 4)
        assertEquals(0xac, encoded[1].toInt() and 0xff)
        assertEquals(0x04, encoded[2].toInt() and 0xff)
        val parsed = SabrUmp.parse(encoded).single()
        assertEquals(SabrUmp.MEDIA, parsed.type)
        assertArrayEquals(payload, parsed.payload)
        assertFalse(parsed.partial)
    }

    @Test
    fun `truncated trailing part is marked partial`() {
        val encoded = SabrUmp.encodePart(SabrUmp.MEDIA, byteArrayOf(1, 2, 3))
        val truncated = encoded.copyOf(3) // başlık (tip+uzunluk) + 1 bayt yük
        val parsed = SabrUmp.parse(truncated)
        assertEquals(1, parsed.size)
        assertEquals(SabrUmp.MEDIA, parsed[0].type)
        assertTrue(parsed[0].partial)
        assertArrayEquals(byteArrayOf(1), parsed[0].payload)

        val headerOnly = encoded.copyOf(1) // tip var, uzunluk yok
        assertTrue(SabrUmp.parse(headerOnly).isEmpty())
    }

    @Test
    fun `media end payload carries header id`() {
        assertEquals(9, SabrUmp.mediaEndHeaderId(byteArrayOf(9)))
        assertNull(SabrUmp.mediaEndHeaderId(ByteArray(0)))
        assertNull(SabrUmp.splitMedia(ByteArray(0)))
    }
}
