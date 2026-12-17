package dev.eytb.playback

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Açılış + seek siyaseti** (2026-12-17): Media3 varsayılanı (1 000 ms oynatma / 2 000 ms
 * yeniden tamponlama, EXACT seek) yerine kısa eşik + en yakın anahtar kare. Ürün sahibi:
 * "basar basmaz açılsın, çubukla atlayınca hemen atlansın".
 */
class PlaybackBufferPolicyTest {

    @Test
    fun `tampon esikleri varsayilandan kisa ve tutarli`() {
        assertEquals(15_000, PlaybackBufferPolicy.MIN_BUFFER_MS)
        assertEquals(50_000, PlaybackBufferPolicy.MAX_BUFFER_MS)
        // Media3 varsayılanları 1 000 / 2 000 ms idi: bu değerler onlardan küçük olmalı.
        assertEquals(500, PlaybackBufferPolicy.BUFFER_FOR_PLAYBACK_MS)
        assertEquals(1_000, PlaybackBufferPolicy.BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS)
        assertTrue(PlaybackBufferPolicy.BUFFER_FOR_PLAYBACK_MS < 1_000)
        assertTrue(PlaybackBufferPolicy.BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS < 2_000)
        assertTrue(PlaybackBufferPolicy.MIN_BUFFER_MS in 1..PlaybackBufferPolicy.MAX_BUFFER_MS)
        assertTrue(
            PlaybackBufferPolicy.BUFFER_FOR_PLAYBACK_MS <=
                PlaybackBufferPolicy.BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
        )
        assertTrue(PlaybackBufferPolicy.PRIORITIZE_TIME_OVER_SIZE_THRESHOLDS)
    }

    @Test
    fun `servis CLOSEST_SYNC seek ve kisa tamponu uygular`() {
        val service = source("PlaybackService.kt")
        assertTrue(".setSeekParameters(SeekParameters.CLOSEST_SYNC)" in service, "seek anahtar kareye")
        assertTrue("DefaultLoadControl.Builder()" in service)
        listOf(
            "PlaybackBufferPolicy.MIN_BUFFER_MS",
            "PlaybackBufferPolicy.MAX_BUFFER_MS",
            "PlaybackBufferPolicy.BUFFER_FOR_PLAYBACK_MS",
            "PlaybackBufferPolicy.BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS",
            "PlaybackBufferPolicy.PRIORITIZE_TIME_OVER_SIZE_THRESHOLDS",
        ).forEach { assertTrue(it in service, "servis kullanmalı: $it") }
        assertFalse("setSeekParameters(SeekParameters.EXACT)" in service)
    }

    private fun source(name: String): String =
        listOf(
            File("src/main/kotlin/dev/eytb/playback/$name"),
            File("playback/src/main/kotlin/dev/eytb/playback/$name"),
        ).firstOrNull { it.isFile }?.readText()
            ?: error("$name bulunamadı (çalışma dizini ${File(".").absolutePath})")
}
