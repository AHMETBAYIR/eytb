package dev.eytb.policy

import java.time.Instant

/**
 * **"Saati doğrulanmış say" vanası** (ticket 79, ADR-0012(d)) — çevrimdışı evler için
 * PIN korumalı ebeveyn eylemi.
 *
 * Kural tek yerde:
 * - Vana **yalnızca zaman doğrulanmamışken** görünür.
 * - **Yalnız ebeveyn modunda** (PIN arkasında) kullanılabilir; çocuk modunda çağrı
 *   reddedilir.
 * - Kullanımı bir **denetim kaydı satırı** üretir ([ValveOutcome.Accepted.auditEvent]);
 *   uygulama bunu cihazdaki ebeveyn olay kaydına yazar.
 * - Vana tüketilmiş süreyi **iade etmez**: yalnız günü doğrular; defter aynı kalır.
 */
object ClockValve {

    const val AUDIT_EVENT = "Saat doğrulanmış sayıldı"

    /** Buton yalnız bu koşulda çizilir: ebeveyn modu açık **ve** zaman doğrulanmamış. */
    fun visible(parentUnlocked: Boolean, validated: Boolean): Boolean =
        parentUnlocked && !validated

    /** Eylem kararı; kabul edilirse denetim kaydına yazılacak satırı döndürür. */
    fun use(parentUnlocked: Boolean, validated: Boolean, at: Instant): ValveOutcome = when {
        !parentUnlocked -> ValveOutcome.NotParent
        validated -> ValveOutcome.AlreadyValidated
        else -> ValveOutcome.Accepted(at, "$AUDIT_EVENT ($at)")
    }
}

/** Vana denemesinin sonucu. */
sealed interface ValveOutcome {
    /** Çocuk modu / PIN yok: çağrı reddedildi. */
    data object NotParent : ValveOutcome

    /** Zaman zaten doğrulanmış: vana görünmez, çağrı reddedilir. */
    data object AlreadyValidated : ValveOutcome

    /** Kabul edildi; [auditEvent] denetim kaydına yazılır. */
    data class Accepted(val at: Instant, val auditEvent: String) : ValveOutcome
}
