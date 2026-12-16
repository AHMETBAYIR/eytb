/*
 * eytb — GPL-3.0. Ticket 81 + ADR-0034 cihazsız kanıtı: elle tetiklenen uygulama içi
 * güncelleyici. Sabit adres/etiket, PIN arkasındaki tek yüzey, manifest izni + yalnız
 * `updates/` dizinini açan FileProvider, ağ/doğrulama/kurulum parçaları ve arka plan
 * bileşeni olmaması kaynak düzeyinde doğrulanır.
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

    private fun mainManifest(): String =
        repoRoot().resolve("app/src/main/AndroidManifest.xml").readText()

    @Test
    fun `sabitler ve API adresi tam`() {
        assertEquals(
            "https://api.github.com/repos/AHMETBAYIR/eytb/releases/latest",
            LATEST_RELEASE_API_URL,
        )
        assertEquals("Güncellemeleri denetle", UPDATE_CHECK_LABEL)
        assertEquals("Güncellemeler", UPDATE_SECTION_TITLE)
    }

    @Test
    fun `kart yalniz ebeveyn ekraninda ve container ile cagrilir`() {
        val parent = source("ParentScreen.kt")
        assertEquals(
            1,
            Regex("""UpdateCheckCard\(container\)""").findAll(parent).count(),
            "tek çağrı positional container ile olmalı",
        )
        assertEquals(
            2,
            Regex("""UpdateCheckCard\(""").findAll(parent).count(),
            "ParentScreen içinde tanım + tek çağrı olmalı",
        )
        val total =
            uiDir().listFiles { f -> f.name.endsWith(".kt") }!!
                .sumOf { file -> Regex("""UpdateCheckCard\(""").findAll(file.readText()).count() }
        assertEquals(2, total, "başka yüzey bu kartı çağırmamalı")

        val root = source("EytbRoot.kt")
        assertEquals(1, Regex("""\bParentScreen\(""").findAll(root).count(), "ParentScreen tek çağrı yeri")
        val gate = root.indexOf("Screen.Parent -> if (unlocked)")
        assertTrue(gate >= 0, "PIN dalı bulunmalı")
        val parentCall = root.indexOf("ParentScreen(")
        assertTrue(parentCall > gate, "ParentScreen yalnız `if (unlocked)` dalının içinde")
    }

    @Test
    fun `eski tarayici acma yolu kaldirildi`() {
        val updates = source("AppUpdates.kt")
        val parent = source("ParentScreen.kt")
        assertFalse("openReleases" in updates, "eski tarayıcı açma yolu kaldırılmalı")
        assertFalse("openReleases" in parent, "kart artık openReleases çağırmamalı")
        val total =
            uiDir().listFiles { f -> f.name.endsWith(".kt") }!!
                .sumOf { file -> Regex("""openReleases""").findAll(file.readText()).count() }
        assertEquals(0, total, "openReleases hiçbir yüzeyde kalmamalı")
    }

    @Test
    fun `manifest kurulum izni ve updates FileProvider bildirir`() {
        val manifest = mainManifest()
        assertTrue(
            "android.permission.REQUEST_INSTALL_PACKAGES" in manifest,
            "elle güncelleme için kurulum izni bildirilmeli",
        )
        assertTrue(
            "android:authorities=\"\${applicationId}.files.updates\"" in manifest ||
                "android:authorities=\"${'$'}{applicationId}.files.updates\"" in manifest,
            "updates FileProvider yetkisi tanımlı olmalı",
        )
        assertTrue("@xml/update_paths" in manifest, "update_paths.xml bağlanmalı")
        assertTrue("@xml/crash_paths" in manifest, "crash provider değişmeden kalmalı")

        val updatesProvider = manifest.substringAfter("${'$'}{applicationId}.files.updates")
            .substringBefore("</provider>")
        assertTrue("android:exported=\"false\"" in updatesProvider, "provider dışa kapalı olmalı")
        assertTrue(
            "android:grantUriPermissions=\"true\"" in updatesProvider ||
                "grantUriPermissions=\"true\"" in manifest,
            "URI izni verilebilmeli",
        )

        // **Ayrı sınıf zorunlu**: aynı sınıf (androidx.core.content.FileProvider) iki
        // authority ile bildirilirse Android ikisini tek ContentProviderRecord'da
        // birleştiriyor ve "authority ... does not match the one of the contentProvider:
        // dev.eytb.files.crash" SecurityException'ı atıyor (2026-12-16 cihaz kanıtı).
        val allProviders = Regex("""<provider[\s\S]*?</provider>""").findAll(manifest).toList()
        val updatesBlock = allProviders.firstOrNull { "files.updates" in it.value }
        assertTrue(updatesBlock != null, "updates provider bloğu bulunmalı")
        assertTrue(
            "android:name=\".UpdateFileProvider\"" in updatesBlock!!.value ||
                "dev.eytb.UpdateFileProvider" in updatesBlock.value,
            "updates provider kendi sınıfını kullanmalı (FileProvider sınıfı iki authority ile bildirilemez)",
        )
        assertFalse(
            "android:name=\"androidx.core.content.FileProvider\"" in updatesBlock.value,
            "updates provider, crash provider'ıyla aynı sınıfı kullanmamalı",
        )
        val crashBlock = allProviders.firstOrNull { "files.crash" in it.value }
        assertTrue(crashBlock != null && "androidx.core.content.FileProvider" in crashBlock.value)
        val providerClass = source("UpdateFileProvider.kt")
        assertTrue("class UpdateFileProvider : FileProvider()" in providerClass)

        val paths = repoRoot().resolve("app/src/main/res/xml/update_paths.xml")
        assertTrue(paths.isFile, "res/xml/update_paths.xml bulunmalı")
        val xml = paths.readText()
        assertTrue("path=\"updates/\"" in xml, "yalnız updates/ dizini açılmalı")
        assertFalse("crash" in xml, "crash dizini update provider'ına açılmamalı")
    }

    @Test
    fun `ag istegi sabit API ve basliklarla yapilir`() {
        val updates = source("AppUpdates.kt")
        assertTrue("LATEST_RELEASE_API_URL" in updates)
        assertTrue("\"Accept\" to listOf(\"application/vnd.github+json\")" in updates)
        assertTrue("\"X-GitHub-Api-Version\" to listOf(\"2022-11-28\")" in updates)
        assertTrue("\"User-Agent\" to listOf(\"eytb/\$currentVersion\")" in updates)
        assertTrue("User-Agent" in updates && "eytb/" in updates)
        assertTrue("connectTimeout = 20_000" in updates)
        assertTrue("readTimeout = 60_000" in updates)
        assertTrue("Accept-Encoding" in updates && "identity" in updates)
        assertTrue("16 * 1024" in updates, "16 KB akış tamponu kullanılmalı")
        assertTrue("HttpURLConnection" in updates)
        assertTrue("parseSha256Sums" in updates)
        assertTrue("verifySha256" in updates)
        assertTrue("SHA256SUMS" in updates)
        assertTrue("UPDATE_SHA_MISMATCH" in updates)
        assertTrue("verifySignerMatchesInstalled" in updates)
        assertTrue("GET_SIGNING_CERTIFICATES" in updates)
        assertTrue("GET_SIGNATURES" in updates)
    }

    @Test
    fun `kurulum izni ve FileProvider akisi kaynakta`() {
        val updates = source("AppUpdates.kt")
        assertTrue("ClipData.newRawUri" in updates, "seçiciye URI izni ClipData ile taşınmalı")
        listOf(
            "canRequestPackageInstalls",
            "Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES",
            "Settings.ACTION_APPLICATION_DETAILS_SETTINGS",
            "FLAG_GRANT_READ_URI_PERMISSION",
            "Intent.FLAG_ACTIVITY_NEW_TASK",
            "application/vnd.android.package-archive",
            "FileProvider.getUriForFile",
            "UPDATE_AUTHORITY_SUFFIX",
            "InstallOutcome.NeedPermission",
            "InstallOutcome.Started",
            "openInstallPermissionSettings",
        ).forEach { marker ->
            assertTrue(marker in updates, "AppUpdates.kt içinde olmalı: $marker")
        }
        val logic = source("UpdateLogic.kt")
        assertTrue("RELEASE_DOWNLOAD_PREFIX" in logic)
        assertTrue("/AHMETBAYIR/eytb/releases/download/" in logic)
        assertTrue("\"github.com\"" in logic)
        assertTrue("https" in logic)
    }

    @Test
    fun `guncelleyicide arka plan bileseni yok`() {
        val updates = source("AppUpdates.kt")
        val logic = source("UpdateLogic.kt")
        val install = source("UpdateInstall.kt")
        listOf(
            "WorkManager",
            "JobScheduler",
            "JobService",
            "BootReceiver",
            "AlarmManager",
            "DownloadManager",
            "BroadcastReceiver",
        ).forEach { forbidden ->
            assertFalse(forbidden in updates, "güncelleme yolunda olmamalı: $forbidden")
            assertFalse(forbidden in logic, "güncelleme mantığında olmamalı: $forbidden")
            assertFalse(forbidden in install, "indirme/kurulum akışında olmamalı: $forbidden")
        }
        val parent = source("ParentScreen.kt")
        assertTrue("checkForUpdate(container.fetcher" in parent)
        listOf("downloadApk(", "withContext(Dispatchers.IO)", "installApk(context, file)").forEach {
            assertTrue(it in install, "indirme/kurulum akışı tek yerde olmalı (UpdateInstall.kt): $it")
        }
        assertTrue("UpdateInstaller(context, container.fetcher)" in parent, "kart akışı paylaşmalı")
        assertFalse("downloadApk(" in parent, "kartın kendi indirme kopyası olmamalı")
    }

    @Test
    fun `gunluk guncelleme denetimi ve popup kablolamasi yerinde`() {
        val logic = source("UpdateLogic.kt")
        assertTrue("updateCheckDue(" in logic)
        assertTrue("updatePromptDue(" in logic)

        val store = source("ParentStore.kt")
        assertTrue("KEY_UPDATE_CHECK_DAY = \"update_check_day\"" in store)
        assertTrue("KEY_UPDATE_PROMPT_DAY = \"update_prompt_day\"" in store)
        assertTrue("fun updateCheckDay(" in store)
        assertTrue("fun saveUpdateCheckDay(" in store)
        assertTrue("fun updatePromptDay(" in store)
        assertTrue("fun saveUpdatePromptDay(" in store)

        val container = source("AppContainer.kt")
        assertTrue("var pendingUpdate: UpdateInfo?" in container)
        assertTrue("fun startDailyUpdateCheck()" in container)
        assertTrue("updateCheckDue(store.updateCheckDay(), today)" in container)
        assertTrue("checkForUpdate(fetcher, currentVersionName(context))" in container)
        assertTrue("updatePromptDue(store.updatePromptDay(), today)" in container)
        assertTrue("fun dismissUpdatePrompt()" in container)
        assertTrue("Offline.enabled" in container, "çevrimdışı bayrağı denetimi atlamalı")

        val app = source("EytbApplication.kt")
        assertTrue(
            Regex("""startDailyUpdateCheck\(\)""").findAll(app).count() >= 2,
            "açılış + öne gelme kenarında tetiklenmeli",
        )

        val root = source("EytbRoot.kt")
        assertTrue("container.pendingUpdate?.let" in root)
        assertTrue("UpdatePromptDialog(container, info)" in root)

        val install = source("UpdateInstall.kt")
        val prompt = source("UpdatePrompt.kt")
        listOf(
            "UpdateInstaller(context, container.fetcher)",
            "InstallStateContent(installer = installer, scope = scope)",
            "dismissUpdatePrompt()",
            "AlertDialog(",
        ).forEach { marker -> assertTrue(marker in prompt, "UpdatePrompt.kt içinde olmalı: $marker") }
        // İzin/indirme/kurulum çağrıları popup'a kopyalanmaz; tek sahibi UpdateInstall.kt.
        listOf("canRequestPackageInstalls", "openInstallPermissionSettings").forEach {
            assertTrue(it in install, "UpdateInstall.kt içinde olmalı: $it")
        }
    }

    @Test
    fun `indirme akisi tek kopya - iki yuzey ayni sahibi kullanir`() {
        val owners =
            uiDir().listFiles().orEmpty()
                .filter { it.isFile && it.name.endsWith(".kt") }
                // Tanım (`fun downloadApk(`) AppUpdates.kt'tadır; sayılan **çağrı** yeridir.
                .filter { "downloadApk(" in it.readText().replace("fun downloadApk(", "") }
                .map { it.name }
        assertEquals(listOf("UpdateInstall.kt"), owners, "indirme akışı yalnız UpdateInstall.kt'ta olmalı")
        val shared = "InstallStateContent(installer = installer, scope = scope)"
        assertTrue(shared in source("ParentScreen.kt"), "kart akışın çizimini paylaşmalı")
        assertTrue(shared in source("UpdatePrompt.kt"), "popup akışın çizimini paylaşmalı")
    }
}
