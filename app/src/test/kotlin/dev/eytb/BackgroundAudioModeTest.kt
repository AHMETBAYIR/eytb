/*
 * eytb — GPL-3.0. Ticket 84 (ADR-0013): arka planda oynatma düğmesi — yalnız ses.
 *
 * Saf karar tablosu `:playback/BackgroundAudioMode` içinde; burada JVM'de davranış ve
 * kaynak düzeyinde bağlantı kilitleniyor. Android/Media3 taklidi yok.
 */

package dev.eytb

import dev.eytb.playback.BackgroundAction
import dev.eytb.playback.BackgroundAudioMode
import dev.eytb.playback.EnforcementVerdict
import dev.eytb.playback.NotificationButton
import dev.eytb.playback.PlayerExitAction
import dev.eytb.playback.SessionAccountant
import dev.eytb.playback.SessionState
import dev.eytb.playback.VideoEndedAction
import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackgroundAudioModeTest {

    private fun repoFile(relative: String): String {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        val file = dir?.let { File(it, relative) } ?: File(relative)
        assertTrue(file.isFile, "kaynak bulunamadı: ${file.absolutePath}")
        return file.readText()
    }

    @Test
    fun `arka planda dugme varsayilan kapali`() {
        val mode = BackgroundAudioMode()

        assertFalse(mode.active, "düğme varsayılan kapalı olmalı")
        assertFalse(mode.videoDisabled, "varsayılanda görüntü açık")
        assertFalse(mode.backgroundAllowed, "varsayılanda arka plan izni yok")
        assertEquals(PlayerExitAction.StopAndRelease, mode.onLeavePlayer(), "çıkış oynatmayı durdurur")
        assertEquals(
            BackgroundAction.StopAndClearNotification,
            mode.onAppBackgrounded(),
            "arka plana düşünce oynatma durur, bildirim kalkar",
        )
    }

    @Test
    fun `dugme acikken yalniz ses calar`() {
        val mode = BackgroundAudioMode()

        assertTrue(mode.toggle(), "ilk basış açar")
        assertTrue(mode.active)
        assertTrue(mode.videoDisabled, "video izi kapatılır: yalnız ses")
        assertTrue(mode.backgroundAllowed, "uygulama arka plana düşünce oynatma sürer")
        assertEquals(PlayerExitAction.ReleaseConnection, mode.onLeavePlayer(), "çıkış oynatmayı durdurmaz")
        assertEquals(BackgroundAction.KeepPlaying, mode.onAppBackgrounded(), "arka planda ses sürer")
    }

    @Test
    fun `tekrar basinca goruntu geri gelir`() {
        val mode = BackgroundAudioMode()
        mode.toggle()

        assertFalse(mode.toggle(), "ikinci basış kapatır")
        assertFalse(mode.active)
        assertFalse(mode.videoDisabled, "aynı videonun video izi yeniden açılır")
        assertEquals(PlayerExitAction.StopAndRelease, mode.onLeavePlayer(), "kapanınca çıkış yine durdurur")
    }

    @Test
    fun `arka planda ses butceye sayilir`() {
        var billed = 0L
        var now = 1_000L
        val accountant =
            SessionAccountant(
                elapsedNow = { now },
                sink = { millis, _ -> billed += millis },
            )

        // Uygulama arka planda (önplan = false), ses oynuyor: günlük bütçeye sayılır.
        accountant.onState(
            SessionState(
                foreground = false,
                audioPlaying = true,
                channel = ChannelId("UCa"),
            ),
        )
        now += 1_000L
        accountant.tick()

        assertEquals(1_000L, billed, "arka planda çalan ses günlük bütçeye sayılmalı")
    }

    @Test
    fun `butce bitince durur`() {
        val mode = BackgroundAudioMode()
        mode.toggle()

        val verdict = EnforcementVerdict.Denied(DenyReason.BUDGET_EXHAUSTED)
        assertTrue(verdict.stopsPlayback, "bütçe reddi oynatmayı durdurur")

        assertEquals(
            BackgroundAction.StopAndClearNotification,
            mode.onEnforcementStop(),
            "bütçe/pencere bitince oynatma durur ve bildirim kalkar",
        )
        assertFalse(mode.active, "durdurma düğmeyi de sıfırlar")
        assertFalse(mode.videoDisabled)
    }

    @Test
    fun `video bitince durur otomatik oynatma yok`() {
        val mode = BackgroundAudioMode()
        mode.toggle()

        assertEquals(
            VideoEndedAction.StopAndClearNotification,
            mode.onVideoEnded(),
            "arka planda yalnız ses modunda video bitince durur, bildirim kalkar",
        )
        assertFalse(mode.active)

        // Normal modda mevcut davranış (açık kuyruk ilerlemesi) korunur.
        val normal = BackgroundAudioMode()
        assertEquals(VideoEndedAction.Normal, normal.onVideoEnded())
    }

    @Test
    fun `dugme oynatma basina kalici degil`() {
        val mode = BackgroundAudioMode()
        mode.toggle()

        // Yeni video/oynatma başı: bayrak kapalı, video izi açık.
        mode.reset()

        assertFalse(mode.active, "düğme her oynatma için yeniden basılır")
        assertFalse(mode.videoDisabled)
        assertFalse(mode.backgroundAllowed)
    }

    @Test
    fun `bildirimde duraklat ve durdur var`() {
        assertEquals(
            listOf(NotificationButton.PAUSE, NotificationButton.STOP),
            BackgroundAudioMode.NOTIFICATION_BUTTONS,
            "bildirimde duraklat ve durdur eylemleri olmalı",
        )
        assertEquals("Durdur", BackgroundAudioMode.STOP_BUTTON_LABEL)
    }

    @Test
    fun `dugme etiketi ve dokunma hedefi sabit`() {
        assertEquals("Arka planda oynat", BackgroundAudioUi.LABEL)
        assertEquals("Görüntüye dön", BackgroundAudioUi.LABEL_ACTIVE)
        assertEquals(48, BackgroundAudioUi.TOUCH_TARGET_DP)
    }

    @Test
    fun `oynatici dugmesi ve cikis kurali bagli`() {
        val screen = repoFile("app/src/main/kotlin/dev/eytb/EytbPlayerScreen.kt")

        assertTrue("BackgroundAudioButton(" in screen, "oynatıcıda düğme çizilmeli")
        assertTrue("Playback.setVideoTrackDisabled" in screen, "düğme video izini kapatıp açmalı")
        assertTrue("container.backgroundPlaybackAllowed" in screen, "düğme bayrağı PlaybackHolder'a yazmalı")
        assertTrue("connection.release(context)" in screen, "arka planda ses açıkken çıkış yalnız bırakır")
        assertTrue("connection.stopAndRelease(context)" in screen, "kapalıyken çıkış durdurur")
        assertTrue(
            "PlaybackRuntime.nowPlaying?.videoId == videoId" in screen,
            "aynı video yeniden açılınca hazırlama atlanmalı (görüntü düğmeyle geri gelsin)",
        )
    }

    @Test
    fun `playback holder bayragi runtime ile tek kaynak`() {
        val holder = repoFile("app/src/main/kotlin/dev/eytb/PlaybackHolder.kt")

        assertTrue("PlaybackRuntime.backgroundAudioActive" in holder)
        assertTrue("PlaybackRuntime.setBackgroundAudioActive" in holder)
        assertTrue("if (backgroundPlaybackAllowed) return" in holder)
        assertTrue("Playback.ACTION_STOP" in holder)
    }

    @Test
    fun `uygulama arka plana dusunce bayrak korunur`() {
        val app = repoFile("app/src/main/kotlin/dev/eytb/EytbApplication.kt")

        assertTrue("stopPlaybackIfBackgroundDisallowed()" in app, "onStop bayrağı soran yolu çağırmalı")
    }

    @Test
    fun `eski degismezi guncellendi`() {
        val agents = repoFile("AGENTS.md")

        assertFalse(
            agents.contains("Arka planda ses yok"),
            "eski koşulsuz 'arka planda ses yok' ifadesi kalmamalı (ADR-0013)",
        )
        assertTrue(agents.contains("Arka planda ses yalnız"), "yeni kural AGENTS.md'de olmalı")
        assertTrue(agents.contains("Arka planda oynat"), "düğme adı AGENTS.md'de olmalı")
        assertTrue(agents.contains("günlük bütçeye sayılır"), "bütçe kuralı AGENTS.md'de olmalı")
    }
}
