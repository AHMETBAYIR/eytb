package dev.eytb.playback

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Hızlı başlangıç → tercih edilen kaynağa geçiş** kararı (2026-12-17, ADR-0038).
 * Video önce en hızlı açılan seçimle başlar; tercih edilen kaynak arka planda çözülüp
 * oynatma başlayınca aynı konumdan devralır. Döngü yok, kullanıcı seçimi ezilmez.
 */
class FastStartPolicyTest {

    @Test
    fun `farkli yol ya da secenek geçis gerektirir - ayni kaynak tekrar hazirlanmaz`() {
        assertTrue(FastStartPolicy.needsSwitch(SourcePath.HLS_VOD, "video-93", SourcePath.SABR_VOD, "video-243"))
        assertTrue(FastStartPolicy.needsSwitch(SourcePath.DASH_MERGED, "video-95", SourcePath.DASH_MERGED, "video-398"))
        assertTrue(FastStartPolicy.needsSwitch(SourcePath.PROGRESSIVE_SINGLE, null, SourcePath.HLS_VOD, null))
        assertFalse(FastStartPolicy.needsSwitch(SourcePath.DASH_MERGED, "video-398", SourcePath.DASH_MERGED, "video-398"))
        assertFalse(FastStartPolicy.needsSwitch(SourcePath.HLS_VOD, "video-95", SourcePath.HLS_VOD, "video-95"))
    }

    @Test
    fun `gecis yalniz bekleyen is ayni nesil - video ve hizli kaynak dururken ve canli degilken`() {
        assertTrue(
            FastStartPolicy.shouldApplyPreferred(
                pending = true, generationMatches = true, videoMatches = true,
                fastStillSelected = true, isLive = false,
            ),
        )
        // Kullanıcı arada başka kalite seçti → hızlı kaynak artık seçili değil.
        assertFalse(
            FastStartPolicy.shouldApplyPreferred(
                pending = true, generationMatches = true, videoMatches = true,
                fastStillSelected = false, isLive = false,
            ),
        )
        // Yeni hazırlama (başka video / tekrar dene) nesli değiştirdi.
        assertFalse(
            FastStartPolicy.shouldApplyPreferred(
                pending = true, generationMatches = false, videoMatches = true,
                fastStillSelected = true, isLive = false,
            ),
        )
        assertFalse(
            FastStartPolicy.shouldApplyPreferred(
                pending = true, generationMatches = true, videoMatches = false,
                fastStillSelected = true, isLive = false,
            ),
        )
        assertFalse(
            FastStartPolicy.shouldApplyPreferred(
                pending = true, generationMatches = true, videoMatches = true,
                fastStillSelected = true, isLive = true,
            ),
        )
        assertFalse(
            FastStartPolicy.shouldApplyPreferred(
                pending = false, generationMatches = true, videoMatches = true,
                fastStillSelected = true, isLive = false,
            ),
        )
    }

    @Test
    fun `gecis karari - duraklatilmis hemen, oynarken saglikli tampon ve isinma sonrasi`() {
        // Kullanıcı duraklattı: oynatma yokken kaynak değişimi kesinti yaratmaz.
        assertEquals(
            FastStartPolicy.HandoverReadiness.APPLY_PAUSED,
            FastStartPolicy.handoverReadiness(
                playWhenReady = false, isPlaying = false, isReady = false,
                settledMs = 0L, bufferAheadMs = 0L, waitedMs = 0L,
            ),
        )
        // Oynatma hazır değil / başlamadı: bekle, tavan dolunca vazgeç.
        assertEquals(
            FastStartPolicy.HandoverReadiness.WAIT,
            FastStartPolicy.handoverReadiness(
                playWhenReady = true, isPlaying = false, isReady = false,
                settledMs = 5_000L, bufferAheadMs = 5_000L, waitedMs = 0L,
            ),
        )
        assertEquals(
            FastStartPolicy.HandoverReadiness.GIVE_UP,
            FastStartPolicy.handoverReadiness(
                playWhenReady = true, isPlaying = false, isReady = false,
                settledMs = 5_000L, bufferAheadMs = 5_000L,
                waitedMs = FastStartPolicy.WAIT_PLAY_TIMEOUT_MS,
            ),
        )
        // Oynuyor ama tercih yeni çözüldü (ısınma oturmadı) → bekle.
        assertEquals(
            FastStartPolicy.HandoverReadiness.WAIT,
            FastStartPolicy.handoverReadiness(
                playWhenReady = true, isPlaying = true, isReady = true,
                settledMs = FastStartPolicy.PREFERRED_SETTLE_MS - 1L,
                bufferAheadMs = FastStartPolicy.MIN_BUFFER_AHEAD_MS,
                waitedMs = 0L,
            ),
        )
        // Isınma oturdu ama önde yeterli tampon yok → bekle.
        assertEquals(
            FastStartPolicy.HandoverReadiness.WAIT,
            FastStartPolicy.handoverReadiness(
                playWhenReady = true, isPlaying = true, isReady = true,
                settledMs = FastStartPolicy.PREFERRED_SETTLE_MS,
                bufferAheadMs = FastStartPolicy.MIN_BUFFER_AHEAD_MS - 1L,
                waitedMs = 0L,
            ),
        )
        // İkisi de tamam → oynarken uygula.
        assertEquals(
            FastStartPolicy.HandoverReadiness.APPLY_PLAYING,
            FastStartPolicy.handoverReadiness(
                playWhenReady = true, isPlaying = true, isReady = true,
                settledMs = FastStartPolicy.PREFERRED_SETTLE_MS,
                bufferAheadMs = FastStartPolicy.MIN_BUFFER_AHEAD_MS,
                waitedMs = 0L,
            ),
        )
        // Ağ yavaş diye tampon eşiği hiç dolmazsa tavan sonunda yine uygula (vazgeçme yok).
        assertEquals(
            FastStartPolicy.HandoverReadiness.APPLY_PLAYING,
            FastStartPolicy.handoverReadiness(
                playWhenReady = true, isPlaying = true, isReady = true,
                settledMs = FastStartPolicy.PREFERRED_SETTLE_MS,
                bufferAheadMs = 0L,
                waitedMs = FastStartPolicy.WAIT_PLAY_TIMEOUT_MS,
            ),
        )
    }

    @Test
    fun `servis kablolamasi - hizli cozum, arka plan tercih, iptaller ve canli konum`() {
        val service = source("PlaybackService.kt")
        assertTrue("val stagedFastStart = option == null && PlaybackRuntime.fastStartEnabled" in service)
        assertTrue("resolveSafely(VideoOption.FAST_START_ID)" in service)
        assertTrue("schedulePreferredAfterFast(" in service)
        assertTrue("FastStartPolicy.needsSwitch(" in service)
        assertTrue("FastStartPolicy.shouldApplyPreferred(" in service)
        assertTrue("startPositionOverrideMs = livePositionMs" in service)
        assertTrue("startPositionOverrideMs ?: resolution.startMs" in service)
        // Sessiz devir teslim (2026-12-17): karar policy'de, maske + READY'da temizleme serviste.
        assertTrue("FastStartPolicy.handoverReadiness(" in service)
        assertTrue("fastHandover = keepPlayWhenReady" in service)
        assertTrue("PlaybackRuntime.publishFastHandover(true)" in service)
        assertTrue("PlaybackRuntime.publishFastHandover(false)" in service)
        assertTrue("PlaybackRuntime.fastHandover" in service)
        // İptaller: yeni hazırlama (kullanıcı kalite seçimi dahil), durdurma, yok etme.
        assertTrue(Regex("""private fun prepareSingle\(args: Bundle\)[\s\S]{0,300}fastSwitchClear\(\)""").containsMatchIn(service))
        assertTrue(Regex("""private fun stopFunnel\(reason: String\)[\s\S]{0,400}fastSwitchClear\(\)""").containsMatchIn(service))
        assertTrue(Regex("""override fun onDestroy\(\)[\s\S]{0,600}fastSwitchClear\(\)""").containsMatchIn(service))
        // Kapalı ayarda eski tek adımlı yol: `resolveSafely(option)`.
        assertTrue("resolveSafely(option)" in service)

        // Arayüz: geçiş sırasında eski kareyi koru, tampon ikonu/oynat-durdur ikonu yakıp söndürme.
        val app = repoFile("app/src/main/kotlin/dev/eytb/EytbPlayerScreen.kt").readText()
        assertTrue("setKeepContentOnPlayerReset(true)" in app, "PlayerView geçişte eski kareyi korumalı")
        assertTrue("PlaybackRuntime.fastHandover" in app, "arayüz geçiş maskesini okumalı")
        assertTrue(
            "PlaybackRuntime.fastHandover && player.playWhenReady && state != Player.STATE_ENDED" in app,
            "maske yalnız oynatma isteği açıkken uygulanmalı",
        )
        assertTrue("isPlaying = player.isPlaying || smoothHandover" in app)
    }

    @Test
    fun `elle kalite ve kodek degisimi de akici - canli konum, maske ve duraklatma korunur`() {
        val service = source("PlaybackService.kt")
        // Elle kalite/kodek seçimi (option != null) eski oynatma sürerken çözülür; uygulama
        // anındaki canlı konum alınır (tıklama anındaki eski konum geri sarmaz).
        assertTrue("option != null &&" in service)
        assertTrue("currentVideoId == videoId &&" in service)
        assertTrue("val liveSwitchMs =\n                    if (sameVideoLive) exo?.currentPosition?.coerceAtLeast(0L) else null" in service)
        assertTrue("startPositionOverrideMs = liveSwitchMs" in service)
        assertTrue("smoothSwitch = liveSwitchMs != null && effectivePlayWhenReady" in service)
        // Çözümleme sırasında kullanıcı duraklat/oynat yaptıysa şu anki istek korunur.
        assertTrue("if (sameVideoLive) exo?.playWhenReady ?: playWhenReady else playWhenReady" in service)
        // install → applyResolution akıcı maskeyi iletir.
        assertTrue("fastHandover = smoothSwitch" in service)

        val app = repoFile("app/src/main/kotlin/dev/eytb/EytbPlayerScreen.kt").readText()
        // Rozet eski 360p Format'ta kalmasın: seçenek + Tracks yoklamada tazelenir.
        assertTrue("val freshTracks = player.currentTracks" in app)
        assertTrue("if (freshTracks != tracks) tracks = freshTracks" in app)
        assertTrue("preparedQuality = PlaybackRuntime.preparedQuality" in app)
        assertTrue(
            "preparedQuality?.takeIf { quality -> quality.videoId == currentMediaId() }" in app,
            "kalite listesi seçili medya öğesine bağlı kalmalı",
        )
    }

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return File(dir ?: error("repo kökü yok"), relative)
    }

    private fun source(name: String): String =
        listOf(
            File("src/main/kotlin/dev/eytb/playback/$name"),
            File("playback/src/main/kotlin/dev/eytb/playback/$name"),
        ).firstOrNull { it.isFile }?.readText()
            ?: error("$name bulunamadı (çalışma dizini ${File(".").absolutePath})")
}
