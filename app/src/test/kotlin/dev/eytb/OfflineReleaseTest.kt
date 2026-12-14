package dev.eytb

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * **Release'te `op offline` yok** (ticket 46) — iddia yorumla değil, **kaynak kümeleriyle**
 * kanıtlanıyor.
 *
 * Neden böyle: "release APK'sında yok" cümlesi bir gün sessizce yanlış olabilir — biri
 * `main`'e bir satır eklerse ya da `debug` dosyasını yanlışlıkla `main`'e taşırsa, bunu
 * yalnız bir APK'yı açıp aramak yakalar. Bekçi burada: `main` ve `release` kümelerinde
 * `offline` op'unun **dispatcher satırı** (`"offline" ->`) bulunamaz, release stub'ında
 * bayrağı yazacak bir `var enabled` yok, ve kalıcılık (SharedPreferences) hiçbir yerde
 * geçmiyor — bayrak süreç ölümünde **kendiliğinden** sıfırlanır.
 */
class OfflineReleaseTest {

    private val app = File(repoRoot(), "app/src")

    @Test
    fun `release ve main kaynak kumelerinde offline op yok`() {
        val debugKumesi = app.resolve("debug/kotlin/dev/eytb/debug/DebugBridge.kt")
        assertTrue(debugKumesi.isFile, "debug köprüsü beklenen yerde değil: $debugKumesi")
        // Kontrol: aynı literal debug'da **var** — yani aşağıdaki yokluk iddiası boş değil.
        assertTrue("\"offline\" ->" in debugKumesi.readText(), "debug köprüsünde op olmalıydı")

        val iddia = kaynaklar(app.resolve("main")) + kaynaklar(app.resolve("release"))
        assertTrue(iddia.isNotEmpty(), "main/release kaynakları bulunamadı")
        iddia.forEach { dosya ->
            assertFalse(
                "\"offline\" ->" in dosya.readText(),
                "release/main'de çevrimdışı op dispatcher'ı olmamalı: $dosya",
            )
        }
    }

    @Test
    fun `release bayragi sabit false ve kalici degil`() {
        val release = app.resolve("release/kotlin/dev/eytb/Offline.kt")
        assertTrue(release.isFile, "release stub'ı beklenen yerde değil: $release")
        val metin = release.readText()
        // `var` olsaydı release'te de yazılabilir bir bayrak olurdu.
        assertFalse(Regex("var\\s+enabled").containsMatchIn(metin), "release'te setter olmamalı")
        assertTrue("val enabled: Boolean = false" in metin, "release bayrağı sabit false olmalı")

        val debug = app.resolve("debug/kotlin/dev/eytb/Offline.kt")
        val debugMetin = debug.readText()
        // Süreç ölümünde sıfırlanır: hiçbir depoya yazılmıyor, hiçbir depodan okunmuyor.
        listOf("SharedPreferences", "getSharedPreferences", "ParentStore", "FileOutput").forEach {
            assertFalse("$it" in debugMetin, "çevrimdışı bayrak kalıcı olmamalı ($it geçiyor)")
        }
    }

    private fun kaynaklar(dizin: File): List<File> =
        dizin.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    /** Gradle testleri `app/` dizininden koşar; kökü yukarı yürüyerek bul. */
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return dir ?: error("repo kökü bulunamadı (settings.gradle.kts)")
    }
}
