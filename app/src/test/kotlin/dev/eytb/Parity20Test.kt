package dev.eytb

import dev.eytb.policy.ChannelId
import dev.eytb.ui.flow.ui.components.shared.card.durationBadgeText
import kotlinx.coroutines.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parite #20 — küçük kopya/ölçü düzeltmelerinin **davranış** tarafı.
 *
 * Ölçü (6 dp rozet, 12 dp şerit köşesi) ve KDoc düzeltmeleri test edilmiyor: birinin sayısını
 * değiştirmek testi değil gözü ilgilendirir. Buradaki üç test ise çıktının **anlamı** değişen
 * yerleri ölçüyor.
 */
class Parity20Test {

    @Test
    fun `suresi bilinmeyen rozet cizilmez`() {
        // `0`/negatif: extractor videoyu çözemedi. Eskiden yer tutucu `--:--` yazılıyordu,
        // yani rozet "süresi bu kadar" diye okunan bir sayının yerini alıyordu.
        assertNull(durationBadgeText(durationSeconds = 0L, isLive = false))
        assertNull(durationBadgeText(durationSeconds = -1L, isLive = false))

        // Bilinen süre ve canlı yayın etiketi korunuyor.
        assertEquals("0:19", durationBadgeText(durationSeconds = 19L, isLive = false))
        assertEquals("1:02:00", durationBadgeText(durationSeconds = 3_720L, isLive = false))
        assertEquals("CANLI", durationBadgeText(durationSeconds = 0L, isLive = true))
    }

    @Test
    fun `iptal edilen coroutine yutulmaz`() {
        // `runCatching` burada `failure` döndürürdü: çağıran "feed kurulamadı" yazar ve iptal
        // edilmiş coroutine'in üstüne iptal edilmiş bir iş daha eklerdi.
        assertFailsWith<CancellationException> {
            catchingCancellation { throw CancellationException("iptal") }
        }

        // Gerçek hata hâlâ `Result.failure`: çağrı yerleri değişmedi.
        val failed = catchingCancellation { throw IllegalArgumentException("bozuk") }
        assertTrue(failed.isFailure)
        assertEquals("bozuk", failed.exceptionOrNull()?.message)

        // Mutlu yol da aynı desende.
        assertEquals(7, catchingCancellation { 7 }.getOrNull())
    }

    @Test
    fun `allowlist satir satir yazilir`() {
        val prefix = "prof_default_ch_"
        // İki ekleme **iki ayrı satır**: küme yeniden yazılmadığı için biri ötekini ezmiyor.
        val eklendi = allowlistFrom(
            keys = setOf("${prefix}UCa", "${prefix}UCb", "prof_default_cap_UCa", "prof_default_name"),
            prefix = prefix,
            legacy = emptySet(),
        )
        assertEquals(setOf(ChannelId("UCa"), ChannelId("UCb")), eklendi)

        // Göç uyumluluğu: eski tek `StringSet` hâlâ okunuyor, satırlarla **birleşiyor**.
        val gocSonrasi = allowlistFrom(
            keys = setOf("${prefix}UCc"),
            prefix = prefix,
            legacy = setOf("UCa"),
        )
        assertEquals(setOf(ChannelId("UCc"), ChannelId("UCa")), gocSonrasi)

        // Boş alt anahtar üyelik değildir (önek yanlışlıkla eşleşirse kanal uydurulmaz).
        assertEquals(emptySet(), allowlistFrom(setOf(prefix, prefix + " "), prefix, emptySet()))
    }
}
