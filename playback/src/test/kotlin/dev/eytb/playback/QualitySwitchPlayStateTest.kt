/*
 * Kaynak: Flow (GPL-3.0), player/media/MediaLoader.kt:195-209 (`exoPlayer.playWhenReady =
 * playWhenReady` — yeniden yükleme oynatma isteğini devralır).
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.playback

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Kalite değişimi **oynatma isteğini çalmaz** — saf kural testi.
 *
 * Cihazda kanıtı ekran görüntüsüyle okunamaz ("duraklatılmış videoda kalite değiştirdim ve
 * kendiliğinden başlamadı" bir anlık görüntüde görünmez), o yüzden kural burada pinlendi.
 */
class QualitySwitchPlayStateTest {

    @Test
    fun `kalite degisimi duraklatilmis videoyu baslatmaz`() {
        // Cihazdaki arıza: duraklatılmış video, kalite değişiminde kendiliğinden oynamaya
        // başlıyordu. İstek anındaki `playWhenReady = false` **aynısıyla** geri gelmeli.
        assertFalse(QualitySwitch.echoPlayWhenReady(currentlyPlaying = false, isQualityChange = true))
    }

    @Test
    fun `oynayan video kalite degisiminde oynamaya devam eder`() {
        // Tersi yönde bozulmamalı: oynayan videoda kalite değişimi onu duraklatmamalı.
        assertTrue(QualitySwitch.echoPlayWhenReady(currentlyPlaying = true, isQualityChange = true))
    }

    @Test
    fun `yeni video her zaman oynar`() {
        // Kalite değişimi **değil**: duraklatılmış bir videodan başka videoya geçmek
        // oynatmayı başlatır (duraklatma o videoya aitti, sonrakine değil).
        assertTrue(QualitySwitch.echoPlayWhenReady(currentlyPlaying = false, isQualityChange = false))
        assertTrue(QualitySwitch.echoPlayWhenReady(currentlyPlaying = true, isQualityChange = false))
    }
}
