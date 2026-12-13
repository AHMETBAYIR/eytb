package dev.eytb.debug

import dev.eytb.ProfileDeleteTexts
import dev.eytb.policy.ProfileDeletion
import dev.eytb.policy.ProfileId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * **Köprü de son profili silmez** (ticket 44) — ikinci giriş yolu, fail-closed.
 *
 * Kural `:policy`'de; bu test köprünün kendi komut gövdesini ([profileDeleteCommand])
 * sürüyor. İddia iki katlı:
 *
 * 1. son profilde silme fonksiyonu **hiç çağrılmıyor** (kural köprüde de uygulanıyor; bir
 *    gün `AppContainer`'daki kontrol kaldırılsa bile köprü silmez),
 * 2. yanıt "belki silindi" diye okunamıyor: `"deleted":false` + `"outcome"` + gerekçe.
 *
 * `delete` parametresi testte sayacı çeviriyor; gerçekte `container.deleteProfile` veriliyor
 * ve o da aynı kuralı uyguluyor (iki kat, tek kaynak).
 */
class ProfileDeleteBridgeTest {

    private val tek = ProfileId("p-tek")
    private val digeri = ProfileId("p-digeri")

    @Test
    fun `kopru de son profili silmez`() {
        var cagrildi = false
        val json = profileDeleteCommand(
            raw = tek.value,
            profileIds = { listOf(tek) },
            delete = {
                cagrildi = true
                ProfileDeletion.decide(listOf(tek), it)
            },
        )

        assertFalse(cagrildi, "son profilde silme çağrılmamalı")
        assertTrue("\"deleted\":false" in json, json)
        assertTrue("\"outcome\":\"reddedildi-son-profil\"" in json, json)
        assertTrue("\"remaining\":1" in json, json)
        assertTrue(ProfileDeleteTexts.LAST_PROFILE_REASON in json, json)

        // Karşılaştırma: iki profilli durumda aynı komut **siliyor** ve bunu söylüyor.
        // Bu olmadan "köprü reddediyor" iddiası, köprünün hiç silmemesiyle de doğrulanırdı.
        var silinen: ProfileId? = null
        val izinli = profileDeleteCommand(
            raw = digeri.value,
            profileIds = { listOf(tek, digeri) },
            delete = {
                silinen = it
                ProfileDeletion.decide(listOf(tek, digeri), it)
            },
        )
        assertEquals(digeri, silinen)
        assertTrue("\"deleted\":true" in izinli, izinli)
        assertTrue("\"remaining\":1" in izinli, izinli)

        // Eksik kimlik sessiz başarı değil: hata da `deleted:false` taşıyor.
        assertTrue(
            "\"deleted\":false" in profileDeleteCommand(null, { listOf(tek) }, { error("çağrılmamalı") }),
        )
    }
}
