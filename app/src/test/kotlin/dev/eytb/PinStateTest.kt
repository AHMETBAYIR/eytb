package dev.eytb

import dev.eytb.auth.PinHasher
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **PIN fail-closed** (parite #14) — emülatörsüz.
 *
 * `ParentStore` Context istediği için JVM testinde kurulamıyor; kural [decidePinState]'te
 * saf fonksiyon olarak duruyor ve üretim yolu (`ParentStore.pinState`) yalnız onu çağırıyor.
 *
 * Ölçülen hata buydu: `setup_done` bayrağı false/bozukken kayıt **okunabiliyor olsa bile**
 * "kurulum yapılmamış" deniyordu — yani bozuk bir bayrak uygulamayı PIN'siz bırakıyor,
 * çocuk ilk kurulum ekranından kendi PIN'ini yazıp ebeveyn moduna yürüyordu.
 */
class PinStateTest {

    private val pin = "481516"
    private val record = PinHasher.create(pin.toCharArray())

    @Test
    fun `kayit okunabiliyorsa needs setup donmez`() {
        val serialized = record.serialize()

        // Asıl senaryo: bayrak düştü (ya da hiç yazılmadı) ama kayıt duruyor.
        val fromFlagOff = decidePinState(setupDone = false, serialized = serialized)
        assertTrue(
            fromFlagOff is PinState.Ready,
            "okunabilir kayıt = PIN var; bayrak 'kurulmadı' dese bile sonuç ${fromFlagOff::class.simpleName} olmamalı",
        )
        assertEquals(serialized, (fromFlagOff as PinState.Ready).record.serialize(), "kayıt birebir okunmalı")

        // Sağlıklı durum da aynı cevabı verir: tek gerçek kayıt.
        val healthy = decidePinState(setupDone = true, serialized = serialized)
        assertTrue(healthy is PinState.Ready)

        // Ve okunan kayıt gerçekten doğrulanabilmeli: burada kilit **açılabilir** olmalı,
        // yoksa ebeveyn kendi PIN'ini kullanamaz (fail-closed'ın tersi bir hata olurdu).
        assertTrue(
            PinHasher.verify(pin.toCharArray(), (fromFlagOff as PinState.Ready).record),
            "okunan kayıt doğrulanabilmeli",
        )
    }

    @Test
    fun `kayit yoksa needs setup doner`() {
        // Ne kayıt ne bayrak: gerçekten ilk çalıştırma. Sıfırlama bu hâle döner
        // (`ParentStore.wipeForGood` → `prefs.clear()`).
        assertEquals(PinState.NeedsSetup, decidePinState(setupDone = false, serialized = null))

        // Ama bayrak "kurdum" diyorsa kurulum yapılmıştır: kaydı yoksa kilitli kalınır.
        assertEquals(
            PinState.Broken,
            decidePinState(setupDone = true, serialized = null),
            "kaydı olmayan bir kurulum NeedsSetup değil Broken: doğrulanacak PIN yok",
        )

        // Kayıt **var ama çözülemiyor** (bozuk metin) her koşulda kilitli — ADR-0004.
        assertEquals(PinState.Broken, decidePinState(setupDone = true, serialized = "bozuk"))
        assertEquals(
            PinState.Broken,
            decidePinState(setupDone = false, serialized = "bozuk"),
            "bozuk kayıt bayrak yüzünden 'kurulmamış' sayılmamalı",
        )
    }
}
