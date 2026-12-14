package dev.eytb.debug

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * **`op ui --es text true`** (ticket 69) — kopya doğrulaması için metin düğümleri.
 *
 * Cihazda ölçülen kusur: `op ui` yalnız **eylemli** düğümleri yazdığı için "Kaldığın yerden"
 * gibi bir başlığın ekranda olup olmadığı köprüyle **kanıtlanamıyordu**; ajan `uiautomator
 * dump`a (28 KB, 2 s) düşüyordu. Varsayılan modun sözleşmesi (≤1200 B) değişmiyor: metin
 * modu açıkça isteniyor ve bütçesi ayrı.
 *
 * Buradaki iddiaların hepsi **saf**: Android tipi, `am broadcast`, cihaz yok.
 */
class UiTextModeTest {

    @Test
    fun `text true metin dugumlerini acar`() {
        // `am broadcast --es text true` değeri **String** yollar; `getBooleanExtra` bunu
        // sessizce `false`a düşürürdü — bayrak hiç çalışmazdı.
        listOf("true", "TRUE", " true ", "1", "on").forEach {
            assertTrue(textFlagRequested(it), "açmalıydı: '$it'")
        }
        listOf(null, "", "false", "off", "0", "yes", "evet").forEach {
            assertFalse(textFlagRequested(it), "kapalı kalmalıydı: '$it'")
        }
    }

    @Test
    fun `varsayilan mod yalniz eylemli dugumler`() {
        // Varsayılan: davranış **aynı** — yalnız kendi eylemi olan düğüm (bütçe 1200 B).
        assertTrue(uiInclude(own = true, role = "button", withText = false))
        assertTrue(uiInclude(own = true, role = "text", withText = false))
        assertFalse(uiInclude(own = false, role = "text", withText = false))
    }

    @Test
    fun `text modu duz metni ekler`() {
        assertTrue(uiInclude(own = false, role = "text", withText = true)) // "Kaldığın yerden"
        assertTrue(uiInclude(own = true, role = "button", withText = true))
        // `--text` yalnız `role:text` ekler; kutusuz/etiketsiz bir şey eklemez.
        assertFalse(uiInclude(own = false, role = "button", withText = true))
    }

    @Test
    fun `ayni dugum iki kez yazilmaz`() {
        val k = uiKey("Kaldığın yerden", "text", "0,0,1080,120")
        assertEquals(k, uiKey("Kaldığın yerden", "text", "0,0,1080,120"))
        assertNotEquals(k, uiKey("Kaldığın yerden", "button", "0,0,1080,120"))
        assertNotEquals(k, uiKey("Kaldığın yerden", "text", "0,120,1080,240"))
        // Etiketin içindeki ayırıcı yanlış birleşme üretmesin (etiket + rol + kutu ayrı alan).
        assertNotEquals(uiKey("a", "b", "c"), uiKey("ab", "", "c"))
        val nodes = listOf(k, k, uiKey("Kaldığın yerden", "button", "0,0,1080,120"))
        assertEquals(2, nodes.distinctBy { it }.size)
    }

    @Test
    fun `butce asilirsa kirpma yok hata var`() {
        val hata = uiTooBigJson("feed", bytes = 4123, nodes = 31, limit = 3500)
        assertTrue("cok buyuk" in hata)
        assertTrue("4123" in hata && "3500" in hata, "ölçülen sayı yazılmalı: $hata")
        assertTrue("--es match" in hata, "çağıran daraltmaya yönlendirilmeli: $hata")
        assertTrue("\"nodes\":[]" in hata, "yarım liste dönmemeli: $hata")
        assertFalse('\n' in hata, "tek satır JSON: $hata")
    }

    @Test
    fun `butceler kaynakta sabit`() {
        val köprü = File(repoRoot(), "app/src/debug/kotlin/dev/eytb/debug/DebugBridge.kt").readText()
        // Varsayılan modun sözleşmesi (ticket 61) **değişmedi**; metin modunun bütçesi ayrı.
        assertTrue("UI_JSON_BUDGET = 1200" in köprü, "varsayılan bütçe 1200 B olmalı")
        assertTrue("UI_TEXT_BUDGET = 3500" in köprü, "metin modu bütçesi 3500 B olmalı")
        // Bayrak metin olarak okunmalı: `getBooleanExtra` bir String'de sessizce false döner.
        assertFalse("getBooleanExtra(\"text\"" in köprü, "bayrak metin olarak okunmalı")
    }

    /** Gradle testleri `app/` dizininden koşar; kökü yukarı yürüyerek bul. */
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return dir ?: error("repo kökü bulunamadı (settings.gradle.kts)")
    }
}
