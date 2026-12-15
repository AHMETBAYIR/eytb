package dev.eytb.policy

import java.time.ZoneId

/**
 * **Cihaz düzeyi sabit saat dilimi** (ticket 78, ADR-0012(a)).
 *
 * Program penceresi cihazın Android saat diliminden değil, bu tek ayardan hesaplanır;
 * bütün profiller aynı dilimi paylaşır. Varsayılan, **ilk PIN kurulumundaki** cihaz
 * dilimidir ve kalıcıdır; değiştirmek PIN ister (çocuk modunda yazma yolu yoktur).
 *
 * `:policy` Android tipi görmez: cihazın o anki dilimi uygulama katmanından parametre
 * olarak gelir. `ZoneId.systemDefault()` bu modülde hiç çağrılmaz.
 */
object DeviceTimeZones {

    /**
     * PIN kurulumunda/geri yüklemede kullanılacak dilim: kayıtlı geçerli bir dilim varsa
     * o kalıcıdır; yoksa o andaki cihaz dilimi alınır. Eski (dilimsiz) kayıtlardan geçişte
     * de aynı kural: kayıt yoksa cihaz dilimi.
     */
    fun resolveOnPinSetup(storedId: String?, deviceZone: ZoneId): ZoneId =
        parseOrNull(storedId) ?: deviceZone

    /** Eski kayıtlardan göçün adı; kural [resolveOnPinSetup] ile aynıdır. */
    fun migrate(storedId: String?, deviceZone: ZoneId): ZoneId =
        resolveOnPinSetup(storedId, deviceZone)

    /**
     * Dilim değişikliği kararı. PIN açık değilse **reddedilir**; çocuk modunda çağrı yolu
     * zaten yoktur ama kural burada da fail-closed durur.
     */
    fun change(current: ZoneId, requestedId: String, parentUnlocked: Boolean): ZoneChange {
        if (!parentUnlocked) return ZoneChange.NotParent
        val requested = parseOrNull(requestedId) ?: return ZoneChange.Invalid
        if (requested == current) return ZoneChange.Unchanged
        return ZoneChange.Changed(
            from = current,
            to = requested,
            auditEvent = "Saat dilimi değiştirildi: ${current.id} → ${requested.id}",
        )
    }

    /** Geçerli bir saat dilimi kimliği; boş/bozuk değer `null`. */
    fun parseOrNull(id: String?): ZoneId? =
        id?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { ZoneId.of(it) }.getOrNull() }
}

/** Dilim değişikliğinin sonucu; [Changed] denetim kaydı satırını da taşır. */
sealed interface ZoneChange {
    data class Changed(val from: ZoneId, val to: ZoneId, val auditEvent: String) : ZoneChange

    /** PIN açık değil: dilim değişmedi. */
    data object NotParent : ZoneChange

    /** Zaten istenen dilimdeyiz. */
    data object Unchanged : ZoneChange

    /** Geçersiz dilim kimliği; hiçbir şey yazılmadı. */
    data object Invalid : ZoneChange
}
