package dev.eytb.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

/**
 * **Bayat sunucu zamanı** (ADR-0019): bazı yanıtların `Date` başlığı ~1 gün geride olabiliyor
 * (CDN/önbellek/saat sapması; ölçüldü 2026-12-15: iki yanıt arasında ±24 sa zıplayan
 * `ServerCorrection`lar). Böyle bir gözlem güvenilir saati geri çekmemeli; daha önce görülen
 * en büyük sunucu zamanı (monoton taban) altındaki `Date` yok sayılır.
 */
class StaleServerTimeTest {

    private fun instantAt(hour: Int, minute: Int) =
        monday(hour, minute).atZone(TEST_ZONE).toInstant()

    @Test
    fun `bayat sunucu saati guvenilir saati geri cekmez ve anomali uretmez`() {
        val time = FakeTime(monday(20, 0))
        time.clock.observeServerTime(instantAt(20, 0))
        time.advance(Duration.ofMinutes(10))
        val fresh = time.clock.observeServerTime(instantAt(20, 10))
        assertNull(fresh.anomaly)
        val trustedBefore = time.clock.tick().instant

        // Bir gün geride bir Date: eski kodda bu "saat ileri alınmış" sanılıp ~24 sa geri kısardı.
        val stale = time.clock.observeServerTime(instantAt(20, 10).minus(Duration.ofDays(1)))
        assertTrue(stale.stale)
        assertNull(stale.anomaly)
        assertEquals(Duration.ZERO, stale.correctedBy)
        assertEquals(trustedBefore, stale.trusted)
        assertEquals(trustedBefore, time.clock.tick().instant)
        assertFalse(stale.dayChanged)
    }

    @Test
    fun `bayat Date dogrulanmis gunu geri almaz`() {
        val time = FakeTime(monday(20, 0))
        time.clock.observeServerTime(instantAt(20, 0))
        // Ertesi gün doğrulaması (salı 09:00).
        time.advance(Duration.ofHours(13))
        val nextDay = time.clock.observeServerTime(instantAt(20, 0).plus(Duration.ofHours(13)))
        assertTrue(nextDay.dayChanged)

        // Bayat Date (bir gün önce, pazartesi): gün ve doğrulama değişmemeli.
        val stale = time.clock.observeServerTime(instantAt(20, 0).minus(Duration.ofHours(2)))
        assertTrue(stale.stale)
        assertEquals(nextDay.validatedDay, stale.validatedDay)
        assertFalse(stale.dayChanged)
        assertEquals(nextDay.validatedDay, time.clock.tick().validatedDay)
    }

    @Test
    fun `tolerans icindeki kucuk geri sapma bayat sayilmaz`() {
        val time = FakeTime(monday(20, 0))
        time.clock.observeServerTime(instantAt(20, 0))
        // Ağ sırası karışması: 1 sn geride ama tolerans (2 sn) içinde → kabul edilir.
        val slightlyBack = time.clock.observeServerTime(instantAt(20, 0).minusSeconds(1))
        assertFalse(slightlyBack.stale)
        assertNull(slightlyBack.anomaly)
        assertEquals(instantAt(20, 0).minusSeconds(1), slightlyBack.trusted)
    }

    @Test
    fun `bayat gozlemden sonra yeni sunucu zamani kabul edilir`() {
        val time = FakeTime(monday(20, 0))
        time.clock.observeServerTime(instantAt(20, 0))
        time.advance(Duration.ofMinutes(5))
        // Bayat: yok sayılır, taban değişmez.
        assertTrue(time.clock.observeServerTime(instantAt(20, 0).minus(Duration.ofHours(24))).stale)
        // Taze: kabul edilir.
        val fresh = time.clock.observeServerTime(instantAt(20, 5))
        assertFalse(fresh.stale)
        assertNull(fresh.anomaly)
        assertEquals(instantAt(20, 5), time.clock.tick().instant)
    }

    @Test
    fun `surec yeniden baslarken monoton taban korunur - ilk yanit bayat olsa da yok sayilir`() {
        val floor = instantAt(20, 10)
        val time = FakeTime(monday(20, 10))
        val restored = TrustedClock.fromAnchor(
            anchor = time.clock.anchor(),
            zone = TEST_ZONE,
            wallNow = { time.wall },
            elapsedNow = { time.elapsed },
            bootNow = { time.bootCount },
            baselineDay = monday(20, 0).toLocalDate(),
            lastValidatedAt = floor,
            lastServerSeen = floor,
        )
        val stale = restored.observeServerTime(floor.minus(Duration.ofDays(1)))
        assertTrue(stale.stale)
        val accepted = restored.observeServerTime(floor.plusSeconds(30))
        assertFalse(accepted.stale)
        assertEquals(floor.plusSeconds(30), accepted.trusted)
    }
}
