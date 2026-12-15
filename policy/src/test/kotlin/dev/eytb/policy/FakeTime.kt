package dev.eytb.policy

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

val TEST_ZONE: ZoneId = ZoneId.of("Europe/Istanbul")

/** 2026-12-14 Pazartesi. */
fun monday(hour: Int, minute: Int): LocalDateTime =
    LocalDateTime.of(2026, 12, 14, hour, minute)

/**
 * Sahte zaman kaynağı: duvar saatini, monotonik sayacı (`elapsedRealtime`) ve boot
 * sayacını ayrı ayrı oynatabiliriz, böylece "çocuk saati ileri aldı" ve "cihaz yeniden
 * başladı" senaryoları gerçekten taklit edilebilir.
 */
class FakeTime(start: LocalDateTime = monday(20, 30)) {

    var wall: Instant = start.atZone(TEST_ZONE).toInstant()
    var elapsed: Duration = Duration.ZERO
    var bootCount: Int = 7

    val clock: TrustedClock = TrustedClock.fresh(
        zone = TEST_ZONE,
        wallNow = { wall },
        elapsedNow = { elapsed },
        bootNow = { bootCount },
    )

    /** Duvar saati ve sayaç birlikte ilerler: normal akış. */
    fun advance(duration: Duration) {
        wall = wall.plus(duration)
        elapsed = elapsed.plus(duration)
    }

    /** Yalnızca duvar saati oynar: kullanıcı sistem saatini değiştirdi. */
    fun moveWallOnly(duration: Duration) {
        wall = wall.plus(duration)
    }

    /** Cihaz yeniden başladı: sayaç sıfırlanır, duvar saati ilerlemiş olabilir. */
    fun reboot(wallAdvancedBy: Duration = Duration.ZERO) {
        wall = wall.plus(wallAdvancedBy)
        elapsed = Duration.ZERO
        bootCount += 1
    }

    /**
     * Saati ilerletir ve **çevrimiçi** cihaz gibi sunucu zamanını gözlemler: mevcut
     * testlerin "ertesi gün yeni döngü" senaryosu doğrulanmış zamanla koşar. Çevrimdışı
     * gün dönümü testleri `advance`/`reboot` kullanır (ticket 79).
     */
    fun goTo(local: LocalDateTime) {
        val target = local.atZone(TEST_ZONE).toInstant()
        advance(Duration.between(wall, target))
        clock.observeServerTime(target)
    }

    fun localNow(): LocalDateTime = wall.atZone(TEST_ZONE).toLocalDateTime()
}
