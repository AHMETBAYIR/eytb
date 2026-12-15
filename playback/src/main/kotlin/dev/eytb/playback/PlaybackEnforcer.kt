package dev.eytb.playback

import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import dev.eytb.policy.LogRef
import dev.eytb.policy.PolicyDecision

/**
 * Oynatma sürerken ve **uygulama açıkken** verilen yeniden karar (ADR-0001: "karar oynatma
 * anında verilir" — bunun doğru olması için oynatma *sırasında* da sorulması gerekir).
 *
 * Bütçe artık **uygulamada geçirilen süre** olduğu için iki soru ayrıldı:
 *
 * - [check]: "bu videonun kanalı hâlâ izlenebilir mi?" — kanal allowlist + bütçe + pencere.
 * - [checkSession]: "uygulama şu an kullanılabilir mi?" — kanal yok, kilit kararı budur.
 *   Feed'de gezinirken bütçe bittiğinde kilitlenecek olan şey video değil uygulamadır.
 *
 * Üç sonuç, üç ayrı şey — ve hiçbiri diğerinin yerine geçmez:
 *
 * - [Continue]: kapı hâlâ izin veriyor.
 * - [Denied]: politika reddetti. Gerekçe taşınır, [toOutcome] bunu
 *   [PlaybackOutcome.Refused] yapar — arayüzde "izin yok" olarak görünür.
 * - [Failed]: karar **verilemedi** (beklenmeyen istisna, ör. kaynak/karar yolunda bir arıza).
 *   Oynatma yine durur (fail-closed), ama [toOutcome] bunu [PlaybackOutcome.Unavailable]
 *   yapar: "izinli listede değil" demek, olmayan bir politik ret uydurmak olurdu.
 *
 * Kural (ADR-0001; ticket-07 §5.4): **ağ hatası asla [PlaybackOutcome.Refused] olmaz.** Bir
 * `UnknownHostException` [Failed]'a düşer, [Denied]'a değil; `PlaybackErrorClassifier` de
 * ağ kodlarını [PlaybackOutcome.NetworkUnavailable]'a eşler.
 */
sealed interface EnforcementVerdict {

    /** Kapı izin veriyor: oynatma sürer. */
    data object Continue : EnforcementVerdict

    /** Politika reddetti. */
    data class Denied(val reason: DenyReason) : EnforcementVerdict

    /** Karar verilemedi: teknik sonuç, politika reddi **değil**. */
    data class Failed(val detail: String) : EnforcementVerdict

    /** Oynatma durdurulmalı mı? [Continue] dışındaki her sonuç fail-closed durdurur. */
    val stopsPlayback: Boolean get() = this !is Continue
}

/**
 * Yeniden kararı verir. Karar fonksiyonu **her çağrıda** taze motor okumalıdır: `AllowList`
 * bir snapshot ve uzun ömürlü bir motor ebeveynin kaldırdığı kanalı görmez
 * (`:gate/GatedContentSource` KDoc'undaki aynı tuzak).
 *
 * Ağ yapmaz, saat ilerletmez: `PolicyEngine` karar yolu saftır, bu yüzden saniyede bir
 * çağrılabilir. Çağıran taraf artık oynatma servisi değil, **uygulama süpervizörü**:
 * muhasebe de karar da `:app`'te, tek yerde döner.
 */
class PlaybackEnforcer(
    private val decide: (ChannelId) -> PolicyDecision,
    private val decideSession: () -> PolicyDecision,
) {

    fun check(channel: ChannelId): EnforcementVerdict = verdict {
        when (val decision = decide(channel)) {
            is PolicyDecision.Allowed -> EnforcementVerdict.Continue
            is PolicyDecision.Denied -> EnforcementVerdict.Denied(decision.reason)
        }
    }

    /** Kanalısız karar: **kilit** kararı. `CHANNEL_NOT_ALLOWED` bu yoldan dönmez. */
    fun checkSession(): EnforcementVerdict = verdict {
        when (val decision = decideSession()) {
            is PolicyDecision.Allowed -> EnforcementVerdict.Continue
            is PolicyDecision.Denied -> EnforcementVerdict.Denied(decision.reason)
        }
    }

    private inline fun verdict(decide: () -> EnforcementVerdict): EnforcementVerdict = try {
        decide()
    } catch (e: Exception) {
        // Karar yolundaki arıza ret değildir; sadece durdurmak için yeter sebeptir.
        EnforcementVerdict.Failed(
            "yeniden karar verilemedi: ${e.javaClass.simpleName}: ${LogRef.redact(e.message.orEmpty())}",
        )
    }
}

/**
 * Durdurma sonucunu ürün sonucuna çevirir. `null` = oynatma sürsün.
 *
 * Tek eşleme noktası: [EnforcementVerdict.Denied] → [PlaybackOutcome.Refused];
 * [EnforcementVerdict.Failed] → [PlaybackOutcome.Unavailable].
 */
fun EnforcementVerdict.toOutcome(): PlaybackOutcome? = when (this) {
    EnforcementVerdict.Continue -> null
    is EnforcementVerdict.Denied -> PlaybackOutcome.Refused(reason)
    is EnforcementVerdict.Failed -> PlaybackOutcome.Unavailable(detail)
}
