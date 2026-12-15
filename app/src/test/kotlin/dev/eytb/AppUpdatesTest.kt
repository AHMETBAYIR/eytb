/*
 * eytb — GPL-3.0. Ticket 81 cihazsız kanıtı: "Güncellemeleri denetle" (ebeveyn ekranı).
 *
 * Üç iddia: adres/etiket sabit; niyet ACTION_VIEW + https adresi (ağ kodu yok); düğme
 * yalnız PIN arkasındaki ebeveyn ekranında. Cihaz kanıtı (tarayıcının açılması) ayrıdır.
 */

package dev.eytb

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppUpdatesTest {
    private fun source(name: String): String =
        listOf(File("src/main/kotlin/dev/eytb/$name"), File("app/src/main/kotlin/dev/eytb/$name"))
            .firstOrNull { it.isFile }
            ?.readText()
            ?: error("kaynak bulunamadı: $name (çalışma dizini ${File(".").absolutePath})")

    private fun uiDir(): File =
        listOf(File("src/main/kotlin/dev/eytb"), File("app/src/main/kotlin/dev/eytb"))
            .firstOrNull { it.isDirectory }
            ?: error("kaynak dizini bulunamadı (çalışma dizini ${File(".").absolutePath})")

    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return dir ?: error("repo kökü bulunamadı (settings.gradle.kts)")
    }

    @Test
    fun `url ve etiket tam`() {
        assertEquals("https://github.com/AHMETBAYIR/eytb/releases", RELEASES_URL)
        assertTrue(RELEASES_URL.startsWith("https://"), "https olmalı")
        assertFalse(RELEASES_URL.endsWith("/"), "sonda eğik çizgi olmamalı")
        assertEquals("Güncellemeleri denetle", UPDATE_CHECK_LABEL)
    }

    @Test
    fun `niyet ACTION_VIEW ve sabit adresi kullanir`() {
        val target = releaseLinkTarget()
        assertEquals("android.intent.action.VIEW", target.action)
        assertEquals(RELEASES_URL, target.url)

        val updates = source("AppUpdates.kt")
        assertTrue(
            "Intent(Intent.ACTION_VIEW, Uri.parse(target.url))" in updates,
            "niyet ACTION_VIEW + sabit adresten kurulmalı",
        )
        assertTrue("FLAG_ACTIVITY_NEW_TASK" in updates, "etkinlik dışı bağlamda yeni görev bayrağı")
        assertTrue("runCatching" in updates, "tarayıcı yoksa çökmemeli")
    }

    @Test
    fun `dugme yalniz ebeveyn ekraninda`() {
        val parent = source("ParentScreen.kt")
        assertEquals(
            2,
            Regex("""UpdateCheckCard\(\)""").findAll(parent).count(),
            "ParentScreen içinde tanım + tek çağrı olmalı",
        )
        val total =
            uiDir().listFiles { f -> f.name.endsWith(".kt") }!!
                .sumOf { file -> Regex("""UpdateCheckCard\(\)""").findAll(file.readText()).count() }
        assertEquals(2, total, "başka yüzey bu kartı çağırmamalı")

        val root = source("EytbRoot.kt")
        assertEquals(1, Regex("""\bParentScreen\(""").findAll(root).count(), "ParentScreen tek çağrı yeri")
        val gate = root.indexOf("Screen.Parent -> if (unlocked)")
        assertTrue(gate >= 0, "PIN dalı bulunmalı")
        val parentCall = root.indexOf("ParentScreen(")
        assertTrue(parentCall > gate, "ParentScreen yalnız `if (unlocked)` dalının içinde")
    }

    @Test
    fun `guncelleme yolu ag kodu ve kurulum izni icermez`() {
        val updates = source("AppUpdates.kt")
        listOf(
            "java.net",
            "okhttp",
            "OkHttp",
            "HttpURLConnection",
            "HttpFetcher",
            "DownloadManager",
            "WorkManager",
            "REQUEST_INSTALL_PACKAGES",
        ).forEach { forbidden ->
            assertFalse(forbidden in updates, "güncelleme yolunda olmamalı: $forbidden")
        }

        val manifests = repoRoot().resolve("app/src").walkTopDown()
            .filter { it.isFile && it.name == "AndroidManifest.xml" }
            .toList()
        assertTrue(manifests.isNotEmpty(), "manifest bulunmalı")
        manifests.forEach { manifest ->
            assertFalse(
                "REQUEST_INSTALL_PACKAGES" in manifest.readText(),
                "manifest kurulum izni istememeli: ${manifest.path}",
            )
        }
    }
}
