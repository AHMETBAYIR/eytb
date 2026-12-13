package dev.eytb.policy

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * **Son profil silinemez** (ticket 44) — kural `:policy`'de, emülatörsüz.
 *
 * Testin iddiası iki yönlü: tek profilde silme **reddediliyor** (ve ret sessiz başarı gibi
 * görünmüyor) ve iki profilde silme **eskisi gibi çalışıyor**. İkincisi olmadan "kuralı
 * ekledim" iddiası, silmeyi tamamen kapatmakla da doğrulanabilirdi — o bir düzeltme değil,
 * yeni bir kayıp olurdu.
 */
class ProfileDeletionTest {

    private val ayse = ProfileId("p-ayse")
    private val deniz = ProfileId("p-deniz")

    @Test
    fun `son profil silinemez`() {
        val karar = ProfileDeletion.decide(listOf(ayse), ayse)

        assertEquals(ProfileDeletion.RefusedLastProfile(ayse), karar)
        // Ret **karar** olarak dönüyor: istisna yok, `deleted` diye bir yanlış okuma yok.
        assertFalse(karar is ProfileDeletion.Allowed)
        assertEquals("reddedildi-son-profil", karar.outcome)
        // Boş liste de silmeye izin vermez: "hiç profil yok" hâli bir onay değil.
        assertTrue(ProfileDeletion.decide(emptyList(), ayse) is ProfileDeletion.NotFound)
    }

    @Test
    fun `iki profilden biri silinebilir`() {
        val karar = ProfileDeletion.decide(listOf(ayse, deniz), deniz)

        assertEquals(ProfileDeletion.Allowed(deniz), karar)
        assertEquals("silindi", karar.outcome)
        // Aynı liste üzerinde iki ayrı hedef: birini silmek diğerini etkilemez.
        assertEquals(ProfileDeletion.Allowed(ayse), ProfileDeletion.decide(listOf(ayse, deniz), ayse))
        // Yinelenen kimlik iki profil değildir: `p, p` tek profildir, silinemez.
        assertEquals(
            ProfileDeletion.RefusedLastProfile(ayse),
            ProfileDeletion.decide(listOf(ayse, ayse), ayse),
        )
    }
}
