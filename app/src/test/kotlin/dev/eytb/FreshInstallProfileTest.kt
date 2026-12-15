package dev.eytb

import java.io.File
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Taze kurulumda tek profil**: yalnızca "Varsayılan" (`ProfileId.DEFAULT`, kimlik `default`).
 *
 * Ürün sahibi kuralı (2026-12-15): uygulama ilk yüklendiğinde tek profil olmalı — seçici
 * ("Kim izliyor?") ancak veli ikinci bir profili **elle** eklediğinde çıkar. Ekstra profil
 * otomatik doğmamalı.
 *
 * `ParentStore` Android `SharedPreferences` istediği için JVM testinde doğrudan kurulamıyor;
 * `ProfileDeletePlanTest`/`ResetPlanTest` disiplini: kuralın **yazılı kaynağı** taranır.
 */
class FreshInstallProfileTest {

    private fun appSource(relative: String): String {
        val candidates = listOf(
            "src/main/kotlin/dev/eytb/$relative",
            "app/src/main/kotlin/dev/eytb/$relative",
            "../app/src/main/kotlin/dev/eytb/$relative",
        )
        return candidates.map { File(it) }.firstOrNull { it.isFile }?.readText()
            ?: error("$relative bulunamadı")
    }

    @Test
    fun `taze kurulumda yalniz varsayilan profil tohumlanir`() {
        val store = appSource("ParentStore.kt")

        assertTrue(
            store.contains("editor.putString(KEY_ORDER, default.value)"),
            "göç, ilk kurulumda KEY_ORDER'a yalnız `default` kimliğini yazmalı (tek profil)",
        )
        assertTrue(
            store.contains("const val DEFAULT_NAME = \"Varsayılan\""),
            "varsayılan profilin adı \"Varsayılan\" olmalı",
        )
    }

    @Test
    fun `kurulum akisinda otomatik ikinci profil eklenmez`() {
        // `addProfile` çağıran tek ürün yüzeyi veli ekranındaki "Ekle" düğmesi olmalı;
        // tanıtım / PIN kurulumu / açılış bu çağrıyı yapmamalı.
        assertTrue(
            appSource("ParentScreen.kt").contains("container.addProfile("),
            "veli ekranındaki 'Ekle' düğmesi addProfile çağırmalı",
        )
        for (file in listOf("IntroScreens.kt", "PinScreens.kt", "EytbRoot.kt", "EytbApplication.kt")) {
            assertFalse(
                appSource(file).contains("addProfile("),
                "$file otomatik profil eklememeli — profil yalnız veli ekranından eklenir",
            )
        }
    }

    @Test
    fun `profil secici tek profilde gorunmez`() {
        val root = appSource("EytbRoot.kt")
        assertTrue(
            root.contains("profiles.size > 1"),
            "seçici ('Kim izliyor?') yalnız birden fazla profilde çıkmalı",
        )
    }
}
