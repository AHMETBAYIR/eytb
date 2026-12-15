package dev.eytb

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Sıfırlama sırası ve geç yazma kapısı** — recording fake'lerle, emülatörsüz.
 *
 * Denetim bulgusu: sıfırlama sonrası süreç 1,2 sn daha yaşıyor; bu pencerede geç gelen
 * bir flush (süpervizörün `flushNow()`'ı ya da oynatma servisinin duruş yazması) kapanmış
 * `SQLiteOpenHelper`'ı yeniden açıp silinmiş dosyayı boş şemayla geri yaratabiliyordu.
 * Buradaki fake defter silindikten sonra yazılırsa **patlar**; kapı bunu engeller.
 */
class ResetSequenceTest {

    /** Kayıt tutan sahte defter: silindikten sonra yazma gelirse `check` patlar. */
    private class FakeJournal(private val gate: ResetGate) {
        var fileExists = true
        var wiped = false
        var writes = 0

        fun write(value: String) {
            gate.guard {
                check(!wiped) { "silinmiş deftere geç yazma: $value" }
                writes++
                fileExists = true
            }
        }

        fun wipe(): Boolean {
            wiped = true
            fileExists = false
            return true
        }
    }

    /** Süpervizörün geç flush yolu: kapı kapalıysa deftere hiç dokunmaz. */
    private class FakeFlusher(private val gate: ResetGate, private val journal: FakeJournal) {
        var stopped = false

        fun shutdown() {
            stopped = true
            gate.close()
        }

        fun flushNow(value: String) {
            gate.guard { journal.write(value) }
        }
    }

    @Test
    fun `sifirlama once kapatir durdurur sonra depolari siler`() {
        val gate = ResetGate()
        val journal = FakeJournal(gate)
        val flusher = FakeFlusher(gate, journal)

        // Sıfırlama öncesi yazma normal: defter dosyası var, bir yazma düştü.
        flusher.flushNow("sıfırlama öncesi")
        assertEquals(1, journal.writes)
        assertTrue(journal.fileExists)

        val order = mutableListOf<String>()
        val sequence = ResetSequence(
            gate = gate,
            stopWriters = {
                order += "stop"
                flusher.shutdown()
            },
            wipe = { target ->
                order += "wipe:${target.name}"
                if (target == ResetStore.BUDGET) journal.wipe()
                true
            },
        )

        val outcomes = sequence.run()

        assertEquals(ResetStore.entries.toList(), outcomes.map { it.store }, "depo sırası korunmalı")
        assertTrue(outcomes.all { it.wiped })
        assertTrue(gate.isClosed, "kapı sıfırlamada kapanmalı")
        assertEquals("stop", order.first(), "kapı/durdurma silmeden önce gelmeli")
        assertEquals(
            ResetStore.entries.map { "wipe:${it.name}" },
            order.drop(1),
            "bütün silmeler durdurmadan **sonra** ve plandaki sırayla",
        )

        // Sıfırlama sonrası geç flush: ne patlamalı ne de dosyayı geri yaratmalı.
        flusher.flushNow("geç flush")
        flusher.flushNow("ikinci geç flush")
        assertEquals(1, journal.writes, "kapı kapandıktan sonra deftere yazma düşmemeli")
        assertTrue(journal.wiped)
        assertFalse(journal.fileExists, "silinmiş defter dosyası geç yazmayla geri yaratılmamalı")
    }

    @Test
    fun `kapanis suren yazmayi bekler ve sonrasinda dosya geri yaratilmaz`() {
        val gate = ResetGate()
        val journal = FakeJournal(gate)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val closeReturned = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>(null)

        val writer = Thread({
            try {
                gate.guard {
                    entered.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    journal.write("uçuştaki yazma")
                }
            } catch (t: Throwable) {
                failure.set(t)
            }
        }, "reset-race-writer")
        writer.start()
        assertTrue(entered.await(2, TimeUnit.SECONDS), "yazma kapıya giremedi")

        val closer = Thread({
            gate.close()
            closeReturned.countDown()
        }, "reset-race-closer")
        closer.start()

        // Kapı, süren yazma bitmeden kapanmış sayılmamalı: aksi halde wipe ile yazma
        // yarışır ve dosya silindikten sonra yeniden doğabilir.
        assertFalse(
            closeReturned.await(100, TimeUnit.MILLISECONDS),
            "close() uçuştaki yazmayı beklemeden döndü",
        )
        release.countDown()
        assertTrue(closeReturned.await(2, TimeUnit.SECONDS), "close() yazma bitince dönmeli")
        writer.join(2_000)
        closer.join(2_000)
        assertNull(failure.get(), "uçuştaki yazma patlamamalı: ${failure.get()}")
        assertEquals(1, journal.writes)

        // Kapanış döndükten sonra silme güvenli; geç yazma dosyayı geri yaratmaz.
        journal.wipe()
        gate.guard { journal.write("geç yazma") }
        assertEquals(1, journal.writes)
        assertFalse(journal.fileExists)
    }
}
