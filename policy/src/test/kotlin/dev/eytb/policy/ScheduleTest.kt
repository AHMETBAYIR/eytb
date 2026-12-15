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

    @Test
    fun `hafta ici ve hafta sonu farkli pencereler ve coklu pencere`() {
        val schedule =
            Schedule.weekly(
                weekday = listOf(
                    Window(TimeOfDay(7, 0), TimeOfDay(9, 0)),
                    Window(TimeOfDay(16, 0), TimeOfDay(21, 0)),
                ),
                weekend = listOf(Window(TimeOfDay(8, 0), TimeOfDay(22, 0))),
            )
        val monday = java.time.LocalDateTime.of(2026, 12, 14, 8, 30) // Pazartesi
        val mondayNoon = java.time.LocalDateTime.of(2026, 12, 14, 12, 0)
        val mondayEvening = java.time.LocalDateTime.of(2026, 12, 14, 17, 0)
        val saturdayNoon = java.time.LocalDateTime.of(2026, 12, 19, 12, 0)
        val saturdayLate = java.time.LocalDateTime.of(2026, 12, 19, 23, 0)
        org.junit.jupiter.api.Assertions.assertTrue(schedule.isOpen(monday), "Pzt 08:30 sabah penceresi")
        org.junit.jupiter.api.Assertions.assertFalse(schedule.isOpen(mondayNoon), "Pzt 12:00 iki pencere arası — kapalı")
        org.junit.jupiter.api.Assertions.assertTrue(schedule.isOpen(mondayEvening), "Pzt 17:00 akşam penceresi")
        org.junit.jupiter.api.Assertions.assertTrue(schedule.isOpen(saturdayNoon), "Cmt 12:00 hafta sonu penceresi")
        org.junit.jupiter.api.Assertions.assertFalse(schedule.isOpen(saturdayLate), "Cmt 23:00 kapalı")
        org.junit.jupiter.api.Assertions.assertEquals(2, schedule.windowsOn(java.time.DayOfWeek.MONDAY).size)
        org.junit.jupiter.api.Assertions.assertEquals(1, schedule.windowsOn(java.time.DayOfWeek.SUNDAY).size)
        val onlyWeekday = Schedule.weekly(listOf(Window(TimeOfDay(9, 0), TimeOfDay(10, 0))), emptyList())
        org.junit.jupiter.api.Assertions.assertFalse(onlyWeekday.isOpen(saturdayNoon), "boş grup = izin yok")
    }
}
