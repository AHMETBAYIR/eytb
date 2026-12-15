package dev.eytb

import dev.eytb.index.backfill.BackfillState
import dev.eytb.index.room.ChannelSweep
import dev.eytb.policy.ChannelId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** >2000 videolu kanal arayüzü metinleri (ticket 28) — saf JVM. */
class IndexSweepTextsTest {

    private fun sweep(
        name: String = "Kanal",
        state: BackfillState = BackfillState.READY,
        indexedCount: Int = 2000,
        target: Int = 2000,
        running: Boolean = false,
    ) = ChannelSweep(
        channel = ChannelId("UC" + "a".repeat(22)),
        name = name,
        state = state,
        indexedCount = indexedCount,
        target = target,
        lastSeenVideoId = null,
        newestVideoId = null,
        sweptPages = 67,
        degraded = false,
        lastSweepAt = 1L,
        error = null,
        running = running,
    )

    @Test
    fun `sinir dolan kanal 2000+ metni ve rozeti tasir`() {
        val bounded = sweep(name = "Uzun Kanal")
        val line = sweepStatusLine(bounded)
        assertTrue(line.contains("2000+ video var"), line)
        assertTrue(line.contains("daha eski videolar aranmaz"), line)
        assertEquals("2000+", sweepTrailingText(bounded))
    }

    @Test
    fun `sinir dolmayan hazir kanal 2000+ demez`() {
        val ok = sweep(indexedCount = 123, target = 2000)
        assertTrue(sweepStatusLine(ok).contains("hazır · 123 video"))
        assertTrue(!sweepStatusLine(ok).contains("2000+"))
        assertNull(sweepTrailingText(ok))
    }

    @Test
    fun `boundedSummary sinir dolan kanallari sayar ve adlarini yazar`() {
        val a = sweep(name = "Kanal A")
        val b = sweep(name = "Kanal B")
        val normal = sweep(name = "Küçük", indexedCount = 50)
        val summary = boundedSummary(listOf(a, normal, b))!!
        assertTrue(summary.startsWith("2 kanal 2000 video sınırına ulaştı: Kanal A, Kanal B"), summary)
        assertTrue(summary.contains("daha eski olanlar aramada görünmez"))
        assertNull(boundedSummary(listOf(normal)))
        assertNull(boundedSummary(emptyList()))
        assertEquals(listOf(a, b), boundedChannels(listOf(a, normal, b)))
    }

    @Test
    fun `adi bos sınır dolan kanalda ham kimlik degil kanal yazilir`() {
        val summary = boundedSummary(listOf(sweep(name = "")))!!
        assertTrue(summary.contains(": kanal —"), summary)
        assertTrue(!summary.contains("UC"))
    }
}
