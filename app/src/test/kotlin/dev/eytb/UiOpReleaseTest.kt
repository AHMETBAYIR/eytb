package dev.eytb

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * **`op ui` release'te yok** (ticket 61) — ve iddia yorumla değil, kaynak kümeleriyle
 * kanıtlanıyor; `OfflineReleaseTest` ile aynı gerekçe.
 *
 * İki ayrı şey korunuyor:
 * 1. **Köprü op'u**: `"ui" ->` dispatcher satırı yalnız `app/src/debug`'da bulunur.
 * 2. **Sink**: `app/src/main` derlenen [EytbRoot] iki varyantta da `UiSink` çağırıyor,
 *    dolayısıyla release'te **stub** olmak zorunda. Stub'da alan/referans yoksa
 *    (`mutableStateOf`, `WeakReference`, etkinlik alanı) release APK'sında ekran adı da
 *    etkinlik referansı da taşınmaz.
 *
 * Bu testler bir gün kırmızı olursa: biri debug dosyasını `main`'e taşımış ya da stub'a
 * gerçek bir alan eklemiş demektir — ikisi de "release'te dışa açık yüzey yok" iddiasını
 * bozar.
 */
class UiOpReleaseTest {

    private val app = File(repoRoot(), "app/src")

    @Test
    fun `ui op yalniz debug koprusunde`() {
        val kopru = app.resolve("debug/kotlin/dev/eytb/debug/DebugBridge.kt")
        assertTrue(kopru.isFile, "debug köprüsü beklenen yerde değil: $kopru")
        assertTrue("\"ui\" ->" in kopru.readText(), "debug köprüsünde op olmalıydı")

        val iddia = kaynaklar(app.resolve("main")) + kaynaklar(app.resolve("release"))
        assertTrue(iddia.isNotEmpty(), "main/release kaynakları bulunamadı")
        iddia.forEach { dosya ->
            assertFalse(
                "\"ui\" ->" in dosya.readText(),
                "release/main'de `ui` op dispatcher'ı olmamalı: $dosya",
            )
        }
    }

    @Test
    fun `ui sink release stub alan tutmaz`() {
        val stub = app.resolve("release/kotlin/dev/eytb/UiSink.kt")
        assertTrue(stub.isFile, "release stub'ı beklenen yerde değil: $stub")
        val metin = stub.readText()
        // Etkinlik referansı ve ekran adı yalnız debug sürümünde tutulur.
        listOf("WeakReference", "@Volatile", "mutableStateOf", "private var").forEach {
            assertFalse(it in metin, "release stub'ı alan tutmamalı ($it geçiyor)")
        }
        // Stub gerçekten "yutar": aynı imzalar var, gövde boş.
        listOf("fun setScreen(", "fun screen(", "fun attach(", "fun activity(").forEach {
            assertTrue(it in metin, "stub aynı imzayı taşımalı ($it yok)")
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
