package dev.eytb.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class PolicyEngineTest {

    private val izinliKanal = ChannelId("kanal-izinli")
    private val digerKanal = ChannelId("kanal-diger")
    private val video = VideoId("video-1")

    private val aksamPenceresi = Window(TimeOfDay(20, 0), TimeOfDay(22, 0))

    /**
     * Motor **profilden** kurulur (ADR-0006): allowlist, bütçe ve pencere tek nesnede.
     * Varsayılan profil her gün 20:00–22:00 — `FakeTime` pazartesi akşamında duruyor.
     */
    private fun motor(
        allowList: AllowList = AllowList(setOf(izinliKanal)),
        window: Window? = aksamPenceresi,
        budget: Minutes? = Minutes(30),
        ledger: BudgetLedger = BudgetLedger(),
        time: FakeTime = FakeTime(),
        profileId: ProfileId = ProfileId.DEFAULT,
    ) = PolicyEngine(
        profile = Profile(
            id = profileId,
            name = "Çocuk",
            position = 0,
            allowList = allowList,
            budget = budget,
            window = window,
        ),
        ledger = ledger,
        clock = time.clock,
    )

    @Test
    fun `kanal allowlist'te degilse reddedilir`() {
        val karar = motor().decide(video, digerKanal)

        assertEquals(PolicyDecision.Denied(DenyReason.CHANNEL_NOT_ALLOWED), karar)
    }

    @Test
    fun `bos allowlist hicbir kanala izin vermez`() {
        val motor = motor(allowList = AllowList.EMPTY)

        assertEquals(
            PolicyDecision.Denied(DenyReason.CHANNEL_NOT_ALLOWED),
            motor.decide(video, izinliKanal),
        )
    }

    @Test
    fun `allowlist'teki kanal program penceresi icinde izin alir`() {
        val karar = motor().decide(video, izinliKanal)

        assertEquals(PolicyDecision.Allowed(Minutes(30)), karar)
    }

    @Test
    fun `program penceresi disinda reddedilir`() {
        val karar = motor(time = FakeTime(monday(19, 30))).decide(video, izinliKanal)

        assertEquals(PolicyDecision.Denied(DenyReason.OUTSIDE_SCHEDULE), karar)
    }

    @Test
    fun `izin listesi uyeligi pencere ve butceden bagimsizdir`() {
        // Kapının **liste** yolları yalnız üyeliği sorar; kilit oynatma kararında kalır.
        val kilitli = motor(time = FakeTime(monday(19, 30)))

        assertEquals(PolicyDecision.Denied(DenyReason.OUTSIDE_SCHEDULE), kilitli.decide(video, izinliKanal))
        assertTrue(kilitli.isAllowListed(izinliKanal), "pencere dışında da üyelik aynı")
        assertTrue(!kilitli.isAllowListed(digerKanal), "izin listesi dışındaki üye değildir")
    }

    @Test
    fun `gunluk butce tukenince reddedilir`() {
        val time = FakeTime(monday(20, 30))
        val ledger = BudgetLedger()
        val motor = motor(ledger = ledger, time = time)

        motor.recordWatch(Minutes(30))

        assertEquals(
            PolicyDecision.Denied(DenyReason.BUDGET_EXHAUSTED),
            motor.decide(video, izinliKanal),
        )
    }

    @Test
    fun `kalan sure dogru raporlanir`() {
        val motor = motor()

        motor.recordWatch(Minutes(10))

        assertEquals(PolicyDecision.Allowed(Minutes(20)), motor.decide(video, izinliKanal))
    }

    @Test
    fun `butce gece yarisinda degil pencere acilisinda sifirlanir`() {
        val time = FakeTime(monday(20, 30))
        val motor = motor(time = time)

        motor.recordWatch(Minutes(30))
        assertTrue(motor.decide(video, izinliKanal) is PolicyDecision.Denied)

        // Aynı hafta, bir sonraki pazartesi penceresi: yeni döngü, taze bütçe.
        time.goTo(monday(20, 30).plusWeeks(1))

        assertEquals(PolicyDecision.Allowed(Minutes(30)), motor.decide(video, izinliKanal))
    }

    @Test
    fun `butce yapilandirilmamissa reddedilir`() {
        val karar = motor(budget = null).decide(video, izinliKanal)

        assertEquals(PolicyDecision.Denied(DenyReason.NO_BUDGET_CONFIGURED), karar)
    }

    @Test
    fun `program penceresi yapilandirilmamissa reddedilir`() {
        val karar = motor(window = null).decide(video, izinliKanal)

        assertEquals(PolicyDecision.Denied(DenyReason.NO_SCHEDULE_CONFIGURED), karar)
    }

    @Test
    fun `cihaz saati ileri alininca butce geri gelmez`() {
        val time = FakeTime(monday(20, 30))
        val motor = motor(time = time)

        motor.recordWatch(Minutes(30))

        // Çocuk sistem saatini bir gün ileri alıyor; monotonik saat yerinde.
        time.moveWallOnly(Duration.ofDays(1))

        // Güvenilen saat yerinde kaldığı için hâlâ aynı döngüdeyiz: bütçe tükenmiş durumda.
        assertEquals(
            PolicyDecision.Denied(DenyReason.BUDGET_EXHAUSTED),
            motor.decide(video, izinliKanal),
        )
    }

    @Test
    fun `indirmeden izleme de ayni deftere yazilir`() {
        val motor = motor()

        motor.recordWatch(Minutes(25))

        assertEquals(PolicyDecision.Allowed(Minutes(5)), motor.decide(video, izinliKanal))

        motor.recordWatch(Minutes(5))

        assertEquals(
            PolicyDecision.Denied(DenyReason.BUDGET_EXHAUSTED),
            motor.decide(video, izinliKanal),
        )
    }
}
