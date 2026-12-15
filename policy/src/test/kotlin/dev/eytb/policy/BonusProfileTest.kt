package dev.eytb.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Bugünlük ek süre (ADR-0030) — saf kural. */
class BonusProfileTest {

    private fun profile(budget: Minutes?) =
        Profile(
            id = ProfileId("p"),
            name = "Deniz",
            position = 0,
            allowList = AllowList.EMPTY,
            budget = budget,
            window = null,
        )

    @Test
    fun `ek sure butceye eklenir, ozgun profil degismez`() {
        val original = profile(Minutes(120))
        assertEquals(Minutes(135), original.withBonus(Minutes(15)).budget)
        assertEquals(Minutes(120), original.budget, "veri sınıfı kopyası — özgün değişmez")
    }

    @Test
    fun `butcesi olmayan profilde ek sure etkisiz - fail-closed`() {
        assertNull(profile(null).withBonus(Minutes(30)).budget)
    }

    @Test
    fun `sifir ek sure etkisiz`() {
        assertEquals(Minutes(60), profile(Minutes(60)).withBonus(Minutes.ZERO).budget)
    }
}
