package dev.eytb.auth

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class AttemptLimiterTest {

    private val now = Instant.parse("2026-12-14T20:30:00Z")

    /** Kalıcı depoyu taklit eder: süreç ölse bile değerler burada durur. */
    private class FakeStore(var state: AttemptState = AttemptState()) : AttemptStore {
        override fun load(): AttemptState = state
        override fun save(state: AttemptState) {
            this.state = state
        }
    }

    @Test
    fun `ilk bes hatali denemede bekleme yok`() {
        val limiter = AttemptLimiter(FakeStore())

        repeat(AttemptLimiter.FREE_ATTEMPTS) {
            val state = limiter.recordFailure(now)
            assertEquals(null, state.lockedUntil)
        }
    }

    @Test
    fun `altinci hatadan sonra bekleme baslar`() {
        val store = FakeStore()
        val limiter = AttemptLimiter(store)

        repeat(AttemptLimiter.FREE_ATTEMPTS) { limiter.recordFailure(now) }
        val state = limiter.recordFailure(now)

        assertEquals(now.plus(Duration.ofSeconds(30)), state.lockedUntil)
        assertTrue(limiter.gate(now) is AttemptGate.Locked)
    }

    @Test
    fun `bekleme merdiveni artar ve otuz dakikada durur`() {
        val limiter = AttemptLimiter(FakeStore())

        val penalties = (1..12).map { limiter.recordFailure(now).lockedUntil }

        assertEquals(null, penalties[4])                                  // 5. hata
        assertEquals(now.plus(Duration.ofSeconds(30)), penalties[5])      // 6.
        assertEquals(now.plus(Duration.ofMinutes(1)), penalties[6])       // 7.
        assertEquals(now.plus(Duration.ofMinutes(2)), penalties[7])       // 8.
        assertEquals(now.plus(Duration.ofMinutes(5)), penalties[8])       // 9.
        assertEquals(now.plus(Duration.ofMinutes(10)), penalties[9])      // 10.
        assertEquals(now.plus(Duration.ofMinutes(30)), penalties[10])     // 11.
        assertEquals(now.plus(Duration.ofMinutes(30)), penalties[11])     // 12. tavan
    }

    @Test
    fun `bekleme suresi dolunca tekrar denenebilir`() {
        val limiter = AttemptLimiter(FakeStore())
        repeat(AttemptLimiter.FREE_ATTEMPTS + 1) { limiter.recordFailure(now) }

        assertTrue(limiter.gate(now.plus(Duration.ofSeconds(31))) is AttemptGate.Open)
    }

    @Test
    fun `deneme sayaci surec olumunden sonra korunur`() {
        val store = FakeStore()
        val first = AttemptLimiter(store)
        repeat(3) { first.recordFailure(now) }

        // Süreç öldü; yeni limiter aynı depodan okur.
        val revived = AttemptLimiter(store)

        assertEquals(AttemptGate.Open(failedCount = 3), revived.gate(now))
    }

    @Test
    fun `dogru pin sayaci sifirlar`() {
        val store = FakeStore()
        val limiter = AttemptLimiter(store)
        repeat(AttemptLimiter.FREE_ATTEMPTS + 1) { limiter.recordFailure(now) }

        limiter.reset()

        assertEquals(AttemptGate.Open(failedCount = 0), limiter.gate(now))
        assertEquals(AttemptState(), store.state)
    }

    @Test
    fun `kilitliyken gecen sure kalan zamani azaltir`() {
        val limiter = AttemptLimiter(FakeStore())
        repeat(AttemptLimiter.FREE_ATTEMPTS + 1) { limiter.recordFailure(now) }

        val gate = limiter.gate(now.plus(Duration.ofSeconds(10)))

        assertTrue(gate is AttemptGate.Locked)
        assertEquals(Duration.ofSeconds(20), (gate as AttemptGate.Locked).remaining)
    }
}
