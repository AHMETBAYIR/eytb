package dev.eytb

import androidx.media3.common.Tracks
import dev.eytb.ui.flow.ui.components.videoplayer.settings.PlayerSettingsState
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **"Önce hızlı aç" tercihi** (2026-12-17, ADR-0038): oynatıcı ayarlarındaki anahtar kalıcı
 * olarak `ParentStore`'da tutulur ve servis köprüsüne (`PlaybackRuntime.fastStartEnabled`)
 * senkronlanır. Açıkken `PlaybackService` önce `VideoOption.FAST_START_ID` ile en hızlı
 * açılan kaynağı uygular, tercih edilen kaynağı arka planda çözüp devralır.
 */
class FastStartSettingTest {

    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return dir ?: error("repo kökü bulunamadı (settings.gradle.kts)")
    }

    private fun source(name: String): String =
        listOf(File("src/main/kotlin/dev/eytb/$name"), File("app/src/main/kotlin/dev/eytb/$name"))
            .firstOrNull { it.isFile }?.readText()
            ?: error("kaynak bulunamadı: $name (çalışma dizini ${File(".").absolutePath})")

    @Test
    fun `tercih varsayilan acik ve state icinden gecer`() {
        val state = PlayerSettingsState.from(
            tracks = Tracks.EMPTY,
            playbackSpeed = 1f,
            isLooping = false,
            fastStartEnabled = true,
        )
        assertTrue(state.fastStartEnabled)
        // 2026-12-17 ürün sahibi: "Önce hızlı aç" varsayılan açık gelsin.
        assertTrue(
            PlayerSettingsState.from(tracks = Tracks.EMPTY, playbackSpeed = 1f, isLooping = false)
                .fastStartEnabled,
            "varsayılan açık: önce hızlı kaynak, sonra tercih edilen kodek",
        )
        assertFalse(
            PlayerSettingsState.from(
                tracks = Tracks.EMPTY,
                playbackSpeed = 1f,
                isLooping = false,
                fastStartEnabled = false,
            ).fastStartEnabled,
            "açıkça kapatılınca kapalı kalır",
        )
    }

    @Test
    fun `anahtar depoya yazilir - store, container, servis koprusu ve oynatici`() {
        val store = source("ParentStore.kt")
        assertTrue("const val KEY_PREFER_AUTO_QUALITY = \"prefer_auto_quality\"" in store)
        assertTrue("fun preferAutoQuality(): Boolean" in store)
        assertTrue("fun savePreferAutoQuality(enabled: Boolean)" in store)
        assertTrue("prefs.getBoolean(KEY_PREFER_AUTO_QUALITY, true)" in store, "varsayılan açık")

        val container = source("AppContainer.kt")
        assertTrue("PlaybackRuntime.fastStartEnabled = store.preferAutoQuality()" in container)
        assertFalse("preferAutoDefault" in container, "eski ABR varsayılanı kancası kaldırıldı")

        val screen = source("EytbPlayerScreen.kt")
        assertTrue("container.store.preferAutoQuality()" in screen)
        assertTrue("container.store.savePreferAutoQuality(enabled)" in screen)
        assertTrue("PlaybackRuntime.fastStartEnabled = enabled" in screen)
        assertTrue("fastStartEnabled = fastStartEnabled" in screen)
        assertTrue("onFastStartToggle = { enabled ->" in screen)

        val sheet = source("ui/flow/ui/components/videoplayer/settings/PlayerSettingsSheet.kt")
        assertTrue("onFastStartToggle: (Boolean) -> Unit = {}" in sheet)
        assertTrue("onFastStartToggle = onFastStartToggle" in sheet)

        val main = source("ui/flow/ui/components/videoplayer/settings/PlayerSettingsMainPage.kt")
        assertTrue("title = \"Önce hızlı aç\"" in main)
        assertTrue("onCheckedChange = onFastStartToggle" in main)
        assertEquals(
            1,
            Regex("""onFastStartToggle""").findAll(main).count() - 1,
            "ana sayfada tek kullanım (parametre + satır)",
        )

        val runtime = File(repoRoot(), "playback/src/main/kotlin/dev/eytb/playback/PlaybackRuntime.kt")
            .readText()
        assertTrue("var fastStartEnabled: Boolean = true" in runtime, "servis köprüsü varsayılanı açık")
    }
}
