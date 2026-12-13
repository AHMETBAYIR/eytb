package dev.eytb.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ADR-0006: her çocuk bir **profil**; allowlist, bütçe ve pencere profil başına.
 * Tek ebeveyn PIN'i hepsini yönetir, profiller arası geçiş şifresizdir.
 *
 * Bu dosyanın tek iddiası şu: **biri diğerini etkilemez.** Defter tek örnek (paylaşılan
 * mali durum), motor profil başına; ayrım defterin anahtarında (`BudgetKey.profile`)
 * duruyorsa doğrudur. Anahtar profili taşımasa çocuklar birbirinin süresini tüketirdi —
 * ve bu, ebeveynin "Ayşe 30 dakika" ayarını sessizce yalan yapardı.
 */
class ProfileIsolationTest {

    private val ayse = ProfileId("p-ayse")
    private val deniz = ProfileId("p-deniz")

    private val izinli = ChannelId("kanal-ayse")
    private val sadeceDeniz = ChannelId("kanal-deniz")

    private val aksam = Window(TimeOfDay(20, 0), TimeOfDay(22, 0))
    private val sabah = Window(TimeOfDay(7, 0), TimeOfDay(9, 0))

    private fun profil(
        id: ProfileId,
        name: String,
        allowList: AllowList = AllowList(setOf(izinli)),
        budget: Minutes? = Minutes(30),
        window: Window? = aksam,
        position: Int = 0,
    ) = Profile(
        id = id,
        name = name,
        position = position,
        allowList = allowList,
        budget = budget,
        window = window,
    )

    @Test
    fun `iki profil birbirinin suresini gormez`() {
        // Tek defter: uygulamada tek defter var, ayrımı profil anahtarı yapar.
        val defter = BudgetLedger()
        val time = FakeTime()
        val ayseMotoru = PolicyEngine(profil(ayse, "Ayşe"), defter, time.clock)
        val denizMotoru = PolicyEngine(
            profil(deniz, "Deniz", budget = Minutes(60)),
            defter,
            time.clock,
        )

        ayseMotoru.recordWatch(Minutes(30), izinli)
        time.advance(java.time.Duration.ofMinutes(10))

        // Ayşe bütçesini bitirdi; Deniz'in 60 dakikası yerinde.
        assertEquals(
            PolicyDecision.Denied(DenyReason.BUDGET_EXHAUSTED),
            ayseMotoru.decide(VideoId("v1"), izinli),
        )
        assertEquals(
            PolicyDecision.Allowed(Minutes(60)),
            denizMotoru.decide(VideoId("v1"), izinli),
        )
        assertEquals(Minutes(30), ayseMotoru.usage().total)
        assertEquals(Minutes.ZERO, denizMotoru.usage().total)
    }

    @Test
    fun `iki profil ayri allowlist tasir`() {
        val defter = BudgetLedger()
        val time = FakeTime()
        val ayseMotoru = PolicyEngine(profil(ayse, "Ayşe"), defter, time.clock)
        val denizMotoru = PolicyEngine(
            profil(deniz, "Deniz", allowList = AllowList(setOf(izinli, sadeceDeniz))),
            defter,
            time.clock,
        )

        assertEquals(
            PolicyDecision.Denied(DenyReason.CHANNEL_NOT_ALLOWED),
            ayseMotoru.decide(VideoId("v1"), sadeceDeniz),
        )
        assertTrue(denizMotoru.decide(VideoId("v1"), sadeceDeniz) is PolicyDecision.Allowed)
    }

    @Test
    fun `iki profil ayri program penceresi tasir`() {
        val defter = BudgetLedger()
        val time = FakeTime(monday(8, 0))
        val ayseMotoru = PolicyEngine(profil(ayse, "Ayşe"), defter, time.clock)
        val denizMotoru = PolicyEngine(
            profil(deniz, "Deniz", window = sabah),
            defter,
            time.clock,
        )

        // Sabah 08:00: Deniz'in penceresi açık, Ayşe'nin (20:00–22:00) kapalı.
        assertEquals(
            PolicyDecision.Denied(DenyReason.OUTSIDE_SCHEDULE),
            ayseMotoru.decide(VideoId("v1"), izinli),
        )
        assertTrue(denizMotoru.decide(VideoId("v1"), izinli) is PolicyDecision.Allowed)

        // Akşam 20:30: roller döner — bütçeler değil, pencereler konuşuyor.
        time.goTo(monday(20, 30))
        assertTrue(ayseMotoru.decide(VideoId("v1"), izinli) is PolicyDecision.Allowed)
        assertEquals(
            PolicyDecision.Denied(DenyReason.OUTSIDE_SCHEDULE),
            denizMotoru.decide(VideoId("v1"), izinli),
        )
    }

    @Test
    fun `pencere farki butce dongusunu de ayirir`() {
        // İki profilin döngüsü farklı ana çıpalanır: biri 07:00'de, diğeri 20:00'de sıfırlanır.
        val defter = BudgetLedger()
        val time = FakeTime(monday(8, 0))
        val ayseMotoru = PolicyEngine(profil(ayse, "Ayşe"), defter, time.clock)
        val denizMotoru = PolicyEngine(profil(deniz, "Deniz", window = sabah), defter, time.clock)

        ayseMotoru.recordWatch(Minutes(10))
        denizMotoru.recordWatch(Minutes(5))

        assertFalse(ayseMotoru.usage().cycleStart == denizMotoru.usage().cycleStart)
        assertEquals(Minutes(10), ayseMotoru.usage().total)
        assertEquals(Minutes(5), denizMotoru.usage().total)
    }

    @Test
    fun `bir profilin kanal kullanimi digerine yazilmaz`() {
        val defter = BudgetLedger()
        val time = FakeTime()
        val ayseMotoru = PolicyEngine(profil(ayse, "Ayşe"), defter, time.clock)
        val denizMotoru = PolicyEngine(profil(deniz, "Deniz"), defter, time.clock)

        ayseMotoru.recordWatch(Minutes(7), izinli)
        denizMotoru.recordWatch(Minutes(3), izinli)

        assertEquals(mapOf(izinli to Minutes(7)), ayseMotoru.usage().perChannel)
        assertEquals(mapOf(izinli to Minutes(3)), denizMotoru.usage().perChannel)
    }

    @Test
    fun `profil silinince dakikalari miras kalmaz`() {
        val defter = BudgetLedger()
        val time = FakeTime()
        val ayseMotoru = PolicyEngine(profil(ayse, "Ayşe"), defter, time.clock)

        ayseMotoru.recordWatch(Minutes(12), izinli)
        assertTrue(ayse in defter.profiles())

        defter.clear(ayse)

        assertFalse(ayse in defter.profiles())
        assertEquals(Minutes.ZERO, ayseMotoru.usage().total)
        assertEquals(emptyMap<ChannelId, Minutes>(), ayseMotoru.usage().perChannel)
    }
}
