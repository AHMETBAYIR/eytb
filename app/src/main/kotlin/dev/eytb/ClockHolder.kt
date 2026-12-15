package dev.eytb

import dev.eytb.policy.ClockValve
import dev.eytb.policy.DeviceTimeZones
import dev.eytb.policy.ValveOutcome
import dev.eytb.policy.ZoneChange
import java.time.LocalDate
import java.time.ZoneId

/**
 * **Saat dilimi ve saat doğrulama** (ticket 78 · 79) — cihaz düzeyi ayarın tek yazma yolu.
 *
 * Neden ayrı sınıf: hub dosya yerine tek sahipli küçük dosya (ticket 64). Kurallar
 * `:policy`'de (`DeviceTimeZones`, `ClockValve`, `TrustedClock`); burada yalnız bağlama,
 * kalıcılık ve denetim izi var:
 *
 * - **Dilim değişikliği PIN ister** (`c.session.unlocked`). Çocuk modunda çağrı yolu yok,
 *   kural `:policy`'de de reddeder ([ZoneChange.NotParent]). Değişimde o günkü tüketim
 *   satırı eski döngü anahtarından yeni anahtara **taşınır** (`BudgetLedger.carry`):
 *   dilim değiştirmek bütçeyi sıfırlamaz. Olay ebeveyn olay halkasına yazılır.
 * - **"Saati doğrulanmış say" vanası** yalnız doğrulanmamışken ve PIN arkasında görünür;
 *   kullanımı denetim kaydına (ebeveyn olay halkası, `Instant|olay`) yazılır. Vana
 *   yalnız günü doğrular, tüketilmiş süreyi iade etmez.
 */
internal class ClockHolder(private val c: AppContainer) {

    fun zone(): ZoneId = c.clock.zone

    fun isTimeValidated(): Boolean = c.clock.tick().validated

    fun validatedDay(): LocalDate = c.clock.tick().validatedDay

    /** Buton yalnız ebeveyn modunda **ve** zaman doğrulanmamışken görünür. */
    fun valveVisible(): Boolean = ClockValve.visible(c.session.unlocked, isTimeValidated())

    /** Saat dilimi/doğrulama olayları — `dump`'ın `pinEvents` halkasından süzülür. */
    fun events(): List<String> =
        c.store.pinEvents().filter { line ->
            val event = line.substringAfter('|', line)
            event.startsWith("Saat")
        }

    /** Dilim değişikliği; PIN açık değilse `ZoneChange.NotParent`. */
    fun changeZone(requestedId: String): ZoneChange {
        val result = DeviceTimeZones.change(c.clock.zone, requestedId, c.session.unlocked)
        if (result is ZoneChange.Changed) applyZone(result)
        return result
    }

    /**
     * Cihazın o anki Android dilimine dönüş kısayolu (ticket 78 açık sorusu: evet).
     * Yalnız PIN arkasından çağrılır; Android dilimi burada **okunur**, kalıcı ayar yine
     * PIN'li yazma yolundan geçer.
     */
    fun useDeviceZone(): ZoneChange {
        if (!c.session.unlocked) return ZoneChange.NotParent
        val result = DeviceTimeZones.change(c.clock.zone, ZoneId.systemDefault().id, true)
        if (result is ZoneChange.Changed) applyZone(result)
        return result
    }

    private fun applyZone(change: ZoneChange.Changed) {
        val at = c.clock.tick().instant
        val profiles = c.store.profiles()
        // Eski dilimdeki döngü anahtarları: tüketim taşınacak satırlar.
        val oldKeys = profiles.associate { it.id to c.cycleKeyFor(it, at, c.clock.zone) }
        c.clock.setZone(change.to)
        c.store.saveDeviceZone(change.to)
        for (profile in profiles) {
            val old = oldKeys[profile.id] ?: continue
            val new = c.cycleKeyFor(profile, at, change.to) ?: continue
            if (old != new) c.ledger.carry(old, new)
        }
        if (c.store.clockValidatedAt() == null) {
            c.store.saveClockBaselineDay(c.clock.tick().validatedDay)
        }
        c.store.recordPinEvent(at, change.auditEvent)
        c.bump()
        c.supervisor.poke()
    }

    /** Vana eylemi: kural `ClockValve`'de; kabulde gün doğrulanır ve denetim kaydına yazılır. */
    fun markTimeValidated(): ValveOutcome {
        val tick = c.clock.tick()
        val outcome = ClockValve.use(c.session.unlocked, tick.validated, tick.instant)
        if (outcome !is ValveOutcome.Accepted) return outcome
        val at = c.clock.trustParentValidation()
        c.store.saveClockValidatedAt(at)
        c.store.recordPinEvent(at, outcome.auditEvent)
        c.bump()
        c.supervisor.poke()
        return outcome
    }
}
