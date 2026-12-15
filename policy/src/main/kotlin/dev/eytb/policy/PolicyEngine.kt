package dev.eytb.policy

import java.time.Instant
import java.time.LocalDateTime

/**
 * **içerik kapısı**'nın kararı. Ret her zaman bir gerekçe taşır; gerekçesiz ret,
 * kullanıcıya "neden" anlatamayan bir kilit demektir.
 */
sealed interface PolicyDecision {

    /**
     * Videoya izin var; `remaining` bu döngüde **bu kanaldan** daha ne kadar izlenebileceği:
     * toplam bütçe ile varsa **kanal tavanı**'nın **dar olanı** (ticket 24). Tek bir sınır
     * varsa o; ikisi de varsa erken dolan.
     */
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

    /**
     * **kanal sınırı** (ticket 24) bu döngüde tükendi: o kanaldan günlük tavan kadar
     * izlendi. Toplam bütçe ayrı bir sınırdır — ikisinden **önce dolan** durdurur, ve bu
     * gerekçe yalnız kanal tavanı dolduğunda döner (toplam bütçeden önce sorulur).
     */
    CHANNEL_BUDGET,

    /** Girdiler çelişkili ya da eksik; fail-closed davranış gereği reddedilir. */
    UNDECIDABLE,
}

/**
 * **İçerik kapısı**'nın karar mantığı — **profil** başına.
 *
 * Saf: Android tipi yok, saat ve defter enjekte edilir, yan etkisi yok. Fail-closed:
 * çözülemeyen her girdi reddeder. Karar sırası bilinçlidir — önce en ucuz ve en kesin
 * kontrol (allowlist), sonra yapılandırma eksikliği, sonra zaman, sonra **kanal sınırı**,
 * en son **günlük bütçe** (ticket 24: ikisinden önce dolan durdurur).
 *
 * ## Neden dört ayrı argüman değil, tek [Profile]
 *
 * ADR-0006: her çocuğun kendi allowlist'i, bütçesi ve penceresi var. Dördü ayrı ayrı
 * taşınsaydı "hangi bütçe hangi listeye ait" sorusunun cevabı çağıranın dikkatine
 * kalırdı — ve profil değişiminde birinin eski profile ait kalması sessiz bir sınır
 * kayması olurdu. Profil tek nesne: motor profilden **kurulur**, defteri profil anahtarıyla
 * okur/yazar, dolayısıyla iki profil birbirinin süresini göremez.
 */
class PolicyEngine(
    val profile: Profile,
    private val ledger: BudgetLedger,
    private val clock: TrustedClock,
) {

    private val allowList: AllowList = profile.allowList
    private val schedule: Schedule = profile.schedule
    private val budget: Minutes? = profile.budget

    /** Yalnız allowlist'teki kanalların tavanları — yetim tavan karara girmez. */
    private val caps: Map<ChannelId, Minutes> = profile.activeCaps

    fun decide(video: VideoId, channel: ChannelId): PolicyDecision = decideChannel(channel)

    /**
     * Kanal **aktif profilin allowlist'inde mi** — yalnız üyelik. Pencere, bütçe ve kanal
     * tavanı buraya girmez: bu soruyu kapının **liste** yolları sorar; oynatma kararı
     * yine [decideChannel] ile tam politikadan verilir (ADR-0001: kapı yalnız oynatmada).
     *
     * Neden ayrı bir soru: liste yolu tam kararı sorduğunda, kilitliyken (pencere dışı /
     * bütçe bitti) izinli kanal bile "kaynağa gitme" durumuna düşüyor ve boş sayfa
     * (`next = null`) üretiyordu; indeks doldurucusu bunu "liste bitti" sayıp kanalı
     * **hazır** damgalıyordu — gece hiç istek yapmadan (cihazda ölçüldü: 2 ms).
     */
    fun isAllowListed(channel: ChannelId): Boolean = allowList.contains(channel)

    /**
     * Yalnızca kanal biliniyorken karar — liste filtrelemesi, oynatma ve indirme için.
     * Video kimliği karar için gereksizdir; gereken tek şey kanalın **kanal allowlist**
     * üyeliğidir ve varsa **kanal sınırı**'dır.
     *
     * Sıra: allowlist → yapılandırma/saat → **kanal tavanı** → toplam bütçe. Kapalı kanalın
     * videoları da bu karar üzerinden listeden düşer (`GatedContentSource.isAllowed`), yani
     * tavan dolduğunda içerik **yeni bir yoldan** değil aynı kapıdan kapanır (ADR-0001).
     */
    fun decideChannel(channel: ChannelId): PolicyDecision {
        if (!allowList.contains(channel)) {
            return PolicyDecision.Denied(DenyReason.CHANNEL_NOT_ALLOWED)
        }

        return when (val gate = openGate()) {
            is Gate.Closed -> PolicyDecision.Denied(gate.reason)
            is Gate.Open -> {
                // Ticket 24: **kanal tavanı toplam bütçeden ÖNCE**. İkisinden önce dolan
                // durdurur; sıra bilinçli, çünkü "hangi sınıra takıldım" sorusunun cevabı
                // reddin kendisinde taşınıyor. Tavan `0` ise kanal tamamen kapalı.
                val capLeft = capRemaining(channel, gate.cycle)
                if (capLeft == Minutes.ZERO) {
                    PolicyDecision.Denied(DenyReason.CHANNEL_BUDGET)
                } else {
                    decideTotal(gate.cycle, capLeft)
                }
            }
        }
    }

    /**
     * Kanalı **olmayan** karar: "uygulama şu an kullanılabilir mi?".
     *
     * **Günlük bütçe** artık uygulamada geçirilen süreyi ölçtüğü için bütçe, oynatma
     * olmadan da tükenebilir (feed'de gezinirken). O anda kilitlenecek olan şey tek bir
     * video değil **uygulamanın kendisi**dir; dolayısıyla kararın da kanalsız sorulabilmesi
     * gerekir. Kanal tavanı bu yoldan **sorulmaz**: tavan bir kanala aittir, uygulamanın
     * tamamını kilitlemez (tavanı `0` olan bir kanal, uygulamayı değil o kanalı kapatır).
     *
     * İki yol da aynı [openGate] ön adımını ve aynı ön adımın kararını ([decideTotal])
     * paylaşır: kural tek yerde kalır (ADR-0001 "tek denetim noktası"), kopyası `:app`'te
     * açılmaz.
     *
     * Sıra korunur — önce yapılandırma, sonra zaman, en son bütçe. `CHANNEL_NOT_ALLOWED`
     * bu yoldan **dönmez**: kanal bilinmiyor, kanal reddi de yok.
     */
    fun decideSession(): PolicyDecision =
        when (val gate = openGate()) {
            is Gate.Closed -> PolicyDecision.Denied(gate.reason)
            is Gate.Open -> decideTotal(gate.cycle)
        }

    /**
     * **Kanal tavanı**'ndan kalan süre; tavan yoksa `null` — "sınırsız" değil, "tavan
     * konmamış". `0` dönerse kanal o döngüde **tamamen kapalı** (tavan `0` ya da tavan
     * kadar tüketilmiş).
     *
     * Yalnız **o kanaldan** geçen süre düşülür: feed'de gezinme ya da başka bir kanalın
     * dakikaları bu tavanı tüketmez (`BudgetLedger.perChannel`).
     */
    private fun capRemaining(channel: ChannelId, cycle: BudgetKey): Minutes? {
        val cap = caps[channel] ?: return null
        return Minutes((cap.value - ledger.consumedIn(cycle, channel).value).coerceAtLeast(0))
    }

    /**
     * **Günlük bütçe** kararı — kanal tavanı kontrolünden **sonra** gelen son adım.
     *
     * `capLeft` yalnız raporlama içindir: izin verilse bile kalan süre, iki sınırdan
     * **dar olanıdır**, yoksa "78 dk kaldı" yazan bir rozet beş dakika sonra sessizce
     * dururdu (ticket 24 · §"ikisinden önce dolan durdurur").
     */
    private fun decideTotal(cycle: BudgetKey, capLeft: Minutes? = null): PolicyDecision {
        val limit = budget ?: return PolicyDecision.Denied(DenyReason.NO_BUDGET_CONFIGURED)

        val remaining = ledger.remaining(limit, cycle)

        return when {
            remaining == Minutes.ZERO -> PolicyDecision.Denied(DenyReason.BUDGET_EXHAUSTED)
            capLeft != null && capLeft < remaining -> PolicyDecision.Allowed(capLeft)
            else -> PolicyDecision.Allowed(remaining)
        }
    }

    /**
     * Yapılandırma ve saat kontrolleri — kanallı ve kanalsız yolun **ortak** ön adımı.
     *
     * Sıra korunur: önce yapılandırma (bütçe, pencere), sonra saat. `CHANNEL_NOT_ALLOWED`
     * bu yoldan dönmez; allowlist kontrolü çağıranın ilk adımıdır.
     *
     * Neden tek yerde: iki karar yolu ([decideChannel] ve [decideSession]) aynı ön adımı
     * paylaşmalı, yoksa "pencere dışında ama tavan dolmuş" gibi çelişkili cevaplar
     * mümkün olurdu (ADR-0001: tek denetim noktası).
     */
    private fun openGate(): Gate {
        if (budget == null) {
            return Gate.Closed(DenyReason.NO_BUDGET_CONFIGURED)
        }

        if (schedule.isEmpty) {
            return Gate.Closed(DenyReason.NO_SCHEDULE_CONFIGURED)
        }

        // **Politika yeri** (ticket 79): tarih son doğrulanmış günden ileri geçemez;
        // doğrulanmamış yeni günde pencere son doğrulanmış güne göre değerlendirilir.
        val at = clock.tick().policyLocal

        if (!schedule.isOpen(at)) {
            return Gate.Closed(DenyReason.OUTSIDE_SCHEDULE)
        }

        val cycleStart = schedule.currentCycleStart(at)
            ?: return Gate.Closed(DenyReason.UNDECIDABLE)

        return Gate.Open(key(cycleStart))
    }

    /** Ortak ön adımın sonucu: ya döngü anahtarı, ya ret. */
    private sealed interface Gate {
        data class Open(val cycle: BudgetKey) : Gate
        data class Closed(val reason: DenyReason) : Gate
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
        val cycleStart = schedule.currentCycleStart(at.policyLocal)
            ?: return Minutes.ZERO

        val cycle = key(cycleStart)
        ledger.record(cycle, watched, channel)
        return ledger.consumedIn(cycle)
    }

    /**
     * Bugünün kullanımı — veli ekranının "Bugün" bölümü ve kilit ekranı için.
     *
     * Karar değil, okuma: bütçe/pencere yapılandırılmamışsa boş döner, `null` bütçe
     * "sınırsız" anlamına gelmez.
     */
    fun usage(at: TrustedClock.Tick = clock.tick()): Usage {
        val cycleStart = schedule.currentCycleStart(at.policyLocal)
            ?.atZone(clock.zone)
            ?.toInstant()
            ?: return Usage(cycleStart = null, total = Minutes.ZERO, perChannel = emptyMap(), budget = budget)

        val cycle = BudgetKey(profile.id, cycleStart)
        return Usage(
            cycleStart = cycleStart,
            total = ledger.consumedIn(cycle),
            perChannel = ledger.perChannel(cycle),
            budget = budget,
        )
    }

    /** Bir takvim anını bu profilin defter anahtarına çevirir — tek yer. */
    private fun key(cycleStart: LocalDateTime): BudgetKey =
        BudgetKey(profile.id, cycleStart.atZone(clock.zone).toInstant())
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
