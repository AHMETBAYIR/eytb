package dev.eytb.policy

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/** Gün içindeki bir saat. */
data class TimeOfDay(val hour: Int, val minute: Int) : Comparable<TimeOfDay> {

    init {
        require(hour in 0..23) { "Saat 0..23 aralığında olmalı: $hour" }
        require(minute in 0..59) { "Dakika 0..59 aralığında olmalı: $minute" }
    }

    override fun compareTo(other: TimeOfDay): Int = compareValuesBy(this, other, { it.hour }, { it.minute })

    fun at(date: LocalDate): LocalDateTime = date.atTime(hour, minute)

    override fun toString(): String = "%02d:%02d".format(hour, minute)
}

/**
 * **program penceresi** — gün içinde izlemenin serbest olduğu `[start, end)` aralığı.
 *
 * Gece yarısını geçen bir pencere ikiye bölünerek tanımlanır; böylece bir pencerenin
 * tek bir güne ait olması garanti edilir ve bütçe çıpası tek anlamlı olur.
 */
data class Window(val start: TimeOfDay, val end: TimeOfDay) {

    init {
        require(start < end) {
            "Pencere başlangıcı bitişinden önce olmalı ($start-$end); gece yarısını geçen pencere ikiye bölünmeli"
        }
    }

    fun contains(time: TimeOfDay): Boolean = time >= start && time < end
}

/**
 * Haftanın günlerine göre **program penceresi** kümesi.
 *
 * Yapılandırılmamış gün, izin verilmeyen gündür.
 */
class Schedule(private val perDay: Map<DayOfWeek, List<Window>>) {

    val isEmpty: Boolean = perDay.values.all { it.isEmpty() }

    fun windowsOn(day: DayOfWeek): List<Window> = perDay[day].orEmpty().sortedBy { it.start }

    /** Verilen an bir pencerenin içinde mi? Açılış anı dahil, kapanış anı hariç. */
    fun isOpen(at: LocalDateTime): Boolean =
        windowsOn(at.dayOfWeek).any { it.contains(TimeOfDay(at.hour, at.minute)) }

    /**
     * `at` anındaki veya ondan önceki en yakın pencere açılışı.
     *
     * **günlük bütçe** bu ana çıpalanır — gece yarısına değil. Saat 01:00'de, o günün
     * penceresi henüz açılmadıysa çıpa bir önceki günün son penceresidir; yani bütçe
     * takvim gününde değil, pencere döngüsünde sıfırlanır.
     *
     * Hiç pencere yapılandırılmamışsa `null`.
     */
    fun currentCycleStart(at: LocalDateTime): LocalDateTime? {
        if (isEmpty) return null
        var date = at.toLocalDate()
        repeat(LOOKBACK_DAYS) {
            val latest = windowsOn(date.dayOfWeek)
                .map { it.start.at(date) }
                .filter { !it.isAfter(at) }
                .maxOrNull()
            if (latest != null) return latest
            date = date.minusDays(1)
        }
        return null
    }

    companion object {
        /** Bir hafta + bugün: geriye doğru taranacak en fazla gün sayısı. */
        private const val LOOKBACK_DAYS = 8

        val EMPTY = Schedule(emptyMap())

        /**
         * Haftanın her günü aynı **program penceresi**. Testler ve "her gün aynı saat"
         * kurulumu için kısayol.
         */
        fun everyDay(fromHour: Int, fromMinute: Int, toHour: Int, toMinute: Int): Schedule {
            val window = Window(TimeOfDay(fromHour, fromMinute), TimeOfDay(toHour, toMinute))
            return Schedule(DayOfWeek.values().associateWith { listOf(window) })
        }

        /**
         * **Hafta içi / hafta sonu** farklı pencereler (ADR-0029): Pzt–Cum [weekday],
         * Cmt–Paz [weekend]. Her gün **çoklu pencere** taşıyabilir (ör. sabah 07–09,
         * akşam 16–21). Boş liste = o gün grubu için hiç pencere yok (fail-closed).
         */
        fun weekly(weekday: List<Window>, weekend: List<Window>): Schedule =
            Schedule(
                DayOfWeek.values().associateWith { day ->
                    if (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY) weekend else weekday
                },
            )
    }
}
