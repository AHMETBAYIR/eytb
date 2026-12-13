package dev.eytb.data

import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.schabi.newpipe.extractor.localization.DateWrapper
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * Yayın tarihi ayrıştırma — **tahmin yok** sözleşmesi.
 *
 * Kural: extractor an veriyorsa an aynen geçer; vermiyorsa `null`. Arası yok: ne
 * "şimdi" ne "bugünün başı" gibi bir varsayılan. Tarihi yanlış bilmek, tarihi
 * bilmemekten kötüdür — sıralama ve "yeni videolar" iddiası buna bakıyor.
 */
class UploadDatesTest {

    private fun item(uploadDate: DateWrapper? = null) = StreamInfoItem(
        0,
        "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
        "başlık",
        StreamType.VIDEO_STREAM,
    ).apply { setUploadDate(uploadDate) }

    @Test
    fun `kaynak tarih vermezse null`() {
        // Canlı yayın/tarihsiz öğe: alan hiç yok.
        assertNull(uploadedAtOf(item(uploadDate = null)))
    }

    @Test
    fun `an aynen gecer`() {
        val an = Instant.parse("2026-12-11T09:30:00Z")

        assertAll(
            { assertEquals(an, uploadedAtOf(item(DateWrapper(an)))) },
            // Yaklaşık tarih de gerçek bir andır: "3 gün önce" metninden çözülmüş olabilir.
            { assertEquals(an, uploadedAtOf(item(DateWrapper(an, true)))) },
        )
    }

    @Test
    fun `offset tarih an olarak okunur`() {
        // Kanal akışında tarih çoğu kez OffsetDateTime olarak geliyor.
        val odt = OffsetDateTime.of(2026, 12, 11, 12, 30, 0, 0, ZoneOffset.ofHours(3))

        assertEquals(Instant.parse("2026-12-11T09:30:00Z"), uploadedAtOf(item(DateWrapper(odt))))
    }

    @Test
    fun `saniye hassasiyeti korunur`() {
        // Tarih bir gün değil bir an: aynı günün videoları arasında sıralama bozulmasın.
        val an = Instant.parse("2026-12-11T09:30:41Z")

        assertEquals(41, uploadedAtOf(item(DateWrapper(an)))!!.epochSecond % 60)
    }
}
