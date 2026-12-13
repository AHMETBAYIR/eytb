package dev.eytb.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * Defter iki iş parçacığından kullanılıyor: icra/oynatma yazar, kapı ve arayüz okur.
 * Senkronizasyon olmadan `HashMap` eşzamanlı erişimde kayıt kaybeder ve bütçe sessizce
 * kayar — bu bir güvenlik sınırı olduğu için test edilir.
 */
class BudgetLedgerConcurrencyTest {

    @Test
    fun `es zamanli yazmalar kaybolmaz`() {
        val ledger = BudgetLedger()
        val cycle = BudgetKey(ProfileId.DEFAULT, Instant.parse("2026-12-14T20:00:00Z"))

        val threads = 4
        val perThread = 500
        val workers = (1..threads).map {
            Thread {
                repeat(perThread) { ledger.record(cycle, Minutes(1)) }
            }
        }
        workers.forEach { it.start() }
        workers.forEach { it.join() }

        assertEquals(
            Minutes((threads * perThread).toLong()),
            ledger.consumedIn(cycle),
            "eş zamanlı yazmalarda tüketim kayboldu",
        )
    }

    @Test
    fun `okuma ve yazma ayni anda guvenli`() {
        val ledger = BudgetLedger()
        val cycle = BudgetKey(ProfileId.DEFAULT, Instant.parse("2026-12-14T20:00:00Z"))
        val errors = java.util.concurrent.atomic.AtomicInteger(0)

        val writer = Thread { repeat(2000) { ledger.record(cycle, Minutes(1)) } }
        val reader = Thread {
            repeat(2000) {
                runCatching { ledger.remaining(Minutes(10_000), cycle) }
                    .onFailure { errors.incrementAndGet() }
            }
        }
        writer.start(); reader.start()
        writer.join(); reader.join()

        assertEquals(0, errors.get(), "eş zamanlı okuma hata verdi")
        assertEquals(Minutes(2000), ledger.consumedIn(cycle))
    }
}
