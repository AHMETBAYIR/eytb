package dev.eytb.gate

import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * Göreli tarih metni — tek yer, saat enjekte edilir.
 *
 * Testin tamamı **sabit bir anla** koşar; sınırlar (59/60 sn, 23/24 sa, 6/7 gün,
 * 29/30 gün) tam o eşikte denenir. Bölge de sabit (`Europe/Istanbul`) çünkü mutlak
 * tarih biçimi bölgeye bağlı: testi makinenin saat dilimine bırakmak, başka bir
 * makinede bir gün kayması demek olurdu.
 */
class UploadedAtTextTest {

    private val zone: ZoneId = ZoneId.of("Europe/Istanbul")

    /** 14 Aralık 2026, 12:00 (İstanbul). Kış saati: UTC+3. */
    private val now: Instant = Instant.parse("2026-12-14T09:00:00Z")

    private fun ago(duration: Duration): String? =
        uploadedAtText(now.minus(duration), now, zone)

    private fun ago(seconds: Long): String? = ago(Duration.ofSeconds(seconds))

    @Test
    fun `tarih yoksa alan hic yazilmaz`() {
        // "bilinmiyor" gibi bir metin de yok: künye tarihsiz kalır.
        assertAll(
            { assertNull(uploadedAtText(null, now, zone)) },
            { assertNull(summary(uploadedAt = null).uploadedAtText(now, zone)) },
        )
    }

    @Test
    fun `bir dakikanin altinda az once`() {
        assertAll(
            { assertEquals("az önce", ago(0)) },
            { assertEquals("az önce", ago(1)) },
            { assertEquals("az önce", ago(59)) },
            // Tam 60 sn bir dakikaya döner: sınır üstten dahil-değil.
            { assertEquals("1 dk önce", ago(60)) },
        )
    }

    @Test
    fun `dakika sinira kadar dakika`() {
        assertAll(
            { assertEquals("12 dk önce", ago(12 * 60L)) },
            { assertEquals("59 dk önce", ago(59 * 60L)) },
            { assertEquals("59 dk önce", ago(59 * 60L + 59)) },
        )
    }

    @Test
    fun `saat siniri 23 te kalir 24 te gune doner`() {
        val hour = 3600L
        assertAll(
            { assertEquals("1 sa önce", ago(hour)) },
            { assertEquals("3 sa önce", ago(3 * hour)) },
            { assertEquals("23 sa önce", ago(23 * hour)) },
            { assertEquals("23 sa önce", ago(24 * hour - 1)) },
            // Tam 24 sa = 1 gün; "24 sa önce" diye bir metin yok.
            { assertEquals("1 gün önce", ago(24 * hour)) },
        )
    }

    @Test
    fun `gun siniri 6 da kalir 7 de haftaya doner`() {
        val day = 86_400L
        assertAll(
            { assertEquals("2 gün önce", ago(2 * day)) },
            { assertEquals("6 gün önce", ago(6 * day)) },
            { assertEquals("6 gün önce", ago(7 * day - 1)) },
            { assertEquals("1 hafta önce", ago(7 * day)) },
        )
    }

    @Test
    fun `hafta siniri 29 da kalir 30 da aya doner`() {
        val day = 86_400L
        assertAll(
            { assertEquals("1 hafta önce", ago(8 * day)) },
            { assertEquals("4 hafta önce", ago(29 * day)) },
            { assertEquals("4 hafta önce", ago(30 * day - 1)) },
            { assertEquals("1 ay önce", ago(30 * day)) },
            { assertEquals("2 ay önce", ago(75 * day)) },
            { assertEquals("12 ay önce", ago(364 * day)) }, // 364/30 = 12 (tam bölme)
        )
    }

    @Test
    fun `yil siniri 365 te yila doner`() {
        val day = 86_400L
        assertAll(
            { assertEquals("12 ay önce", ago(365 * day - 1)) },
            { assertEquals("1 yıl önce", ago(365 * day)) },
            // Cihazda ölçülen vaka: 2005 tarihli video 2026'da "21 yıl önce" demeli;
            // eskiden "12 Ara 2005" yazıyordu (yanlış ay — mutlak tarih kaldırıldı).
            { assertEquals("21 yıl önce", ago(365 * day * 21)) },
        )
    }

    @Test
    fun `ileri tarih eksi deger yazmaz`() {
        // Saat sıçraması ya da prömiyer tarihi: "-5 dk önce" yazmak yanlış olurdu.
        assertAll(
            { assertEquals("az önce", uploadedAtText(now.plusSeconds(300), now, zone)) },
            { assertEquals("az önce", uploadedAtText(now.plus(Duration.ofDays(2)), now, zone)) },
        )
    }


    private fun summary(uploadedAt: Instant?) = VideoSummary(
        videoId = VideoId("dQw4w9WgXcQ"),
        channelId = ChannelId("UC" + "a".repeat(22)),
        title = "Kılıç Ustası",
        durationSeconds = 300,
        thumbnailUrl = null,
        isShort = null,
        uploadedAt = uploadedAt,
    )
}
