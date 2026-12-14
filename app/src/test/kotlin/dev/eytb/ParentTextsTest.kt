package dev.eytb

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Bütçe metni **tek yerde** (ticket 42): cümle `ParentTexts.BUDGET_COUNTING`'de tanımlı,
 * veli ekranı onu **referansla** basıyor.
 *
 * Neden kaynak taraması: iddia "iki ekran aynı olguyu iki farklı cümleyle anlatmaz". Bir
 * gün biri metni ekrana gömer ve bütçe açıklaması ikiye ayrılırsa, bunu yalnız iki ekranı
 * yan yana açıp okumak yakalardı. Bekçi ucuz: cümlenin `main` kaynaklarında **tek** geçişi
 * olmalı (tanım), ekran ise sabiti kullanmalı.
 */
class ParentTextsTest {

    @Test
    fun `butce aciklamasi tek yerde ve ekran sabiti kullaniyor`() {
        val app = File(repoRoot(), "app/src/main")
        val cumle = "duraklatmak süreyi durdurmaz"

        val gecenler = app.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { cumle in it.readText() }
            .map { it.name }
            .toList()

        // Tanım tek dosyada: metin tutucusu. Ekranda gömülü metin yok.
        assertTrue(
            gecenler == listOf("ParentTexts.kt"),
            "cümle yalnız ParentTexts.kt'de olmalı, bulunanlar: $gecenler",
        )

        // Ve tanım gerçekten kullanılıyor: metni yazıp bağlamamak da bir kopya olurdu.
        val ekran = File(app, "kotlin/dev/eytb/ParentScreen.kt")
        assertTrue(ekran.isFile, "veli ekranı beklenen yerde değil: $ekran")
        val ekranMetni = ekran.readText()
        assertTrue("ParentTexts.BUDGET_COUNTING" in ekranMetni, "veli ekranı sabiti kullanmalı")
        // İkincil renk: bilgi satırı, uyarı değil.
        assertTrue(
            "onSurfaceVariant" in ekranMetni,
            "açıklama ikincil renkte olmalı",
        )
        // Metin iki satırı geçmiyor (kısa cümle) ve sabit — parametre almıyor.
        assertTrue(ParentTexts.BUDGET_COUNTING.length < 90, ParentTexts.BUDGET_COUNTING)
    }

    /** Gradle testleri `app/` dizininden koşar; kökü yukarı yürüyerek bul. */
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return dir ?: error("repo kökü bulunamadı (settings.gradle.kts)")
    }
}
