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
 * Sahte zaman kaynağı: duvar saatini ve monotonik saati ayrı ayrı oynatabiliriz,
 * böylece "çocuk saati ileri aldı" senaryosu gerçekten taklit edilebilir.
 */
class FakeTime(start: LocalDateTime = monday(20, 30)) {

    var wall: Instant = start.atZone(TEST_ZONE).toInstant()
    var monotonic: Duration = Duration.ZERO

    val clock: TrustedClock = TrustedClock(TEST_ZONE, { wall }, { monotonic })

    /** Duvar saati ve monotonik saat birlikte ilerler: normal akış, sıçrama yok. */
    fun advance(duration: Duration) {
        wall = wall.plus(duration)
        monotonic = monotonic.plus(duration)
    }

    /** Yalnızca duvar saati ilerler: kullanıcı sistem saatini oynattı. */
    fun moveWallOnly(duration: Duration) {
        wall = wall.plus(duration)
    }

    fun goTo(local: LocalDateTime) {
        val target = local.atZone(TEST_ZONE).toInstant()
        advance(Duration.between(wall, target))
    }

    fun localNow(): LocalDateTime = wall.atZone(TEST_ZONE).toLocalDateTime()
}
