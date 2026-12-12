package dev.eytb.policy

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** **güvenilir saat**'in yakaladığı sıçrama. */
sealed interface ClockAnomaly {
    /** Duvar saati, monotonik saatten fazla ileri gitmiş. */
    data class ForwardJump(val by: Duration) : ClockAnomaly

    /** Duvar saati, monotonik saatten fazla geri gitmiş. */
    data class BackwardJump(val by: Duration) : ClockAnomaly
}

/**
 * **güvenilir saat** — sistem saatinden bağımsız ilerleyen zaman kaynağı.
 *
 * Duvar saati ile monotonik saat arasındaki fark toleransı aşarsa sıçrama kaydedilir ve
 * güvenilen zaman yalnızca monotonik saat kadar ilerler. Sonuç: saati ileri almak
 * **günlük bütçe**'yi geri vermez; geri almak da bütçeyi geri getirmez.
 *
 * Bu sınıf süreci yönetmez, yalnızca zamanı yorumlar; kalıcılık uygulama katmanının işidir.
 */
class TrustedClock(
    val zone: ZoneId,
    private val wallNow: () -> Instant,
    private val monotonicNow: () -> Duration,
    private val tolerance: Duration = Duration.ofSeconds(2),
) {

    /** Bir okuma: güvenilen an, yerel karşılığı ve şüpheli bir sıçrama varsa o. */
    data class Tick(
        val instant: Instant,
        val local: LocalDateTime,
        val suspicious: ClockAnomaly?,
    )

    private var trusted: Instant = wallNow()
    private var lastWall: Instant = trusted
    private var lastMonotonic: Duration = monotonicNow()

    fun tick(): Tick {
        val wall = wallNow()
        val monotonic = monotonicNow()

        val deltaWall = Duration.between(lastWall, wall)
        val deltaMonotonic = monotonic.minus(lastMonotonic)

        val anomaly: ClockAnomaly? = when {
            deltaWall > deltaMonotonic.plus(tolerance) ->
                ClockAnomaly.ForwardJump(deltaWall.minus(deltaMonotonic))

            deltaWall < deltaMonotonic.minus(tolerance) ->
                ClockAnomaly.BackwardJump(deltaMonotonic.minus(deltaWall))

            else -> null
        }

        trusted = trusted.plus(if (anomaly == null) deltaWall else deltaMonotonic)
        lastWall = wall
        lastMonotonic = monotonic

        return Tick(
            instant = trusted,
            local = trusted.atZone(zone).toLocalDateTime(),
            suspicious = anomaly,
        )
    }

    companion object {
        fun system(zone: ZoneId = ZoneId.systemDefault()): TrustedClock =
            TrustedClock(
                zone = zone,
                wallNow = { Instant.now() },
                monotonicNow = { Duration.ofNanos(System.nanoTime()) },
            )
    }
}
