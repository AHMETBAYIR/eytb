package dev.eytb

import dev.eytb.auth.AttemptLimiter
import dev.eytb.auth.AttemptState
import dev.eytb.auth.ParentPinStore
import dev.eytb.auth.PinHasher
import dev.eytb.auth.PinRecord
import dev.eytb.policy.TrustedClock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **PIN doğrulaması ana iş parçacığını kilitlemez** (denetim #26 / ADR-0004: PBKDF2 12 maliyet).
 *
 * Ölçü davranış düzeyinde: `runBlocking`'in tek iş parçacığında `attempt` çağrısı sırasında
 * bekleyen coroutine çalışabiliyorsa KDF çağıran iş parçacığından ayrılmıştır. Aynı test
 * merdivenin async yolda da birebir aynı kaldığını (sayaç, 6. hatada 30 sn, kilitliyken
 * KDF yok, doğru PIN sayacı sıfırlar) doğrular.
 */
class ParentSessionAsyncTest {

    private val now = Instant.parse("2026-12-14T04:10:00Z")

    private class FakeStore(
        record: PinRecord,
        var state: AttemptState = AttemptState(),
    ) : ParentPinStore {

        var record: PinRecord? = record
        var saves = 0

        override fun pinRecord(): PinRecord? = record

        override fun savePin(record: PinRecord) {
            this.record = record
            saves++
        }

        override fun load(): AttemptState = state

        override fun save(state: AttemptState) {
            this.state = state
            saves++
        }
    }

    private fun session(store: FakeStore): ParentSession {
        val clock = TrustedClock.fresh(
            zone = ZoneId.of("UTC"),
            wallNow = { now },
            elapsedNow = { Duration.ZERO },
            bootNow = { 0 },
        )
        return ParentSession(store, clock)
    }

    @Test
    fun `dogrulama cagiran is parcacigini kilitlemez`() = runBlocking {
        val store = FakeStore(PinHasher.create(OLD.toCharArray()))
        val session = session(store)

        var ticked = false
        val ticker = launch { ticked = true }
        val result = session.attempt(OLD, now)

        assertEquals(AttemptResult.Unlocked, result)
        assertTrue(
            ticked,
            "PBKDF2 sırasında çağıran iş parçacığı serbest kalmalı: attempt askıya alınmalı",
        )
        ticker.join()
    }

    @Test
    fun `deneme merdiveni async yolda da ayni sinirda kilitler`() = runBlocking {
        val store = FakeStore(PinHasher.create(OLD.toCharArray()))
        val session = session(store)

        // İlk beş hata cezasız: her biri sayılır, kilit yok.
        for (i in 1..AttemptLimiter.FREE_ATTEMPTS) {
            assertEquals(AttemptResult.Wrong(i, Duration.ZERO), session.attempt(WRONG, now))
        }
        // Altıncı hata 30 sn kilit açar; sayı ve süre `attempt`'in dönüşüyle uyumlu.
        assertEquals(
            AttemptResult.Wrong(AttemptLimiter.FREE_ATTEMPTS + 1, Duration.ofSeconds(30)),
            session.attempt(WRONG, now),
        )
        assertEquals(now.plusSeconds(30), store.load().lockedUntil)

        // Kilitliyken doğru PIN bile KDF'ye gitmez ve sayacı yazmaz.
        val savesBefore = store.saves
        assertEquals(
            AttemptResult.Cooling(Duration.ofSeconds(30)),
            session.attempt(OLD, now),
        )
        assertEquals(savesBefore, store.saves, "kilitliyken sayaç yazılmaz")
        assertFalse(session.unlocked)

        // Bekleme bitince doğru PIN açar ve merdiveni sıfırlar.
        val sonra = now.plusSeconds(31)
        assertEquals(AttemptResult.Unlocked, session.attempt(OLD, sonra))
        assertTrue(session.unlocked)
        assertEquals(AttemptState(), store.load(), "başarılı giriş sayacı sıfırlar")
    }

    private companion object {
        const val OLD = "407281"
        const val WRONG = "111112"
    }
}
