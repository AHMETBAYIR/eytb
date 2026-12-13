package dev.eytb

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * Altyazı dil eşleştirmesi — "rastgele dil açma" yasağının testi.
 *
 * Ticket 16'nın cihaz maddesi: "`tr` parçası olmayan bir video + varsayılan açık → **altyazı
 * çıkmaz** (rastgele dil açılmaz)". Bu kural bir cümle olarak doğru görünür ama uygulanınca
 * sessizce bozulur; kilitli tek şey bu dosya.
 */
class PlayerSubtitleChoiceTest {

    private data class Track(val tag: String?, val auto: Boolean = false)

    private fun best(candidates: List<Track>, wanted: String?) =
        PlayerSubtitleChoice.bestMatch(candidates, wanted, { it.tag }, { it.auto })

    @Test
    fun `temel dil eslesir`() {
        val tr = Track("tr")

        // Cihaz `tr-TR` derken videoda yalnız `tr` olması normaldir.
        assertEquals(tr, best(listOf(Track("en"), tr), "tr-TR"))
        assertEquals(tr, best(listOf(Track("en"), tr), "tr"))
    }

    @Test
    fun `birebir etiket temel dile tercih edilir`() {
        val exact = Track("tr-TR")
        val base = Track("tr")

        assertEquals(exact, best(listOf(base, exact), "tr-TR"))
    }

    @Test
    fun `yazili parca otomatik uretilene tercih edilir`() {
        val authored = Track("tr", auto = false)
        val auto = Track("tr", auto = true)

        assertEquals(authored, best(listOf(auto, authored), "tr"))
    }

    @Test
    fun `uyan dil yoksa hicbir parca secilmez`() {
        // Ticket 16'nın cihaz testi (b): cihaz dili `tr`, videoda yalnız `en` var.
        assertNull(best(listOf(Track("en"), Track("de")), "tr"))
    }

    @Test
    fun `bos tercih hicbir sey secmez`() {
        assertNull(best(listOf(Track("tr")), ""))
        assertNull(best(listOf(Track("tr")), null))
    }

    @Test
    fun `etiketsiz parca eslesmez`() {
        assertNull(best(listOf(Track(null), Track("")), "tr"))
        assertEquals("tr", PlayerSubtitleChoice.baseLanguage("TR-tr"))
    }
}
