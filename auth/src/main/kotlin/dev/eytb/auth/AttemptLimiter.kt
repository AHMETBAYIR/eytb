package dev.eytb.auth

import java.time.Duration
import java.time.Instant

/** Kalıcı deneme durumu. Süreç ölürse bu değerlerden devam edilir. */
data class AttemptState(
    val failedCount: Int = 0,
    val lockedUntil: Instant? = null,
)

/** Deneme durumunun kalıcılığı — `:app` uygular (`commit()` ile, async değil). */
interface AttemptStore {
    fun load(): AttemptState
    fun save(state: AttemptState)
}

/** Kapının o anki hükmü. */
sealed interface AttemptGate {
    /** Deneme yapılabilir. */
    data class Open(val failedCount: Int) : AttemptGate

    /** Kilitli; KDF hiç çalıştırılmaz. */
    data class Locked(val until: Instant, val remaining: Duration) : AttemptGate
}

/**
 * PIN deneme merdiveni.
 *
 * Varsayılanlar bilinçli: ilk beş hata cezasız (yazarken parmak kayması olur), sonrasında
 * artan bekleme. Sayaç **doğrulamadan önce** artırılıp kaydedilir; aksi hâlde süreç
 * öldürülerek ücretsiz deneme kazanılır ("increment-then-refund").
 *
 * Saat dışarıdan verilir; çağıran `TrustedClock`'un güvenilir anını geçirir.
 */
class AttemptLimiter(private val store: AttemptStore) {

    fun gate(now: Instant): AttemptGate {
        val state = store.load()
        val until = state.lockedUntil

        return if (until != null && now.isBefore(until)) {
            AttemptGate.Locked(until, Duration.between(now, until))
        } else {
            AttemptGate.Open(state.failedCount)
        }
    }

    /** Başarısız denemeyi kaydeder ve yeni bekleme süresini uygular. */
    fun recordFailure(now: Instant): AttemptState {
        val state = store.load()
        val failedCount = state.failedCount + 1
        val penalty = penaltyFor(failedCount)

        val next = AttemptState(
            failedCount = failedCount,
            lockedUntil = if (penalty.isZero) null else now.plus(penalty),
        )
        store.save(next)
        return next
    }

    /** Doğru PIN: sayaç ve bekleme sıfırlanır. */
    fun reset() {
        store.save(AttemptState())
    }

    companion object {
        /** İlk bu kadar hata cezasız. */
        const val FREE_ATTEMPTS = 5

        /** Altıncı hatadan itibaren bekleme merdiveni. */
        private val LADDER: List<Duration> = listOf(
            Duration.ofSeconds(30),
            Duration.ofMinutes(1),
            Duration.ofMinutes(2),
            Duration.ofMinutes(5),
            Duration.ofMinutes(10),
            Duration.ofMinutes(30),
        )

        /** `failedCount` hatadan sonra uygulanacak bekleme. */
        fun penaltyFor(failedCount: Int): Duration {
            if (failedCount <= FREE_ATTEMPTS) return Duration.ZERO
            val index = (failedCount - FREE_ATTEMPTS - 1).coerceAtMost(LADDER.lastIndex)
            return LADDER[index]
        }
    }
}
