package dev.eytb

import dev.eytb.auth.AttemptState
import dev.eytb.auth.ParentPinStore
import dev.eytb.auth.PinChangeResult
import dev.eytb.auth.PinHasher
import dev.eytb.auth.PinRecord
import dev.eytb.auth.PinRule
import dev.eytb.policy.TrustedClock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **PIN değiştirme**, oturum üzerinden (ticket 41) — emülatörsüz.
 *
 * `:auth` kuralları kendi testinde; buradaki iddialar **oturumun** sözleşmesi: değişimden
 * sonra ebeveyn modu kapanır ve deneme merdiveni yeni PIN'e sıfırlanır. `:app`'in JVM
 * testinde `ParentStore` kurulamaz (Context ister), bu yüzden depo `:auth` arayüzünden
 * taklit ediliyor — üretimde aynı arayüzü `ParentStore` uyguluyor.
 */
class PinChangeSessionTest {

    private val now = Instant.parse("2026-12-14T04:10:00Z")

    private class FakeStore(
        record: PinRecord,
        var state: AttemptState = AttemptState(),
    ) : ParentPinStore {

        var record: PinRecord? = record

        override fun pinRecord(): PinRecord? = record

        override fun savePin(record: PinRecord) {
            this.record = record
        }

        override fun load(): AttemptState = state

        override fun save(state: AttemptState) {
            this.state = state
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
    fun `degisimden sonra deneme merdiveni sifirlanir`() = runBlocking {
        val store = FakeStore(PinHasher.create(OLD.toCharArray()), AttemptState(failedCount = 3))
        val session = session(store)

        assertEquals(AttemptResult.Unlocked, session.attempt(OLD, now))
        assertEquals(
            PinChangeResult.Changed,
            session.changePin(OLD, NEW, NEW, now),
        )
        // Yeni PIN eski PIN'in üç hatasını **miras almaz**.
        assertEquals(AttemptState(), store.load())
        assertTrue(PinHasher.verify(NEW.toCharArray(), store.record!!))
    }

    @Test
    fun `degisimden sonra ebeveyn oturumu kapanir`() = runBlocking {
        val store = FakeStore(PinHasher.create(OLD.toCharArray()))
        val session = session(store)

        assertEquals(AttemptResult.Unlocked, session.attempt(OLD, now))
        assertTrue(session.unlocked)

        assertEquals(PinChangeResult.Changed, session.changePin(OLD, NEW, NEW, now))

        // PIN'i az önce girmiş olmak ebeveyn modunu açık bırakmıyor: `RelockPolicy` bu
        // andan sonra normal işliyor.
        assertFalse(session.unlocked)
    }

    @Test
    fun `eski pin yanlissa degismez ve sayac artar`() = runBlocking {
        val store = FakeStore(PinHasher.create(OLD.toCharArray()))
        val session = session(store)

        val result = session.changePin(WRONG, NEW, NEW, now)

        assertEquals(PinChangeResult.WrongCurrent(failedCount = 1, cooldown = Duration.ZERO), result)
        assertEquals(1, store.load().failedCount)
        assertTrue(PinHasher.verify(OLD.toCharArray(), store.record!!))
        // Yanlış deneme kimseyi içeri almaz.
        assertFalse(session.unlocked)
    }

    @Test
    fun `degistirme cagiran is parcacigini kilitlemez`() = runBlocking {
        val store = FakeStore(PinHasher.create(OLD.toCharArray()))
        val session = session(store)

        var ticked = false
        val ticker = launch { ticked = true }
        val result = session.changePin(OLD, NEW, NEW, now)

        assertEquals(PinChangeResult.Changed, result)
        assertTrue(
            ticked,
            "PBKDF2 sırasında çağıran iş parçacığı serbest kalmalı: changePin askıya alınmalı",
        )
        ticker.join()
    }

    @Test
    fun `degisim mesajlari adimi soyler`() {
        assertNull(pinChangeMessage(PinChangeResult.Changed))
        assertEquals(
            "Bu PIN zayıf: aynı rakam tekrar ediyor (111111 gibi).",
            pinChangeMessage(PinChangeResult.Weak(PinRule.REPEATED)),
        )
        assertEquals(
            "Yeni PIN'ler uyuşmuyor.",
            pinChangeMessage(PinChangeResult.Mismatch),
        )
        assertEquals(
            "Mevcut PIN yanlış.",
            pinChangeMessage(PinChangeResult.WrongCurrent(failedCount = 1, cooldown = Duration.ZERO)),
        )
    }

    private companion object {
        const val OLD = "407281"
        const val NEW = "928365"
        const val WRONG = "111112"
    }
}
