package dev.eytb.policy

import java.time.Instant

/**
 * **günlük bütçe**'nin tüketim defteri.
 *
 * Anahtar, **program penceresi**'nin açılış anıdır: bütçe gece yarısında değil, pencerenin
 * açılışında sıfırlanır. Yeni bir döngü yeni bir anahtar demektir, dolayısıyla geçmiş
 * tüketim kendiliğinden geride kalır.
 *
 * Bu sınıf bellektedir; kalıcılık uygulama katmanının işidir.
 */
class BudgetLedger(initial: Map<Instant, Minutes> = emptyMap()) {

    private val consumed: MutableMap<Instant, Minutes> = initial.toMutableMap()

    fun consumedIn(cycleStart: Instant): Minutes = consumed[cycleStart] ?: Minutes.ZERO

    fun record(cycleStart: Instant, watched: Minutes) {
        if (watched == Minutes.ZERO) return
        consumed[cycleStart] = consumedIn(cycleStart) + watched
    }

    fun remaining(budget: Minutes, cycleStart: Instant): Minutes =
        Minutes((budget.value - consumedIn(cycleStart).value).coerceAtLeast(0))
}
