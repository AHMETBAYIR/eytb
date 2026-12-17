package dev.eytb

import androidx.media3.common.Tracks
import dev.eytb.ui.flow.ui.components.videoplayer.settings.PlayerSettingsState
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **"Önce hızlı aç" (ABR) tercihi** (2026-12-17): oynatıcı ayarlarındaki anahtar kalıcı olarak
 * `ParentStore`'da tutulur; açıkken `NewPipeContentSource` HLS master yanıtında seçim
 * yapılmamışken `Otomatik` (`video-auto`) seçer. Kapalıyken davranış değişmez (kodek havuzu).
 */
class PreferAutoQualityTest {

    private fun source(name: String): String =
        listOf(File("src/main/kotlin/dev/eytb/$name"), File("app/src/main/kotlin/dev/eytb/$name"))
            .firstOrNull { it.isFile }?.readText()
            ?: error("kaynak bulunamadı: $name (çalışma dizini ${File(".").absolutePath})")

    @Test
    fun `tercih varsayilan kapali ve state icinden gecer`() {
        val state = PlayerSettingsState.from(
            tracks = Tracks.EMPTY,
            playbackSpeed = 1f,
            isLooping = false,
            preferAutoQuality = true,
        )
        assertTrue(state.preferAutoQuality)
        assertFalse(
            PlayerSettingsState.from(tracks = Tracks.EMPTY, playbackSpeed = 1f, isLooping = false)
                .preferAutoQuality,
            "varsayılan kapalı: kodek öncelikli havuz",
        )
    }

    @Test
    fun `anahtar depoya yazilir - store, container ve oynatici kablolamasi`() {
        val store = source("ParentStore.kt")
        assertTrue("const val KEY_PREFER_AUTO_QUALITY = \"prefer_auto_quality\"" in store)
        assertTrue("fun preferAutoQuality(): Boolean" in store)
        assertTrue("fun savePreferAutoQuality(enabled: Boolean)" in store)
        assertTrue("prefs.getBoolean(KEY_PREFER_AUTO_QUALITY, false)" in store, "varsayılan kapalı")

        val container = source("AppContainer.kt")
        assertTrue("preferAutoDefault = { store.preferAutoQuality() }" in container)

        val screen = source("EytbPlayerScreen.kt")
        assertTrue("container.store.preferAutoQuality()" in screen)
        assertTrue("container.store.savePreferAutoQuality(enabled)" in screen)
        assertTrue("preferAutoQuality = preferAutoQuality" in screen)
        assertTrue("onPreferAutoToggle = { enabled ->" in screen)

        val sheet = source("ui/flow/ui/components/videoplayer/settings/PlayerSettingsSheet.kt")
        assertTrue("onPreferAutoToggle: (Boolean) -> Unit = {}" in sheet)
        assertTrue("onPreferAutoToggle = onPreferAutoToggle" in sheet)

        val main = source("ui/flow/ui/components/videoplayer/settings/PlayerSettingsMainPage.kt")
        assertTrue("title = \"Önce hızlı aç (Otomatik kalite)\"" in main)
        assertTrue("onCheckedChange = onPreferAutoToggle" in main)
        assertEquals(
            1,
            Regex("""onPreferAutoToggle""").findAll(main).count() - 1,
            "ana sayfada tek kullanım (parametre + satır)",
        )
    }
}
