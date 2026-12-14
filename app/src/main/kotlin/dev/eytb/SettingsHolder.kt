package dev.eytb

import dev.eytb.policy.Minutes
import dev.eytb.policy.ProfileId
import dev.eytb.policy.Schedule
import dev.eytb.policy.TimeOfDay
import dev.eytb.policy.Usage
import dev.eytb.policy.Window

/**
 * **Bütçe ve pencere** — günlük dakika tavanı, program penceresi ve kullanım okuması.
 *
 * Neden ayrı sınıf: hub dosya yerine tek sahipli küçük dosya (ticket 64). Motor
 * ([AppContainer.engine]) ve depo [AppContainer]'da tek örnek; burada yeniden kurulmuyor.
 *
 * Yazma her zaman `bump()` + `supervisor.poke()`: kilit bu ayarlara bağlı, yani ekran
 * "kaydettim ama hâlâ kilitli" durumunda bir saniye bile beklemez.
 */
internal class SettingsHolder(private val c: AppContainer) {

    fun budget(): Minutes? = c.store.budget()

    fun saveBudget(minutes: Minutes) {
        c.store.saveBudget(minutes)
        c.bump()
        // Kilit bu ayara bağlı: süpervizör hemen yeniden karar versin, yoksa ebeveyn
        // "kaydettim ama ekran hâlâ kilitli" diye bir saniye bekler.
        c.supervisor.poke()
    }

    fun window(): Window? = c.store.window()

    /** Geçersiz pencere (başlangıç ≥ bitiş) yazılmaz; arayüz `false` görüp uyarır. */
    fun saveWindow(startHour: Int, startMinute: Int, endHour: Int, endMinute: Int): Boolean {
        val window = runCatching {
            Window(
                TimeOfDay(startHour, startMinute),
                TimeOfDay(endHour, endMinute),
            )
        }.getOrNull() ?: return false
        c.store.saveWindow(window)
        c.bump()
        c.supervisor.poke()
        return true
    }

    fun schedule(): Schedule = c.store.activeProfile().schedule

    /** Bugünün kullanımı: **aktif** profilin toplamı + **kanal başına kullanım**. Veli okur. */
    fun usageToday(): Usage = c.engine().usage()

    /** Verilen profilin kullanımı — silme onayı ve "hangi çocuk ne kadar" için. */
    fun usageOf(profile: ProfileId): Usage = c.store.profile(profile)?.let { c.engineFor(it).usage() }
        ?: Usage(cycleStart = null, total = Minutes.ZERO, perChannel = emptyMap(), budget = null)
}
