package dev.eytb.playback

import dev.eytb.gate.SabrStreams
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SabrByteCacheTest {

    private fun streams(tag: String) =
        SabrStreams(
            url = "https://example.invalid/$tag",
            ustreamerConfigB64 = "",
            clientVersion = "56",
            videoItag = 398,
            audioItag = 251,
            videoMime = "video/webm",
            audioMime = "audio/webm",
            videoHeight = 720,
            videoCodec = "av01",
        )

    @AfterTest
    fun cleanup() = SabrByteCache.clear()

    @Test
    fun `sabit ofsetten yazilan baytlar ayni ofsetten okunur`() {
        val s = streams("a")
        val data = ByteArray(10) { it.toByte() }
        SabrByteCache.write(s, 398, 100L, data, 0, 10)
        val out = ByteArray(6)
        assertEquals(6, SabrByteCache.read(s, 398, 102L, out, 0, 6))
        assertEquals(listOf<Byte>(2, 3, 4, 5, 6, 7), out.toList())
        assertTrue(SabrByteCache.has(s, 398, 102L))
        assertFalse(SabrByteCache.has(s, 398, 99L))
        assertFalse(SabrByteCache.has(s, 398, 110L))
    }

    @Test
    fun `sirali yazim tek parcada birlesir ve farkli itag karismaz`() {
        val s = streams("a")
        val first = ByteArray(4) { 1 }
        val second = ByteArray(4) { 2 }
        SabrByteCache.write(s, 398, 0L, first, 0, 4)
        SabrByteCache.write(s, 398, 4L, second, 0, 4)
        val out = ByteArray(8)
        assertEquals(8, SabrByteCache.read(s, 398, 0L, out, 0, 8))
        assertEquals(listOf<Byte>(1, 1, 1, 1, 2, 2, 2, 2), out.toList())
        assertEquals(0, SabrByteCache.read(s, 251, 0L, out, 0, 8), "başka itag bu baytları görmemeli")
    }

    @Test
    fun `bosluk olan ofsette veri uydurulmaz`() {
        val s = streams("a")
        SabrByteCache.write(s, 398, 0L, ByteArray(4) { 9 }, 0, 4)
        SabrByteCache.write(s, 398, 50L, ByteArray(4) { 7 }, 0, 4)
        val out = ByteArray(4)
        assertEquals(0, SabrByteCache.read(s, 398, 20L, out, 0, 4))
        assertEquals(0, SabrByteCache.read(s, 398, 4L, out, 0, 4), "boşluk ağ okuyucusuna düşmeli")
        assertEquals(4, SabrByteCache.read(s, 398, 50L, out, 0, 4))
        assertEquals(7, out[0])
    }

    @Test
    fun `farkli url anahtarlari ayri tutulur`() {
        val a = streams("a")
        val b = streams("b")
        SabrByteCache.write(a, 398, 0L, byteArrayOf(1), 0, 1)
        assertEquals(0, SabrByteCache.read(b, 398, 0L, ByteArray(1), 0, 1))
        assertEquals(1L, SabrByteCache.cachedBytes(a, 398))
        assertEquals(0L, SabrByteCache.cachedBytes(b, 398))
    }
}
