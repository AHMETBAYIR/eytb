package dev.eytb.policy

/**
 * **içerik kapısı**'nın kararı. Ret her zaman bir gerekçe taşır; gerekçesiz ret,
 * kullanıcıya "neden" anlatamayan bir kilit demektir.
 */
sealed interface PolicyDecision {

    /** Videoya izin var; `remaining` bu döngüde kalan **günlük bütçe**. */
    data class Allowed(val remaining: Minutes) : PolicyDecision

    data class Denied(val reason: DenyReason) : PolicyDecision
}

/** Ret gerekçeleri. Hiçbiri "bilmiyorum, o yüzden izin ver" demez. */
enum class DenyReason {
    /** Kanal **kanal allowlist**'te değil. */
    CHANNEL_NOT_ALLOWED,

    /** Hiç **program penceresi** tanımlı değil; izin verilecek saat yok. */
    NO_SCHEDULE_CONFIGURED,

    /** Şu an bir **program penceresi** içinde değiliz. */
    OUTSIDE_SCHEDULE,

    /** **günlük bütçe** hiç yapılandırılmamış; sınırsız izleme varsayılamaz. */
    NO_BUDGET_CONFIGURED,

    /** **günlük bütçe** bu döngüde tükendi. */
    BUDGET_EXHAUSTED,

    /** Girdiler çelişkili ya da eksik; fail-closed davranış gereği reddedilir. */
    UNDECIDABLE,
}

/**
 * **içerik kapısı**'nın karar mantığı.
 *
 * Saf: Android tipi yok, saat ve defter enjekte edilir, yan etkisi yok. Fail-closed:
 * çözülemeyen her girdi reddeder. Karar sırası bilinçlidir — önce en ucuz ve en kesin
 * kontrol (allowlist), sonra yapılandırma eksikliği, sonra zaman, en son bütçe.
 */
class PolicyEngine(
    private val allowList: AllowList,
    private val schedule: Schedule,
    private val budget: Minutes?,
    private val ledger: BudgetLedger,
    private val clock: TrustedClock,
) {

    fun decide(video: VideoId, channel: ChannelId): PolicyDecision = decideChannel(channel)

    /**
     * Yalnızca kanal biliniyorken karar — liste filtrelemesi için. Video kimliği
     * karar için gereksizdir; gereken tek şey kanalın **kanal allowlist** üyeliğidir.
     */
    fun decideChannel(channel: ChannelId): PolicyDecision {
        if (!allowList.contains(channel)) {
            return PolicyDecision.Denied(DenyReason.CHANNEL_NOT_ALLOWED)
        }

        if (budget == null) {
            return PolicyDecision.Denied(DenyReason.NO_BUDGET_CONFIGURED)
        }

        if (schedule.isEmpty) {
            return PolicyDecision.Denied(DenyReason.NO_SCHEDULE_CONFIGURED)
        }

        val at = clock.tick().local

        if (!schedule.isOpen(at)) {
            return PolicyDecision.Denied(DenyReason.OUTSIDE_SCHEDULE)
        }

        val cycleStart = schedule.currentCycleStart(at)
            ?: return PolicyDecision.Denied(DenyReason.UNDECIDABLE)

        val remaining = ledger.remaining(budget, cycleStart.atZone(clock.zone).toInstant())

        return if (remaining == Minutes.ZERO) {
            PolicyDecision.Denied(DenyReason.BUDGET_EXHAUSTED)
        } else {
            PolicyDecision.Allowed(remaining)
        }
    }

    /**
     * Oynatma ilerledikçe tüketimi deftere yazar. `watched` çağıran tarafın ölçtüğü
     * gerçek süredir; **indirme**'den izleme de bu yoldan geçer.
     */
    fun recordWatch(watched: Minutes, at: TrustedClock.Tick = clock.tick()): Minutes {
        val cycleStart = schedule.currentCycleStart(at.local)
            ?: return Minutes.ZERO

        ledger.record(cycleStart.atZone(clock.zone).toInstant(), watched)
        return ledger.consumedIn(cycleStart.atZone(clock.zone).toInstant())
    }
}
