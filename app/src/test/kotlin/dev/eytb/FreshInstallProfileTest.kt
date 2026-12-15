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

    /**
     * **Yeni profil de varsayılanlarla doğar** (saha raporu: PIN var, kanal eklenmiş, ama tek
     * profilde bütçe/pencere tanımsız → "Kurulum tamamlanmamış" kilidi). `addProfile` boş
     * bütçe/pencereyle profil açsaydı ebeveyn kanal eklediği hâlde kilitte kalırdı.
     */
    @Test
    fun `yeni profil varsayilanlarla dogar`() {
        val store = appSource("ParentStore.kt")
        val start = store.indexOf("fun addProfile(name: String)")
        assertTrue(start >= 0, "addProfile bulunamadı")
        val block = store.substring(start, minOf(store.length, start + 1800))
        assertTrue(
            block.contains("putInt(key(id, KEY_BUDGET), DEFAULT_BUDGET_MINUTES)"),
            "yeni profil varsayılan günlük bütçeyle doğmalı",
        )
        assertTrue(
            block.contains("putInt(key(id, KEY_WINDOW_START), DEFAULT_WINDOW_START_HHMM)"),
            "yeni profil varsayılan pencere başlangıcıyla doğmalı",
        )
        assertTrue(
            block.contains("putInt(key(id, KEY_WINDOW_END), DEFAULT_WINDOW_END_HHMM)"),
            "yeni profil varsayılan pencere bitişiyle doğmalı",
        )
    }

    /** PIN kurulu ama bütçe/pencere eksik kalmış bozuk kurulum açılışta onarılır. */
    @Test
    fun `eksik varsayilanlar acilista tamamlanir`() {
        val store = appSource("ParentStore.kt")
        assertTrue(store.contains("ensureProfileDefaults()"), "ParentStore açılışta onarımı çağırmalı")
        assertTrue(
            store.contains("private fun ensureProfileDefaults()"),
            "onarım fonksiyonu bulunmalı",
        )
        assertTrue(
            store.contains("if (!prefs.contains(KEY_PIN_RECORD)) return"),
            "PIN kaydı yoksa (kurulum yapılmamış) onarım dokunmamalı",
        )
    }

    /** Varsayılanlar PIN kaydından **önce** yazılır: arada süreç ölürse yarım kalmaz. */
    @Test
    fun `varsayilanlar pin kaydindan once yazilir`() {
        val holder = appSource("PinHolder.kt")
        val budgetAt = holder.indexOf("saveBudget(ParentStore.DEFAULT_BUDGET)")
        val windowAt = holder.indexOf("saveWindow(ParentStore.DEFAULT_WINDOW)")
        val pinAt = holder.indexOf("c.store.savePin(result.record)")
        assertTrue(budgetAt >= 0 && windowAt >= 0 && pinAt >= 0, "completeSetup adımları bulunamadı")
        assertTrue(budgetAt < pinAt, "günlük bütçe PIN kaydından önce yazılmalı")
        assertTrue(windowAt < pinAt, "program penceresi PIN kaydından önce yazılmalı")
    }
}
