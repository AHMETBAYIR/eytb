package dev.eytb.playback

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Oynatma HTTP varsayılanı: HLS/DASH parça istekleri `Accept-Encoding: identity` taşır
 * (`docs/research/hls-throttling.md`). Saf harita + servis kaynağında kablolama denetimi
 * (servis JVM'de kurulamıyor; desen `BackgroundAudioServiceTest`).
 */
class PlaybackHttpDefaultsTest {

    @Test
    fun `varsayilan istek basligi Accept-Encoding identitydir`() {
        assertEquals("identity", PlaybackHttpDefaults.ACCEPT_ENCODING_IDENTITY)
        assertEquals(mapOf("Accept-Encoding" to "identity"), PlaybackHttpDefaults.DEFAULT_REQUEST_PROPERTIES)
    }

    @Test
    fun `PlaybackService http fabrikasi bu varsayilani uygular`() {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        val file = dir?.let { File(it, "playback/src/main/kotlin/dev/eytb/playback/PlaybackService.kt") }
        assertTrue(file != null && file.isFile, "PlaybackService.kt bulunamadı")
        val service = file!!.readText()
        assertTrue(
            ".setDefaultRequestProperties(PlaybackHttpDefaults.DEFAULT_REQUEST_PROPERTIES)" in service,
            "DefaultHttpDataSource.Factory varsayılan başlığı almalı",
        )
    }
}
