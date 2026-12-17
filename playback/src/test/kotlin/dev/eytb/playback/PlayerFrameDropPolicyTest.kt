package dev.eytb.playback

import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Kare düşürme eşiği** (ADR-0039, 2026-12-17): Media3 1.11'in 15 ms geç-kalma tahminli
 * decoder girdisi düşürme optimizasyonu kapalıdır (`C.TIME_UNSET`). Cihazda zero-touch
 * 720p HLS oynatmada temiz ölçüm: varsayılan %1,16 düşen kare → kapalı %0,0.
 */
class PlayerFrameDropPolicyTest {

    @Test
    fun `decoder girdisi gec tahmin dusurmesi kapatilir`() {
        val source = repoFile(
            "playback/src/main/kotlin/dev/eytb/playback/LegacySubtitleRenderersFactory.kt",
        ).readText()
        assertTrue("experimentalSetLateThresholdToDropDecoderInputUs(C.TIME_UNSET)" in source)
        assertTrue("C.TIME_UNSET" in source)
        assertTrue("Kare düşürme eşiği" in source)
        assertTrue("ADR-0039" in source)
        // Altyazı legacy yolu ayarı korunur (ticket 34).
        assertTrue("experimentalSetLegacyDecodingEnabled(true)" in source)
    }

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return File(dir ?: error("repo kökü yok"), relative)
    }
}
