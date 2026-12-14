package dev.eytb.auth

import java.time.Duration
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **PIN değiştirme** kuralları — Android'siz (ticket 41).
 *
 * Dört iddia burada: zayıf PIN reddi (kurulum ve değiştirme **aynı** kuraldan), yanlış mevcut
 * PIN'de kaydın değişmemesi + sayacın artması, başarıda merdivenin sıfırlanması ve kilitliyken
 * değiştirmenin kapalı olması.
 */
class PinChangeTest {

    private val now = Instant.parse("2026-12-14T04:10:00Z")

    /** Kalıcı depoyu taklit eder: kayıt ve merdiven süreç ölse de burada durur. */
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

    private fun storeFor(pin: String = OLD) = FakeStore(PinHasher.create(pin.toCharArray()))

    private fun change(store: FakeStore) = PinChange(store, AttemptLimiter(store))

    @Test
    fun `zayif pin reddedilir`() {
        // **İki giriş yolu, tek kural**: kurulum (`PinSetup`) ve değiştirme (`PinChange`)
        // ikisi de `PinRules`'tan geçiyor. Kural iki kopya olsaydı bu test onları ayrı ayrı
        // yeşile boyardı; burada aynı cevabı verdiklerini iddia ediyor.
        assertEquals(PinSetupResult.Weak(PinRule.REPEATED), PinSetup.create("111111".toCharArray()))
        assertEquals(PinSetupResult.Weak(PinRule.SEQUENCE), PinSetup.create("123456".toCharArray()))
        assertEquals(PinSetupResult.Weak(PinRule.SEQUENCE), PinSetup.create("654321".toCharArray()))
        assertEquals(PinSetupResult.Weak(PinRule.NOT_SIX_DIGITS), PinSetup.create("40728".toCharArray()))
        assertTrue(PinSetup.create(NEW.toCharArray()) is PinSetupResult.Saved)

        val store = storeFor()
        val changer = change(store)

        assertEquals(
            PinChangeResult.Weak(PinRule.REPEATED),
            changer.change(OLD.toCharArray(), "111111".toCharArray(), "111111".toCharArray(), now),
        )
        assertEquals(
            PinChangeResult.Weak(PinRule.SEQUENCE),
            changer.change(OLD.toCharArray(), "123456".toCharArray(), "123456".toCharArray(), now),
        )
        // Reddedilen PIN **kaydedilmedi**: kayıt hâlâ eski PIN'in kaydı.
        assertTrue(PinHasher.verify(OLD.toCharArray(), store.record!!))
    }

    @Test
    fun `eski pin yanlissa degismez ve sayac artar`() {
        val store = storeFor()
        val changer = change(store)

        val result = changer.change("111112".toCharArray(), NEW.toCharArray(), NEW.toCharArray(), now)

        assertEquals(PinChangeResult.WrongCurrent(failedCount = 1, cooldown = Duration.ZERO), result)
        // Sayaç **arttı** ve kayıt **değişmedi**.
        assertEquals(1, store.load().failedCount)
        assertTrue(PinHasher.verify(OLD.toCharArray(), store.record!!))
    }

    @Test
    fun `degisimden sonra deneme merdiveni sifirlanir`() {
        // Eski PIN'in hataları burada duruyor: yeni PIN onları miras almamalı.
        val store = storeFor()
        store.state = AttemptState(failedCount = 3)

        val result = change(store).change(OLD.toCharArray(), NEW.toCharArray(), NEW.toCharArray(), now)

        assertEquals(PinChangeResult.Changed, result)
        assertEquals(AttemptState(), store.load())
        assertTrue(PinHasher.verify(NEW.toCharArray(), store.record!!))
    }

    @Test
    fun `kilitliyken degistirme kapali`() {
        val store = storeFor()
        val lockedUntil = now.plus(Duration.ofMinutes(10))
        store.state = AttemptState(failedCount = 6, lockedUntil = lockedUntil)

        val result = change(store).change(OLD.toCharArray(), NEW.toCharArray(), NEW.toCharArray(), now)

        assertEquals(PinChangeResult.Locked(Duration.ofMinutes(10)), result)
        // Kilitli kapı hiç açılmadı: kayıt ve sayaç dokunulmadı.
        assertTrue(PinHasher.verify(OLD.toCharArray(), store.record!!))
        assertEquals(AttemptState(failedCount = 6, lockedUntil = lockedUntil), store.load())
    }

    @Test
    fun `yeni pin iki kez ayni degilse degismez`() {
        val store = storeFor()

        val result = change(store).change(OLD.toCharArray(), NEW.toCharArray(), "928366".toCharArray(), now)

        assertEquals(PinChangeResult.Mismatch, result)
        assertTrue(PinHasher.verify(OLD.toCharArray(), store.record!!))
    }

    private companion object {
        const val OLD = "407281"
        const val NEW = "928365"
    }
}
