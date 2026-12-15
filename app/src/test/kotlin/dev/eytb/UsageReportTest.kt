package dev.eytb

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Kullanım karnesi kuralı (#26) — saf JVM. */
class UsageReportTest {

    private val names = mapOf("c1" to "Kanal Bir", "c2" to "Kanal İki", "c3" to "Kanal Üç")

    @Test
    fun `ayni kanal birden cok dongude toplanir ve azalan siralamanir`() {
        val rows = listOf(
            UsageRow(1L, "c1", 10),
            UsageRow(2L, "c2", 30),
            UsageRow(3L, "c1", 15), // c1 toplam 25
            UsageRow(4L, "c3", 5),
        )
        val report = buildUsageReport(rows, nameOf = { names[it] ?: "" })
        assertEquals(listOf("Kanal İki" to 30L, "Kanal Bir" to 25L, "Kanal Üç" to 5L), report.map { it.name to it.minutes })
        assertEquals(1f, report[0].fraction, 0.0001f, "en yüksek kanal 1.0")
        assertEquals(25f / 30f, report[1].fraction, 0.0001f)
        assertEquals(5f / 30f, report[2].fraction, 0.0001f)
    }

    @Test
    fun `en fazla maxRows satir alinir, sifir ve negatif yok sayilir`() {
        val rows = listOf(
            UsageRow(1L, "c1", 10),
            UsageRow(2L, "c2", 20),
            UsageRow(3L, "c3", 30),
            UsageRow(4L, "c1", 0),
            UsageRow(5L, "c2", -5),
        )
        val report = buildUsageReport(rows, { names[it] ?: "" }, maxRows = 2)
        assertEquals(listOf("Kanal Üç", "Kanal İki"), report.map { it.name })
        assertEquals(60L, usageTotalMinutes(rows), "negatif/0 toplamı etkilemez (10+20+30=60)")
    }

    @Test
    fun `adi bilinmeyen kanalda ham kimlik degil kanal yazilir`() {
        val report = buildUsageReport(listOf(UsageRow(1L, "UCgizli", 4)), { "" })
        assertEquals("kanal", report.single().name)
        assertTrue(buildUsageReport(emptyList(), { "" }).isEmpty())
    }
}
