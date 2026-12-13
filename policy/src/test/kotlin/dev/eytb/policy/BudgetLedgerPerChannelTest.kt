package dev.eytb.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * Kanal başına kullanım: veliye "bugün ne kadar, hangi kanaldan" sorusunu cevaplar.
 * Toplam ile kanal dağılımı arasındaki fark bilinçlidir (kanal bilinmeyen süre).
 */
class BudgetLedgerPerChannelTest {

    private val cycle = BudgetKey(ProfileId.DEFAULT, Instant.parse("2026-12-14T07:00:00Z"))
    private val jawed = ChannelId("UC4QobU6STFB0P71PMvOGN5A")
    private val diger = ChannelId("UCsXVk37bltHxD1rDPwtNM8Q")

    @Test
    fun `kanal basina sure ayri sayilir`() {
        val ledger = BudgetLedger()

        ledger.record(cycle, Minutes(10), jawed)
        ledger.record(cycle, Minutes(5), diger)
        ledger.record(cycle, Minutes(3), jawed)

        assertEquals(Minutes(18), ledger.consumedIn(cycle))
        assertEquals(Minutes(13), ledger.consumedIn(cycle, jawed))
        assertEquals(Minutes(5), ledger.consumedIn(cycle, diger))
    }

    @Test
    fun `kanal bilinmeyen sure toplama yazilir kanala yazilmaz`() {
        val ledger = BudgetLedger()

        ledger.record(cycle, Minutes(4))                 // feed'de gezinme
        ledger.record(cycle, Minutes(6), jawed)

        assertEquals(Minutes(10), ledger.consumedIn(cycle))
        assertEquals(Minutes(6), ledger.consumedIn(cycle, jawed))
        // Aradaki 4 dakika kanal bilinmeyen süre: toplamda var, dağılımda yok.
        assertEquals(mapOf(jawed to Minutes(6)), ledger.perChannel(cycle))
    }

    @Test
    fun `kanal toplamlari genel toplami asmaz`() {
        val ledger = BudgetLedger()

        ledger.record(cycle, Minutes(7))
        ledger.record(cycle, Minutes(3), jawed)
        ledger.record(cycle, Minutes(2), diger)

        val toplamKanal = ledger.perChannel(cycle).values.fold(Minutes.ZERO) { a, b -> a + b }

        assertEquals(Minutes(5), toplamKanal)
        assertTrue(toplamKanal <= ledger.consumedIn(cycle))
    }

    @Test
    fun `dongu degisince kanal dagilimi sifirlanir`() {
        val next = BudgetKey(ProfileId.DEFAULT, Instant.parse("2026-12-15T07:00:00Z"))
        val ledger = BudgetLedger()

        ledger.record(cycle, Minutes(9), jawed)
        ledger.record(next, Minutes(2), jawed)

        assertEquals(Minutes(9), ledger.consumedIn(cycle, jawed))
        assertEquals(Minutes(2), ledger.consumedIn(next, jawed))
        assertEquals(Minutes(2), ledger.consumedIn(next))
    }

    @Test
    fun `bos kayit sayaci degistirmez`() {
        val ledger = BudgetLedger()

        ledger.record(cycle, Minutes.ZERO, jawed)

        assertEquals(Minutes.ZERO, ledger.consumedIn(cycle))
        assertEquals(emptyMap<ChannelId, Minutes>(), ledger.perChannel(cycle))
    }

    @Test
    fun `kalan sure toplamdan hesaplanir`() {
        val ledger = BudgetLedger()
        ledger.record(cycle, Minutes(4))
        ledger.record(cycle, Minutes(6), jawed)

        assertEquals(Minutes(0), ledger.remaining(Minutes(10), cycle))
    }
}
