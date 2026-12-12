package dev.eytb.policy

import java.time.Instant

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

        return decideSession()
    }

    /**
     * Kanalı **olmayan** karar: "uygulama şu an kullanılabilir mi?".
     *
     * **Günlük bütçe** artık uygulamada geçirilen süreyi ölçtüğü için bütçe, oynatma
     * olmadan da tükenebilir (feed'de gezinirken). O anda kilitlenecek olan şey tek bir
     * video değil **uygulamanın kendisi**dir; dolayısıyla kararın da kanalsız sorulabilmesi
     * gerekir. `decideChannel` bu yüzden allowlist kontrolünden sonra buraya delege eder:
     * kural tek yerde kalır (ADR-0001 "tek denetim noktası"), kopyası `:app`'te açılmaz.
     *
     * Sıra korunur — önce yapılandırma, sonra zaman, en son bütçe. `CHANNEL_NOT_ALLOWED`
     * bu yoldan **dönmez**: kanal bilinmiyor, kanal reddi de yok.
     */
    fun decideSession(): PolicyDecision {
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
     * Uygulamada geçirilen süreyi deftere yazar. `watched` çağıran tarafın ölçtüğü
     * gerçek süredir; **indirme**'den izleme de bu yoldan geçer.
     *
     * `channel` boşsa süre yalnızca toplama yazılır (**kanal başına kullanım** için
     * "bilinmeyen kanal"): feed'de gezinme, henüz çözülmemiş video. `:app` kanalı yalnızca
     * gerçekten oynatma sürerken verir; duraklatılmış bir videonun kanalı, çocuğun feed'de
     * gezinme süresini o kanala yazmak olurdu.
     */
    fun recordWatch(
        watched: Minutes,
        channel: ChannelId? = null,
        at: TrustedClock.Tick = clock.tick(),
    ): Minutes {
        val cycleStart = schedule.currentCycleStart(at.local)
            ?: return Minutes.ZERO

        ledger.record(cycleStart.atZone(clock.zone).toInstant(), watched, channel)
        return ledger.consumedIn(cycleStart.atZone(clock.zone).toInstant())
    }

    /**
     * Bugünün kullanımı — veli ekranının "Bugün" bölümü ve kilit ekranı için.
     *
     * Karar değil, okuma: bütçe/pencere yapılandırılmamışsa boş döner, `null` bütçe
     * "sınırsız" anlamına gelmez.
     */
    fun usage(at: TrustedClock.Tick = clock.tick()): Usage {
        val cycleStart = schedule.currentCycleStart(at.local)
            ?.atZone(clock.zone)
            ?.toInstant()
            ?: return Usage(cycleStart = null, total = Minutes.ZERO, perChannel = emptyMap(), budget = budget)

        return Usage(
            cycleStart = cycleStart,
            total = ledger.consumedIn(cycleStart),
            perChannel = ledger.perChannel(cycleStart),
            budget = budget,
        )
    }
}

/** [PolicyEngine.usage] çıktısı: döngüdeki toplam, **kanal başına kullanım** ve bütçe. */
data class Usage(
    val cycleStart: Instant?,
    val total: Minutes,
    val perChannel: Map<ChannelId, Minutes>,
    val budget: Minutes?,
) {
    /** Kalan **günlük bütçe**; bütçe yapılandırılmamışsa `null` — sınırsız değil, bilinmiyor. */
    val remaining: Minutes?
        get() = budget?.let { Minutes((it.value - total.value).coerceAtLeast(0)) }
}
