/*
 * eytb — GPL-3.0. Ticket 84 (ADR-0013): arka planda oynatma düğmesi — servis tarafı.
 *
 * Servis bir Android `MediaSessionService`; JVM'de kurulamıyor (bu modülde Robolectric
 * yok). Saf karar `BackgroundAudioMode`'da; burada servis bağlantısı gövde metniyle ve
 * runtime bayrağının dinleyicisiyle kilitleniyor (desen: `ForegroundTeardownTest`).
 */

package dev.eytb.playback

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackgroundAudioServiceTest {

    private fun repoFile(relative: String): String {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        val file = dir?.let { File(it, relative) } ?: File(relative)
        assertTrue(file.isFile, "kaynak bulunamadı: ${file.absolutePath}")
        return file.readText()
    }

    private fun body(source: String, signature: String): String {
        val at = source.indexOf(signature)
        assertTrue(at >= 0, "imza bulunamadı: $signature")
        val open = source.indexOf('{', at)
        assertTrue(open >= 0, "gövde yok: $signature")
        var depth = 0
        for (i in open until source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(open, i + 1)
                }
            }
        }
        error("gövde kapanmadı: $signature")
    }

    private val service by lazy { repoFile("playback/src/main/kotlin/dev/eytb/playback/PlaybackService.kt") }

    @Test
    fun `runtime arka plan sesi oynatma basina sifirlanir`() {
        val seen = mutableListOf<Boolean>()
        val listener: (Boolean) -> Unit = { seen += it }
        try {
            PlaybackRuntime.resetBackgroundAudio()
            PlaybackRuntime.addBackgroundAudioListener(listener)

            PlaybackRuntime.setBackgroundAudioActive(true)
            assertTrue(PlaybackRuntime.backgroundAudioActive, "düğme bayrağı açılır")

            PlaybackRuntime.resetBackgroundAudio()
            assertFalse(PlaybackRuntime.backgroundAudioActive, "yeni oynatma/durdurma bayrağı sıfırlar")
            assertEquals(listOf(true, false), seen, "dinleyici her değişimi görür")
        } finally {
            PlaybackRuntime.removeBackgroundAudioListener(listener)
            PlaybackRuntime.resetBackgroundAudio()
        }
    }

    @Test
    fun `yeni video basinda video izi ve bayrak sifirlanir`() {
        val apply = body(service, "private fun applyResolution(")

        assertTrue(
            "PlaybackRuntime.resetBackgroundAudio()" in apply,
            "her yeni oynatma başında bayrak kapanmalı (oynatma başına)",
        )
        assertTrue(
            "setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)" in apply,
            "yeni oynatmada video izi yeniden açılmalı",
        )
        assertTrue(
            "newPlayback" in apply,
            "kalite değişimi aynı videodur: yalnız yeni oynatma sıfırlar",
        )
        val prepare = body(service, "private fun prepareSingle(")
        assertTrue("newPlayback = option == null" in prepare, "tek video: yeni oynatma kalite değişimi değil")
    }

    @Test
    fun `video bitince durur otomatik oynatma yok`() {
        val ended = body(service, "override fun onPlaybackStateChanged(")

        assertTrue("PlaybackRuntime.backgroundAudioActive" in ended, "bitiş arka plan ses moduna bakmalı")
        assertTrue("stopFunnel(\"video bitti\")" in ended, "arka planda ses modunda bitiş durdurmalı")
        assertTrue(
            "if (PlaybackRuntime.backgroundAudioActive)" in ended,
            "otomatik/kuyruk ilerlemesi arka plan ses modunda çalışmamalı",
        )
    }

    @Test
    fun `butce bitince durur ve bildirim kalkar`() {
        val halt = body(service, "private fun halt(")
        assertTrue("stopFunnel(" in halt, "politika durdurması bildirimi de kaldırmalı (stopFunnel)")
        assertTrue("publishStop(" in halt, "gerekçe denetleyicilere yayınlanmalı")

        val funnel = body(service, "private fun stopFunnel(")
        assertTrue(
            "PlaybackRuntime.resetBackgroundAudio()" in funnel,
            "durdurma hunisi arka plan ses bayrağını sıfırlamalı",
        )
    }

    @Test
    fun `bildirimde duraklat ve durdur eylemi var`() {
        assertTrue("DefaultMediaNotificationProvider" in service)
        assertTrue("getMediaButtons(" in service, "varsayılan oynat/duraklat düğmeleri korunup durdur eklenmeli")
        assertTrue("CommandButton.ICON_STOP" in service, "durdur düğmesi ikonu")
        assertTrue("Playback.ACTION_STOP" in service, "durdur aynı ACTION_STOP komutunu göndermeli")
        assertTrue("BackgroundAudioMode.STOP_BUTTON_LABEL" in service, "durdur etiketi tek kaynaktan")
        assertTrue("setSessionCommand(" in service, "özel komut düğmeye bağlanmalı")
    }

    @Test
    fun `gorev kaldirilinca arka plan sesi surer`() {
        val removed = body(service, "override fun onTaskRemoved(")
        assertTrue("PlaybackRuntime.backgroundAudioActive" in removed, "açıkken görev kaldırma durdurmaz")
        assertTrue("stopFunnel(" in removed, "kapalıyken bugünkü davranış korunur")
    }

    @Test
    fun `video izi kapatma mekanizmasi tek yardimcida`() {
        val playback = repoFile("playback/src/main/kotlin/dev/eytb/playback/Playback.kt")
        val helper = body(playback, "fun setVideoTrackDisabled(")
        assertTrue("C.TRACK_TYPE_VIDEO" in helper, "video izi kapatılır")
        assertTrue("setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, disabled)" in helper, "altyazıyla aynı mekanizma")
    }

    @Test
    fun `supervizor arka planda saymaya devam eder`() {
        val supervisor = repoFile("app/src/main/kotlin/dev/eytb/SessionSupervisor.kt")
        assertTrue(
            "visible || PlaybackRuntime.isPlaying" in supervisor,
            "arka planda ses çalarken süpervizör döngüsü durmamalı",
        )
        val state =
            SessionState(foreground = false, audioPlaying = true, channel = null)
        assertTrue(state.counting, "önplan yoksa bile oynayan ses bütçeye sayılır")
    }
}
