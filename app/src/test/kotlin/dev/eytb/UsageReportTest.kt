package dev.eytb

import java.io.File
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

    @Test
    fun `bos kanal satiri kanalsiz sure raporlanmaz ve nameOf cagrilmaz`() {
        // 2026-12-16 cihaz çökmesi: defterdeki NO_CHANNEL (kanalı bilinmeyen süre) satırı
        // `nameOf("")` → `ChannelId("")` → IllegalArgumentException ("ChannelId boş olamaz").
        // Ebeveyn ekranındaki "Kullanım karnesi" kartı bu satır yüzünden çöküyordu.
        val rows = listOf(
            UsageRow(1L, "", 25),          // kanalsız süre (feed/arka plan vb.)
            UsageRow(1L, "UCkanal", 10),
            UsageRow(2L, "", 5),
        )
        val calls = ArrayList<String>()
        val report = buildUsageReport(
            rows,
            nameOf = { id ->
                calls += id
                require(id.isNotBlank()) { "ChannelId boş olamaz" }
                "Kanal Adı"
            },
        )
        assertEquals(listOf("Kanal Adı" to 10L), report.map { it.name to it.minutes })
        assertEquals(listOf("UCkanal"), calls, "boş kanal için ad çözücü hiç çağrılmamalı")
        assertEquals(1f, report.single().fraction, 0.0001f)
    }

    @Test
    fun `yalniz bos kanal satirlari varsa rapor bos doner`() {
        val report = buildUsageReport(
            listOf(UsageRow(1L, "", 40), UsageRow(2L, "  ", 15)),
            nameOf = { error("boş kanal için çağrılmamalı: '$it'") },
        )
        assertTrue(report.isEmpty())
    }

    @Test
    fun `appcontainer ad cozucu hata verince bos ad verir - ham kimlik karta basilmaz`() {
        // 16 Aralık denetimi: çökme düzeltmesindeki düşüş ham kimliği (`UC…`) basıyordu;
        // kural tek yerde: boş ad → "kanal" (yukarıdaki test).
        val src =
            listOf(File("src/main/kotlin/dev/eytb/AppContainer.kt"), File("app/src/main/kotlin/dev/eytb/AppContainer.kt"))
                .firstOrNull { it.isFile }
                ?.readText()
                ?: error("AppContainer.kt bulunamadı")
        assertTrue(
            """channelLabel(ChannelId(id)) }.getOrElse { "" }""" in src,
            "ad çözücü hata verince düşüş boş ad olmalı; 'kanal' etiketini tek kural yazar",
        )
    }
}
