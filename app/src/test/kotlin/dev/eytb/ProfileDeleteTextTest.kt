package dev.eytb

import dev.eytb.policy.ProfileDeletion
import dev.eytb.policy.ProfileId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * **Sayarak onaylama** (ADR-0006) ticket 44'ten sonra da çalışıyor — regresyon testi.
 *
 * Ticket 44 silmeyi son profilde kapatıyor; bu testin iddiası "kapatırken **silmeyi**
 * kapatmadım": iki profilli durumda karar hâlâ `Allowed`, ve onay cümlesi kaybı sayıyla
 * söylüyor ("34 sa 12 dk, 118 kayıt, 3 liste"). Aksi hâlde düzeltme, veri kaybını önlerken
 * silme özelliğini de götürmüş olurdu — bu bir düzeltme değil, yeni bir kayıp.
 */
class ProfileDeleteTextTest {

    private val ayse = ProfileId("p-ayse")
    private val deniz = ProfileId("p-deniz")

    @Test
    fun `sayarak onaylama silinebilir profilde calisir`() {
        // İki profil: silme izinli, yani diyalog bu durumda açılıp sayaçları gösterecek.
        assertEquals(ProfileDeletion.Allowed(ayse), ProfileDeletion.decide(listOf(ayse, deniz), ayse))

        assertEquals(
            "34 sa 12 dk kullanım, 118 geçmiş kaydı, 3 liste, 2 indirme silinecek. " +
                "Bu işlem geri alınamaz.",
            ProfileDeleteTexts.confirmation(
                spentLabel = "34 sa 12 dk",
                historyCount = 118,
                playlistCount = 3,
                downloadCount = 2,
            ),
        )

        // Reddin cümlesi **tek**: spec'teki metin, düğmenin altında ve reddedilen denemeden
        // sonra aynı. "Silinemez" tek başına hata gibi okunurdu.
        assertEquals("En az bir profil gerekli.", ProfileDeleteTexts.LAST_PROFILE_REASON)
        assertTrue(ProfileDeleteTexts.confirmation("12 dk", 0, 0, 0).startsWith("12 dk kullanım, 0 geçmiş kaydı"))
    }
}
