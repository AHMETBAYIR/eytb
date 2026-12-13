package dev.eytb.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Ticket 24 — **kanal sınırı**: kanal başına günlük süre tavanı.
 *
 * Sözleşme üç cümlede:
 *
 * 1. **Toplam bütçeden bağımsız.** İkisinden **önce dolan** durdurur; sıra bilinçli
 *    ([PolicyEngine.decideChannel]: allowlist → yapılandırma/saat → tavan → toplam), çünkü
 *    reddin kendisi "hangi sınıra takıldım" sorusunun cevabını taşıyor.
 * 2. **Kanal başına muhasebe.** Tavandan yalnız **o kanaldan** geçen süre düşer; feed'de
 *    gezinme ya da başka kanalın dakikaları tavanı tüketmez (yoksa "bu kanaldan 30 dk"
 *    sözü, kardeşin izlediği dakikalarla sessizce yalan olurdu).
 * 3. **Kapanan şey kanal, uygulama değil.** Tavanı `0` olan bir kanal tamamen kapanır ama
 *    uygulama kilitlenmez (`decideSession` tavana bakmaz): kilit "bütün süre bitti"nin
 *    karşılığıdır, "bu kanal kapalı"nın değil.
 *
 * Kapı tarafı ayrıca önemli: `GatedContentSource.isAllowed` bu kararı kullanıyor, yani
 * tavan dolduğunda kanalın videoları listeden de düşer — yeni bir yol açılmadan (ADR-0001).
 */
class ChannelCapTest {

    private val izinli = ChannelId("kanal-izinli")
    private val diger = ChannelId("kanal-diger")
    private val video = VideoId("video-1")

    private val aksamPenceresi = Window(TimeOfDay(20, 0), TimeOfDay(22, 0))

    private fun profil(
        caps: Map<ChannelId, Minutes> = emptyMap(),
        allowList: AllowList = AllowList(setOf(izinli, diger)),
        budget: Minutes? = Minutes(120),
        window: Window? = aksamPenceresi,
    ) = Profile(
        id = ProfileId.DEFAULT,
        name = "Çocuk",
        position = 0,
        allowList = allowList,
        budget = budget,
        window = window,
        caps = caps,
    )

    private fun motor(
        caps: Map<ChannelId, Minutes> = emptyMap(),
        ledger: BudgetLedger = BudgetLedger(),
        time: FakeTime = FakeTime(),
        allowList: AllowList = AllowList(setOf(izinli, diger)),
        budget: Minutes? = Minutes(120),
    ) = PolicyEngine(
        profile = profil(caps = caps, allowList = allowList, budget = budget),
        ledger = ledger,
        clock = time.clock,
    )

    // ------------------------------------------------------------- tavan altı / üstü

    @Test
    fun `tavan altinda izin verilir ve kalan tavan raporlanir`() {
        val time = FakeTime(monday(20, 30))
        val motor = motor(caps = mapOf(izinli to Minutes(30)), time = time)

        motor.recordWatch(Minutes(20), izinli)

        // Toplam 120'den 20 gitti (100 kaldı), tavan 30'dan 20 gitti (10 kaldı).
        // Dar olan raporlanır: rozet "100 dk" yazıp 10 dakika sonra durmamalı.
        assertEquals(PolicyDecision.Allowed(Minutes(10)), motor.decide(video, izinli))
    }

    @Test
    fun `tavan dolunca o kanal reddedilir`() {
        val time = FakeTime(monday(20, 30))
        val motor = motor(caps = mapOf(izinli to Minutes(30)), time = time)

        motor.recordWatch(Minutes(30), izinli)

        assertEquals(
            PolicyDecision.Denied(DenyReason.CHANNEL_BUDGET),
            motor.decide(video, izinli),
        )
    }

    @Test
    fun `tavan bos olsa da toplam butce dolunca reddedilir`() {
        val time = FakeTime(monday(20, 30))
        val motor = motor(caps = emptyMap(), time = time, budget = Minutes(30))

        motor.recordWatch(Minutes(30))

        assertEquals(
            PolicyDecision.Denied(DenyReason.BUDGET_EXHAUSTED),
            motor.decide(video, izinli),
        )
    }

    @Test
    fun `iki sinir ayni anda dolunca kanal tavani once cevap verir`() {
        val time = FakeTime(monday(20, 30))
        val defter = BudgetLedger()
        val motor = motor(caps = mapOf(izinli to Minutes(30)), ledger = defter, time = time, budget = Minutes(30))

        motor.recordWatch(Minutes(30), izinli)

        // Toplam da tavan da dolu; sıra tavanın (ticket 24: "toplam bütçeden ÖNCE").
        // Reddin metni hangi sınıra takıldığını söyleyebilsin diye sıra sabit.
        assertEquals(
            PolicyDecision.Denied(DenyReason.CHANNEL_BUDGET),
            motor.decide(video, izinli),
        )
    }

    @Test
    fun `tavan sifir o kanali tamamen kapatir`() {
        val motor = motor(caps = mapOf(izinli to Minutes(0)))

        assertEquals(
            PolicyDecision.Denied(DenyReason.CHANNEL_BUDGET),
            motor.decide(video, izinli),
        )
        // Hiç süre geçmeden kapanır; tavan konmamış olan diğer kanal açık kalır.
        assertTrue(motor.decide(video, diger) is PolicyDecision.Allowed)
    }

    @Test
    fun `tavan sifir uygulamayi kilitlemez`() {
        val motor = motor(caps = mapOf(izinli to Minutes(0), diger to Minutes(0)))

        // Kilit kararı kanalsızdır: kanal tavanı uygulamanın tamamını kapatmaz.
        assertTrue(motor.decideSession() is PolicyDecision.Allowed)
        assertEquals(
            PolicyDecision.Denied(DenyReason.CHANNEL_BUDGET),
            motor.decide(video, izinli),
        )
    }

    // ------------------------------------------------------------------ kanal başına

    @Test
    fun `tavan kanal basinadir`() {
        val time = FakeTime(monday(20, 30))
        val motor = motor(caps = mapOf(izinli to Minutes(20)), time = time)

        motor.recordWatch(Minutes(20), izinli)

        assertEquals(
            PolicyDecision.Denied(DenyReason.CHANNEL_BUDGET),
            motor.decide(video, izinli),
        )
        // Diğer kanalın tavanı yok: toplam bütçe 120'den 20 gitti, 100 kaldı.
        assertEquals(PolicyDecision.Allowed(Minutes(100)), motor.decide(video, diger))
    }

    @Test
    fun `kanal bilinmeyen sure tavani tuketmez`() {
        val time = FakeTime(monday(20, 30))
        val motor = motor(caps = mapOf(izinli to Minutes(20)), time = time)

        // Feed'de gezinme: süre toplama yazılır, hiçbir kanala yazılmaz.
        motor.recordWatch(Minutes(20), channel = null)

        assertEquals(PolicyDecision.Allowed(Minutes(20)), motor.decide(video, izinli))
    }

    // ------------------------------------------------------- tavan kalkınca / düşünce

    @Test
    fun `tavan kaldirilinca kanal ayni gun yeniden acilir`() {
        val time = FakeTime(monday(20, 30))
        val defter = BudgetLedger()
        val tavanli = motor(caps = mapOf(izinli to Minutes(30)), ledger = defter, time = time)

        tavanli.recordWatch(Minutes(30), izinli)
        assertEquals(
            PolicyDecision.Denied(DenyReason.CHANNEL_BUDGET),
            tavanli.decide(video, izinli),
        )

        // Ebeveyn tavanı kaldırdı: aynı defter, aynı saat, aynı gün — yeni motor.
        // `:app` her kararda `engine()` kuruyor, yani cihazda da bu yol çalışır.
        // Bekleme yok: Flow'un "limit düşürünce 30 sn bekle" kuralı bilinçli olarak
        // alınmadı (bkz. ticket 24 yorumu); bizde karar anında geçerli.
        val tavansiz = motor(caps = emptyMap(), ledger = defter, time = time)

        assertEquals(PolicyDecision.Allowed(Minutes(90)), tavansiz.decide(video, izinli))
    }

    @Test
    fun `tavan yeni dongude sifirlanir`() {
        val time = FakeTime(monday(20, 30))
        val motor = motor(caps = mapOf(izinli to Minutes(30)), time = time)

        motor.recordWatch(Minutes(30), izinli)
        assertTrue(motor.decide(video, izinli) is PolicyDecision.Denied)

        // Ertesi gün aynı pencere: tavan da yeniden dolu.
        time.goTo(monday(20, 30).plusDays(1))

        assertEquals(PolicyDecision.Allowed(Minutes(30)), motor.decide(video, izinli))
    }

    @Test
    fun `allowlistten cikan kanalin tavani karara girmez`() {
        // Yetim tavan: kanal listeden çıkmış ama tavanı hâlâ taşınıyor (eski/bozuk dosya).
        val profile = profil(
            caps = mapOf(diger to Minutes(0)),
            allowList = AllowList(setOf(izinli)),
        )
        val motor = PolicyEngine(profile, BudgetLedger(), FakeTime().clock)

        assertFalse(diger in profile.activeCaps)
        // Kanal listede olmadığı için red allowlist'ten gelir; yetim tavan konuşmaz.
        assertEquals(
            PolicyDecision.Denied(DenyReason.CHANNEL_NOT_ALLOWED),
            motor.decide(video, diger),
        )
        // Ve kanal geri eklendiğinde eski tavan sürpriz olarak geri gelmez.
        val geriEklendi = PolicyEngine(
            profile.copy(allowList = AllowList(setOf(izinli, diger)), caps = emptyMap()),
            BudgetLedger(),
            FakeTime().clock,
        )
        assertTrue(geriEklendi.decide(video, diger) is PolicyDecision.Allowed)
    }

    @Test
    fun `tavan yapilandirilmamis bütce gibi davranmaz`() {
        val motor = motor(caps = emptyMap(), budget = null)

        // Bütçe yok: fail-closed, tavan da kurtarmaz.
        assertEquals(
            PolicyDecision.Denied(DenyReason.NO_BUDGET_CONFIGURED),
            motor.decide(video, izinli),
        )
    }
}
