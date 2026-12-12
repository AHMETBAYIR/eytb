package dev.eytb.download

import dev.eytb.gate.ByteRange
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Bayt aritmetiği — saf, ağsız, dosyasız.
 *
 * Buradaki her test, "kaldığı yerden devam" iddiasının tek dayanağı: hangi baytın
 * isteneceğini yanlış hesaplayan bir indirici, dosyayı **sessizce bozar** (doğru boyutta,
 * yanlış içerik) ve bunu ancak mux'ta fark ederiz.
 */
class ContentRangeTest {

    @Test
    fun `content-range toplam boyutu verir`() {
        val parsed = ContentRange.parse("bytes 0-738/433081")

        assertEquals(0L, parsed?.first)
        assertEquals(738L, parsed?.last)
        assertEquals(433081L, parsed?.total)
        assertEquals(739L, parsed?.length)
    }

    @Test
    fun `toplam bilinmiyorsa -1 olur`() {
        assertEquals(-1L, ContentRange.parse("bytes 0-1023/*")?.total)
    }

    @Test
    fun `doymamis aralik 416 basligi de toplami tasir`() {
        val parsed = ContentRange.parse("bytes */433081")

        assertEquals(433081L, parsed?.total)
        assertTrue(parsed!!.first < 0, "doymamış aralıkta first negatif")
    }

    @Test
    fun `anlasilmayan baslik hata degil null`() {
        assertNull(ContentRange.parse(null))
        assertNull(ContentRange.parse(""))
        assertNull(ContentRange.parse("bytes"))
        assertNull(ContentRange.parse("bytes 738-0/100"))
        assertNull(ContentRange.parse("items 0-1/2"))
    }

    @Test
    fun `bosluk ve buyuk harf toleransi`() {
        assertEquals(10L, ContentRange.parse("BYTES 0-9/10")?.total)
        assertEquals(0L, ContentRange.parse("  bytes 0-9/10  ")?.first)
    }
}

class RangePlanTest {

    private val init = ByteRange(0, 738)
    private val index = ByteRange(739, 806)
    private val total = 433_081L

    @Test
    fun `ilk istek tam olarak baslatma segmentidir`() {
        // İlk istek 512 KB'lık bir parça değil: `initRange`'in kendisi. Böylece `Range`
        // desteği ve toplam boyut ilk yanıtta öğrenilir.
        assertEquals(ByteRange(0, 738), RangePlan.next(0, init, index, total = -1, chunk = 4096))
    }

    @Test
    fun `ikinci istek indeks kutusudur`() {
        assertEquals(ByteRange(739, 806), RangePlan.next(739, init, index, total, chunk = 4096))
    }

    @Test
    fun `indeksten sonra sabit parcalar`() {
        assertEquals(ByteRange(807, 807 + 4095), RangePlan.next(807, init, index, total, chunk = 4096))
    }

    @Test
    fun `son parca dosya sonunda kirpilir`() {
        val next = RangePlan.next(total - 100, init, index, total, chunk = 4096)

        assertEquals(total - 100, next?.start)
        assertEquals(total - 1, next?.endInclusive)
    }

    @Test
    fun `dosya bittiyse istek yok`() {
        assertNull(RangePlan.next(total, init, index, total))
        assertNull(RangePlan.next(total + 10, init, index, total))
    }

    @Test
    fun `yarim kalmis init icinde devam eder`() {
        assertEquals(ByteRange(100, 738), RangePlan.next(100, init, index, total, chunk = 4096))
    }

    @Test
    fun `boyut bilinmiyorken de sinirli istek uretir`() {
        val next = RangePlan.next(0, init, index, total = -1, chunk = 4096)

        assertTrue(next!!.endInclusive >= next.start)
        assertEquals(738L, next.endInclusive)
    }

    @Test
    fun `parcalar dosyayi tam ve bosluksuz kaplar`() {
        val chunks = RangePlan.chunks(total, chunk = 100_000)

        assertEquals(0L, chunks.first().start)
        assertEquals(total - 1, chunks.last().endInclusive)
        chunks.zipWithNext().forEach { (a, b) -> assertEquals(a.endInclusive + 1, b.start) }
        assertEquals(total, chunks.sumOf { it.length })
    }

    @Test
    fun `araliklar dosyayla uyusmuyorsa kabul edilmez`() {
        assertTrue(RangePlan.isPlausible(init, index, total))
        assertFalse(RangePlan.isPlausible(init, index, total = 700), "index dosya dışında")
        assertFalse(RangePlan.isPlausible(ByteRange(4, 738), index, total), "init sıfırdan başlamıyor")
        assertFalse(RangePlan.isPlausible(init, ByteRange(600, 806), total), "index init ile çakışıyor")
        assertFalse(RangePlan.isPlausible(init, index, total = 0))
    }
}

class Mp4SniffTest {

    @Test
    fun `ftyp markasi okunur`() {
        val mp4 = FakeMp4()

        assertEquals("dash", Mp4Sniff.brand(mp4.bytes.copyOfRange(0, 16)))
    }

    @Test
    fun `mp4 olmayan baytlar ftyp dondurmez`() {
        val html = "<!DOCTYPE html><html><body>403</body></html>".toByteArray()

        assertNull(Mp4Sniff.brand(html))
        assertFalse(Mp4Sniff.hasMoov(html))
    }

    @Test
    fun `sidx kutusu taninir`() {
        val mp4 = FakeMp4()
        val indexBytes = mp4.bytes.copyOfRange(
            mp4.indexRange.start.toInt(),
            mp4.indexRange.endInclusive.toInt() + 1,
        )

        assertTrue(Mp4Sniff.startsWithSidx(indexBytes))
        assertTrue(Mp4Sniff.hasMoov(mp4.bytes.copyOfRange(0, mp4.initRange.endInclusive.toInt() + 1)))
    }
}
