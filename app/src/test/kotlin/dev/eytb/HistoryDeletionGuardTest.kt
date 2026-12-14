package dev.eytb

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * **Geçmiş silme yalnız ebeveyne ait** (AGENTS.md — "Geçmiş silme ebeveyndir") — iddia
 * yorumla değil, **kaynakla** kanıtlanıyor; `UiOpReleaseTest` ile aynı gerekçe.
 *
 * Bir kez bozuldu: `HistoryTab` "Temizle", kaydırarak silme ve uzun basarak silme
 * taşıyordu. Karar (commit `1f1a63b`) koddan 45 dakika sonra geldi ve o ekran
 * güncellenmedi; kod denetimi buldu. Bekçi iki şey tutar:
 *
 * 1. çocuk sekmesinin **kodunda** silme yüzeyi yok — yorumlar ayıklandıktan sonra bakılır,
 *    çünkü gerekçe yorumda yazılı, kural kodda aranır;
 * 2. silme çağrısını yapan her `@Composable` dosya yalnız `ParentScreen.kt`.
 *
 * Depo zinciri (`AppContainer.deleteHistory` / `HistoryHolder` / `WatchStore`) bilinçli
 * bırakıldı: UI yüzü olmayan bir depo yöntemi kuralı bozmaz; tek kullanıcıları debug
 * köprüsü. Holder'lar `@Composable` olmadığı için 2. test zincir silinse de değişmez.
 */
class HistoryDeletionGuardTest {

    private val app = File(repoRoot(), "app/src/main/kotlin/dev/eytb")

    /** Silme yüzeyi belirteçleri — kodda (yorumda değil) geçmemeli. */
    private val belirtecler =
        listOf(
            "deleteHistory",
            "restoreHistory",
            "clearHistory",
            "HistorySwipeToDelete",
            "onLongClick",
            "onDelete",
            "\"Temizle\"",
            "Geri al",
            "AlertDialog",
            "Snackbar",
        )

    private val cagri = Regex("\\.(deleteHistory|restoreHistory|clearHistory)\\(")

    @Test
    fun `gecmis sekmesi silme eylemi tasimaz`() {
        val tab = app.resolve("HistoryTab.kt")
        assertTrue(tab.isFile, "Geçmiş sekmesi beklenen yerde değil: $tab")
        val kod = yorumlariAyikla(tab.readText())
        // Kontrol: ayıklama kodu yemiyor — satır çizimi kalmalı.
        assertTrue("HistoryRow(" in kod, "yorum ayıklama kodu yememeli (HistoryRow çağrısı kalmalı)")
        belirtecler.forEach {
            assertFalse(it in kod, "Geçmiş sekmesi silme yüzeyi taşımamalı ($it) — AGENTS.md")
        }
    }

    @Test
    fun `gecmis silmeyi yalniz ebeveyn ekrani cagirir`() {
        val kaynaklar = app.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(kaynaklar.size > 100, "kaynaklar bulunamadı (${kaynaklar.size} dosya)")

        // Kontrol: ebeveyn ekranı temizlemeyi **gerçekten** çağırıyor — yokluk iddiası boş değil.
        val ebeveyn = yorumlariAyikla(app.resolve("ParentScreen.kt").readText())
        assertTrue("container.clearHistory()" in ebeveyn, "ebeveyn ekranı temizlemeyi çağırmalı")

        val cagiranlar =
            kaynaklar
                .filter { "@Composable" in it.readText() }
                .filter { cagri.containsMatchIn(yorumlariAyikla(it.readText())) }
                .map { it.name }
                .sorted()
        assertEquals(
            listOf("ParentScreen.kt"),
            cagiranlar,
            "geçmiş silme çağrısı yalnız ebeveyn ekranında olabilir (AGENTS.md)",
        )
    }

    /** `/* … */` bloklarını ve `//` satır sonlarını atar — gerekçeler yorumda, kural kodda. */
    private fun yorumlariAyikla(metin: String): String =
        metin
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("//[^\\n]*"), "")

    /** Gradle testleri `app/` dizininden koşar; kökü yukarı yürüyerek bul. */
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return dir ?: error("repo kökü bulunamadı (settings.gradle.kts)")
    }
}
