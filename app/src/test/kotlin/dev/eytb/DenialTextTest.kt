package dev.eytb

import dev.eytb.policy.DenyReason
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * **Denetim kaydı metinleri** (ticket 18): gerekçe etiketi + saat biçimi.
 *
 * Ekranın kendisi ekran görüntüsüyle doğrulanır; burada kilitlenen şey metnin kuralları:
 * her `DenyReason` **tek kısa etikete** eşlenir (yeni bir gerekçe eklenirse `when`
 * derlenmez), etiket çocuğa danışan cümleyle karışmaz, ve saat bugün/dün ayrımını
 * **güvenilen saate** göre yapar.
 */
class DenialTextTest {

    private val zone: ZoneId = ZoneId.of("Europe/Istanbul")

    @Test
    fun `her gerekce tek satirlik kisa etikete eslenir`() {
        DenyReason.entries.forEach { reason ->
            val label = denialLabel(reason)
            assertTrue(label.isNotBlank(), "$reason için etiket boş")
            assertFalse(label.contains('\n'), "$reason etiketi tek satır olmalı")
            assertFalse(label.contains('!'), "$reason etiketi ünlem taşımamalı: $label")
            assertTrue(label.length <= 20, "$reason etiketi sütuna sığmıyor: $label")
        }
    }

    @Test
    fun `etiket cocuga danisan cumle degil`() {
        // Etiket veliye ait: çocuğa "yarın yine izleyebilirsin" diyen cümle satır sağında
        // 40 karakter yer kaplamaz. İkisi ayrı tutuluyor; biri diğerine dönüşürse bu test düşer.
        val window = dev.eytb.policy.Window(
            dev.eytb.policy.TimeOfDay(7, 0),
            dev.eytb.policy.TimeOfDay(22, 0),
        )
        DenyReason.entries.forEach { reason ->
            assertFalse(
                denialLabel(reason) == refusalText(reason, window),
                "$reason etiketi çocuk cümlesiyle aynı",
            )
        }
    }

    @Test
    fun `bugunun denemesi yalniz saat yazar`() {
        val now = Instant.parse("2026-12-14T12:00:00Z")
        val at = Instant.parse("2026-12-14T09:32:00Z")
        // Europe/Istanbul = UTC+3 → 12:32 yerel.
        assertEquals("12:32", formatAttemptTime(at, now, zone))
    }

    @Test
    fun `baska gunun denemesi gun ve ay tasir`() {
        val now = Instant.parse("2026-12-14T12:00:00Z")
        val at = Instant.parse("2026-12-03T09:05:00Z")
        // 3 Aralık 12:05 yerel — yıl yazılmıyor (kayıt en fazla 100 satır tutuyor).
        assertEquals("3.12 12:05", formatAttemptTime(at, now, zone))
    }

    @Test
    fun `gece yarisini asan deneme ertesi gun sayilir`() {
        // 21:30 UTC = 00:30 yerel (ertesi gün): "bugün" ile aynı gün olamaz.
        val now = Instant.parse("2026-12-14T20:00:00Z")
        val at = Instant.parse("2026-12-14T21:30:00Z")
        assertEquals("15.12 00:30", formatAttemptTime(at, now, zone))
    }
}
