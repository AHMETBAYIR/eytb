package dev.eytb

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Kurulum sihirbazı adımları (#27) — saf JVM. */
class SetupChecklistTest {

    @Test
    fun `bos profil 1 bolu 4 ile baslar - yalniz PIN tamam`() {
        val steps = setupSteps(channelCount = 0, budgetMinutes = null, windowConfigured = false)
        assertEquals(4, steps.size)
        assertEquals(1, setupDoneCount(steps))
        assertEquals("Kurulum 1/4", setupProgressLabel(steps))
        assertFalse(setupComplete(steps))
        val pending = steps.filter { !it.done }
        assertEquals(listOf("Kanal ekle", "Günlük süre", "İzleme saati"), pending.map { it.title })
        assertTrue(pending[0].hint.contains("Kanal ekle"))
        assertTrue(pending[1].hint.contains("Günlük süre"))
        assertTrue(pending[2].hint.contains("İzleme saati"))
    }

    @Test
    fun `kanal sure pencere tamamsa sihirbaz tamam`() {
        val steps = setupSteps(channelCount = 3, budgetMinutes = 120, windowConfigured = true)
        assertTrue(setupComplete(steps))
        assertEquals("Kurulum 4/4", setupProgressLabel(steps))
        assertTrue(steps.any { it.hint.contains("3 kanal") })
        assertTrue(steps.any { it.hint.contains("120 dk/gün") })
    }

    @Test
    fun `kismi kurulum dogru sayilir`() {
        val steps = setupSteps(channelCount = 2, budgetMinutes = null, windowConfigured = true)
        assertEquals(3, setupDoneCount(steps))
        assertFalse(setupComplete(steps))
        val onlyBudgetMissing = steps.single { !it.done }
        assertEquals("Günlük süre", onlyBudgetMissing.title)
    }
}
