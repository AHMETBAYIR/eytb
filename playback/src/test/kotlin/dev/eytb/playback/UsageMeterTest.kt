package dev.eytb.playback

import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Milisaniye → dakika: ne uydurma ne af. Kanal başına ayrı kırpıntı, bu testlerin asıl
 * konusu: tek ortak kırpıntı olsaydı "hangi kanaldan" cevabı flush anına göre değişirdi.
 */
class UsageMeterTest {

    private val jawed = ChannelId("UCjawed0000000000000000")
    private val diger = ChannelId("UCdiger00000000000000000")

    private val recorded = mutableListOf<Pair<Minutes, ChannelId?>>()
    private val meter = UsageMeter { minutes, channel -> recorded += minutes to channel }

    private fun expected(vararg pairs: Pair<Minutes, ChannelId?>): List<Pair<Minutes, ChannelId?>> =
        pairs.toList()

    @Test
    fun `tam dakika olmadan deftere yazilmaz`() {
        meter.recordMillis(59_000L, jawed)

        assertTrue(recorded.isEmpty())
        assertEquals(59_000L, meter.pendingMillis()[jawed])
    }

    @Test
    fun `kirpinti birikir - 15 s lik parcalar kaybolmaz`() {
        repeat(4) { meter.recordMillis(15_000L, jawed) }

        assertEquals(expected(Minutes(1) to jawed), recorded)
        assertEquals(0L, meter.pendingMillis()[jawed] ?: 0L)
    }

    @Test
    fun `kanal basina kirpinti ayridir - dakika uydurulmaz`() {
        // 30 s X + 30 s Y: toplam 1 dk eder ama hiçbir kanal kendi dakikasını doldurmadı.
        meter.recordMillis(30_000L, jawed)
        meter.recordMillis(30_000L, diger)

        assertTrue(recorded.isEmpty(), "yarım dakikalar birleştirilip bir kanala yazılmamalı")
        assertEquals(30_000L, meter.pendingMillis()[jawed])
        assertEquals(30_000L, meter.pendingMillis()[diger])
    }

    @Test
    fun `kanal bilinmeyen sure ayri kovada birikir`() {
        meter.recordMillis(60_000L, null)

        assertEquals(expected(Minutes(1) to null), recorded)
    }

    @Test
    fun `geri yuklenen kirpinti sifirdan baslatmaz`() {
        meter.seedCarry(mapOf(jawed to 45_000L))

        meter.recordMillis(15_000L, jawed)

        assertEquals(expected(Minutes(1) to jawed), recorded, "45 + 15 = 1 dk")
    }

    @Test
    fun `kanal dagilimi ara araliklarda dogru toplanir`() {
        // Bir videodan diğerine geçiş: her kanal kendi dakikalarını alır.
        meter.recordMillis(90_000L, jawed)   // 1 dk + 30 s kırpıntı
        meter.recordMillis(60_000L, diger)   // 1 dk
        meter.recordMillis(30_000L, jawed)   // kırpıntı 60 s → 1 dk daha

        assertEquals(
            expected(Minutes(1) to jawed, Minutes(1) to diger, Minutes(1) to jawed),
            recorded,
        )
        assertEquals(3L, meter.recordedMinutes())
        assertTrue(meter.pendingMillis().isEmpty())
    }

    @Test
    fun `pozitif olmayan girdi yok sayilir`() {
        meter.recordMillis(0L, jawed)
        meter.recordMillis(-5_000L, jawed)

        assertTrue(recorded.isEmpty())
        assertTrue(meter.pendingMillis().isEmpty())
    }
}
