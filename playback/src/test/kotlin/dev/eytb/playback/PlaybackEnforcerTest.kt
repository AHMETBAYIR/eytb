package dev.eytb.playback

import androidx.media3.common.PlaybackException
import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import dev.eytb.policy.Minutes
import dev.eytb.policy.PolicyDecision
import java.net.UnknownHostException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Yeniden karar yolunun üç ayrı sonucu (ADR-0001; ticket-07 §5.4).
 *
 * Kilit cümle: **ret gibi görünen her şey ret değildir.** Politika reddi oynatmayı
 * durdurur ve `Refused` olur; teknik arıza da durdurur ama `Unavailable`/`NetworkUnavailable`
 * olur. Karışırsa ebeveyn "kapı çalışıyor" sanır, çocuk "hata verdi" sanır.
 */
class PlaybackEnforcerTest {

    private val channel = ChannelId("UCtest0000000000000000")

    private fun enforcerReturning(
        decision: PolicyDecision,
        session: PolicyDecision = decision,
    ) = PlaybackEnforcer({ decision }, { session })

    @Test
    fun `izin verilen kanalda oynatma surer`() {
        val verdict = enforcerReturning(PolicyDecision.Allowed(Minutes(42))).check(channel)

        assertEquals(EnforcementVerdict.Continue, verdict)
        assertNull(verdict.toOutcome(), "izin varken arayüze gösterilecek bir şey yok")
        assertEquals(false, verdict.stopsPlayback)
    }

    @Test
    fun `kanal listeden cikarilirsa oynatma durur ve gerekce tasinir`() {
        val verdict = enforcerReturning(
            PolicyDecision.Denied(DenyReason.CHANNEL_NOT_ALLOWED),
        ).check(channel)

        assertEquals(EnforcementVerdict.Denied(DenyReason.CHANNEL_NOT_ALLOWED), verdict)
        assertTrue(verdict.stopsPlayback)

        val outcome = assertIs<PlaybackOutcome.Refused>(verdict.toOutcome())
        assertEquals(DenyReason.CHANNEL_NOT_ALLOWED, outcome.reason)
    }

    @Test
    fun `butce bittiginde ve pencere kapandiginda gerekceler korunur`() {
        listOf(
            DenyReason.BUDGET_EXHAUSTED,
            DenyReason.OUTSIDE_SCHEDULE,
        ).forEach { reason ->
            val verdict = enforcerReturning(PolicyDecision.Denied(reason)).check(channel)

            assertTrue(verdict.stopsPlayback, "$reason oynatmayı durdurmalı")
            val outcome = assertIs<PlaybackOutcome.Refused>(verdict.toOutcome())
            assertEquals(reason, outcome.reason)
        }
    }

    @Test
    fun `karar yolundaki ag hatasi ret gibi gosterilmez`() {
        // Karar verilemedi: ağ/arıza. Oynatma yine durur (fail-closed) ama "izin yok" denmez.
        val verdict = PlaybackEnforcer(
            { throw UnknownHostException("youtube.com") },
            { throw UnknownHostException("youtube.com") },
        ).check(channel)

        val failed = assertIs<EnforcementVerdict.Failed>(verdict)
        assertTrue(failed.detail.contains("UnknownHostException"))
        assertTrue(verdict.stopsPlayback, "karar verilemiyorsa oynatma sürmez")

        val outcome = verdict.toOutcome()
        assertTrue(outcome !is PlaybackOutcome.Refused, "ağ arızası ret gibi gösterilmemeli")
        assertIs<PlaybackOutcome.Unavailable>(outcome)
    }

    @Test
    fun `oynatici ag hatasi da ret degil`() {
        // Aynı yasağın ikinci kapısı: PlaybackException → Refused olmaz.
        val outcome = PlaybackErrorClassifier.classify(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            httpStatus = null,
            errorCodeName = "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED",
        )

        assertTrue(outcome !is PlaybackOutcome.Refused, "ağ hatası ret gibi gösterilmemeli")
        assertEquals(PlaybackOutcome.NetworkUnavailable, outcome)
    }

    @Test
    fun `her karar cagrisi taze motor okur`() {
        // Ebeveyn kanalı oynatma sürerken kaldırdı: ikinci soru reddeder.
        var allowed = true
        val enforcer = PlaybackEnforcer(
            decide = {
                if (allowed) {
                    PolicyDecision.Allowed(Minutes(1))
                } else {
                    PolicyDecision.Denied(DenyReason.CHANNEL_NOT_ALLOWED)
                }
            },
            decideSession = { PolicyDecision.Allowed(Minutes(1)) },
        )

        assertEquals(EnforcementVerdict.Continue, enforcer.check(channel))
        allowed = false
        assertEquals(
            EnforcementVerdict.Denied(DenyReason.CHANNEL_NOT_ALLOWED),
            enforcer.check(channel),
        )
    }

    @Test
    fun `kanalsiz kilit karari butceyi tasir`() {
        // Feed'de gezinirken bütçe bitti: durdurulacak video yok, kilitlenecek uygulama var.
        val verdict = enforcerReturning(
            decision = PolicyDecision.Allowed(Minutes(9)),
            session = PolicyDecision.Denied(DenyReason.BUDGET_EXHAUSTED),
        ).checkSession()

        assertTrue(verdict.stopsPlayback)
        val outcome = assertIs<PlaybackOutcome.Refused>(verdict.toOutcome())
        assertEquals(DenyReason.BUDGET_EXHAUSTED, outcome.reason)
    }
}
