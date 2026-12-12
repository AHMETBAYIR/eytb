package dev.eytb.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDateTime

class ScheduleTest {

    private val mondayEvening = Schedule(
        mapOf(DayOfWeek.MONDAY to listOf(Window(TimeOfDay(20, 0), TimeOfDay(23, 0)))),
    )

    @Test
    fun `program penceresi acilis dahil kapanis haric`() {
        assertEquals(true, mondayEvening.isOpen(monday(20, 0)))
        assertEquals(true, mondayEvening.isOpen(monday(22, 59)))
        assertEquals(false, mondayEvening.isOpen(monday(19, 59)))
        assertEquals(false, mondayEvening.isOpen(monday(23, 0)))
    }

    @Test
    fun `pencere tanimli olmayan gun izin vermez`() {
        val tuesdayNoon = LocalDateTime.of(2026, 12, 15, 12, 0)
        assertEquals(false, mondayEvening.isOpen(tuesdayNoon))
        assertEquals(emptyList<Window>(), mondayEvening.windowsOn(DayOfWeek.TUESDAY))
    }

    @Test
    fun `gece yarisindan sonra butce capasi onceki gunun penceresidir`() {
        val tuesdayOneAm = LocalDateTime.of(2026, 12, 15, 1, 0)

        assertEquals(monday(20, 0), mondayEvening.currentCycleStart(tuesdayOneAm))
    }

    @Test
    fun `pencere acilisindan onceki an onceki donguya aittir`() {
        // Pazartesi 19:30: bugünün penceresi henüz açılmadı, dolayısıyla en son açılan
        // pencere geçen pazartesininki. Bugünkü döngü 20:00'de başlayacak.
        assertEquals(monday(20, 0).minusWeeks(1), mondayEvening.currentCycleStart(monday(19, 30)))
        assertEquals(monday(20, 0), mondayEvening.currentCycleStart(monday(20, 0)))
    }

    @Test
    fun `bos schedule capa dondurmez`() {
        assertNull(Schedule.EMPTY.currentCycleStart(monday(20, 30)))
        assertEquals(true, Schedule.EMPTY.isEmpty)
    }
}
