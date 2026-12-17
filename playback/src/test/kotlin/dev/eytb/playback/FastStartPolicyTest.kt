package dev.eytb.playback

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Akıcı geçiş politikası** (2026-12-17, ADR-0038) — hızlı başlangıç sonrası tercih
 * edilen kaynağa ya da elle seçilen kodek/çözünürlüğe geçiş. Ürün sahibi kuralı:
 * **"geçilecek akış tamamen hazır olmadan diğer akış düşmesin"**. Hedef ikinci sessiz
 * oynatıcıyla ortak önbelleğe indirilir; mevcut akış ancak hedef `READY` + önde
 * [FastStartPolicy.PRELOAD_AHEAD_MS] tampon olunca değiştirilir.
 */
class FastStartPolicyTest {

    @Test
    fun `farkli yol ya da secenek gecis gerektirir - ayni kaynak tekrar hazirlanmaz`() {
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
        assertFalse(
            FastStartPolicy.shouldApplyPreferred(
                pending = true, generationMatches = true, videoMatches = true,
                fastStillSelected = false, isLive = false,
            ),
        )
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
    fun `on-yukleme karari - hedef hazir olmadan mevcut akis birakilmaz`() {
        // Sessiz oynatıcı henüz READY değil: hedef yeterli tamponu olsa bile bekle.
        assertEquals(
            FastStartPolicy.PreloadVerdict.WAIT,
            FastStartPolicy.preloadVerdict(
                standbyReady = false, hasError = false,
                bufferedAheadMs = 9_000L, waitedMs = 0L,
            ),
        )
        // Hata varsa bekleme yok.
        assertEquals(
            FastStartPolicy.PreloadVerdict.FAILED,
            FastStartPolicy.preloadVerdict(
                standbyReady = true, hasError = true,
                bufferedAheadMs = 9_000L, waitedMs = 0L,
            ),
        )
        // READY ama aktif konumun önünde yeterli önbellek yok: bekle.
        assertEquals(
            FastStartPolicy.PreloadVerdict.WAIT,
            FastStartPolicy.preloadVerdict(
                standbyReady = true, hasError = false,
                bufferedAheadMs = FastStartPolicy.PRELOAD_AHEAD_MS - 1L,
                waitedMs = 0L,
            ),
        )
        // READY + önde yeterli tampon → geçilebilir.
        assertEquals(
            FastStartPolicy.PreloadVerdict.READY,
            FastStartPolicy.preloadVerdict(
                standbyReady = true, hasError = false,
                bufferedAheadMs = FastStartPolicy.PRELOAD_AHEAD_MS,
                waitedMs = 0L,
            ),
        )
        // Zaman aşımı: hedef hâlâ hazır değilse vazgeç.
        assertEquals(
            FastStartPolicy.PreloadVerdict.WAIT,
            FastStartPolicy.preloadVerdict(
                standbyReady = false, hasError = false,
                bufferedAheadMs = 0L,
                waitedMs = FastStartPolicy.PRELOAD_TIMEOUT_MS - 1L,
            ),
        )
        assertEquals(
            FastStartPolicy.PreloadVerdict.TIMEOUT,
            FastStartPolicy.preloadVerdict(
                standbyReady = false, hasError = false,
                bufferedAheadMs = 0L,
                waitedMs = FastStartPolicy.PRELOAD_TIMEOUT_MS,
            ),
        )
        // READY + tampon tamamsa zaman aşımına rağmen geçilir (hazır olan hedef bırakılmaz).
        assertEquals(
            FastStartPolicy.PreloadVerdict.READY,
            FastStartPolicy.preloadVerdict(
                standbyReady = true, hasError = false,
                bufferedAheadMs = FastStartPolicy.PRELOAD_AHEAD_MS,
                waitedMs = FastStartPolicy.PRELOAD_TIMEOUT_MS,
            ),
        )
    }

    @Test
    fun `sabr zaman tabanli seek konumu kodlanir ve cozulur`() {
        val t = 267_382L
        val fake = SabrSeekPosition.of(t)
        assertEquals(t, SabrSeekPosition.targetMs(fake))
        assertEquals(t, SabrSeekPosition.timeMs(fake))
        // Devam baytı (artık) tam seek noktası değil ama zaman korunur.
        val resumed = fake + 1_234L
        assertEquals(null, SabrSeekPosition.targetMs(resumed))
        assertEquals(t, SabrSeekPosition.timeMs(resumed))
        // Sahte olmayan akışın başı: zaman yok, eski bayt yolu.
        assertEquals(null, SabrSeekPosition.timeMs(0L))
        assertEquals(null, SabrSeekPosition.targetMs(917_935L))
        // Extractor'a verilen konum: sahte konumda 0 (MP4 atom durumunu sıfırla), normalde aynı.
        assertEquals(0L, SabrSeekPosition.seekPositionFor(fake))
        assertEquals(0L, SabrSeekPosition.seekPositionFor(resumed))
        assertEquals(917_935L, SabrSeekPosition.seekPositionFor(917_935L))
    }

    @Test
    fun `sabr tercihi icin ayni yukseklikte h264 alternatif secilir`() {
        val options = listOf(
            dev.eytb.gate.VideoOption("video-95", 720, "avc1.64001F", 2_000_000),
            dev.eytb.gate.VideoOption("video-398", 720, "av01.0.05M.08", 1_200_000),
            dev.eytb.gate.VideoOption("video-94", 480, "avc1.4D401E", 900_000),
        )
        assertEquals("video-95", FastStartPolicy.preloadableAlternative(options, "video-398")?.id)
        val onlySabr = listOf(
            dev.eytb.gate.VideoOption("video-398", 720, "av01.0.05M.08", 1_200_000),
            dev.eytb.gate.VideoOption("video-94", 480, "avc1.4D401E", 900_000),
        )
        assertEquals(null, FastStartPolicy.preloadableAlternative(onlySabr, "video-398"))
        assertEquals(null, FastStartPolicy.preloadableAlternative(options, null))
    }

    @Test
    fun `servis kablolamasi - hedef on-yukleme, ortak onbellek ve mevcut akis korunur`() {
        val service = source("PlaybackService.kt")
        assertTrue("val stagedFastStart = option == null && PlaybackRuntime.fastStartEnabled" in service)
        assertTrue("resolveSafely(VideoOption.FAST_START_ID)" in service)
        assertTrue("schedulePreferredAfterFast(" in service)
        assertTrue("FastStartPolicy.needsSwitch(" in service)
        assertTrue("FastStartPolicy.shouldApplyPreferred(" in service)
        assertTrue("FastStartPolicy.preloadVerdict(" in service)
        assertTrue("startPositionOverrideMs ?: resolution.startMs" in service)
        // Hedef ikinci sessiz oynatıcıyla önbelleğe iner; mevcut akış finishPreloadReady'ye kadar kalır.
        assertTrue("private fun startPreload(" in service)
        assertTrue("startPreload(" in service)
        assertTrue("PreloadMode.FAST_HANDOVER" in service)
        assertTrue("PreloadMode.MANUAL_QUALITY" in service)
        assertTrue("private fun ensurePreloadPlayer()" in service)
        assertTrue("standby.playWhenReady = true" in service)
        assertTrue("standby.volume = 0f" in service)
        assertTrue("/* handleAudioFocus= */ false" in service)
        assertTrue("sources.build(resolution.streams, item)" in service)
        assertTrue("private fun finishPreloadReady(" in service)
        assertTrue("private fun finishPreloadFailure(" in service)
        assertTrue("FastStartPolicy.PreloadVerdict.READY ->" in service)
        assertTrue("startPositionOverrideMs = livePositionMs" in service)
        assertTrue("fastHandover = keepPlayWhenReady" in service)
        // Ortak önbellek: SimpleCache + CacheDataSource + yazma sink'i; tembel kurulum (ana thread disk yok).
        assertTrue("SimpleCache(" in service)
        assertTrue("CacheDataSource.Factory()" in service)
        assertTrue("setCacheWriteDataSinkFactory(CacheDataSink.Factory().setCache(cache))" in service)
        assertTrue("LeastRecentlyUsedCacheEvictor(MEDIA_CACHE_MAX_BYTES)" in service)
        assertTrue("obtainCacheDataSourceFactory(" in service)
        assertTrue("val streams: VideoStreams" in service)
        // SABR ortak HTTP önbelleğini kullanmaz; zaman tabanlı seek (sahte seek konumu) ile
        // doğrudan akıcı maske yolundan geçer.
        assertTrue("resolution.isLive || resolution.streams.sabr != null" in service)
        // Hızlı başlangıçta SABR hedefi doğrudan uygulanmaz: alternatif H.264 ön-yüklenir
        // ya da hızlı akış kalır (donma yok); SABR yalnız elle seçimde zaman-seek ile.
        assertTrue("FastStartPolicy.preloadableAlternative(" in service)
        assertTrue("onPreferredAlternativeAfterFast(" in service)
        assertTrue("SABR için ön-yüklenebilir alternatif yok" in service)
        assertTrue("SABR hedefi yerine alternatif çözülüyor" in service)
        assertTrue("hızlı başlangıç kaynağı çözülemedi" in service)
        assertTrue("hızlı başlangıç ağ hatası (" in service)
        assertTrue("SabrSeekPosition.extractors(" in source("StreamSources.kt"))
        val sabr = source("SabrDataSource.kt")
        assertTrue("SabrSeekPosition.targetMs(dataSpec.position)" in sabr)
        assertTrue("SabrSeekPosition.timeMs(dataSpec.position)" in sabr)
        assertTrue("continue=\${reader != null}" in sabr)
        // Devam açılışı mevcut okuyucuyu sürdürür (Flow paylaşılan tamponu gibi).
        assertTrue("else if (reader != null)" in sabr)
        assertTrue("mediaCache?.release()" in service)
        // Maske ve temizleme sözleşmesi.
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
    fun `elle kalite ve kodek degisimi de on-yukleme ile akici - canli konum ve duraklatma korunur`() {
        val service = source("PlaybackService.kt")
        // Elle kalite/kodek seçimi (option != null) eski oynatma sürerken çözülür; uygulama
        // anındaki canlı konum alınır (tıklama anındaki eski konum geri sarmaz).
        assertTrue("option != null &&" in service)
        assertTrue("currentVideoId == videoId &&" in service)
        assertTrue("val liveSwitchMs =\n                    if (sameVideoLive) exo?.currentPosition?.coerceAtLeast(0L) else null" in service)
        assertTrue("startPositionOverrideMs = liveSwitchMs" in service)
        assertTrue("startPositionOverrideMs = livePositionMs" in service)
        assertTrue("mode = PreloadMode.MANUAL_QUALITY" in service)
        assertTrue("smoothSwitch = liveSwitchMs != null && effectivePlayWhenReady" in service)
        // Çözümleme sırasında kullanıcı duraklat/oynat yaptıysa şu anki istek korunur.
        assertTrue("if (sameVideoLive) exo?.playWhenReady ?: playWhenReady else playWhenReady" in service)
        // install → applyResolution akıcı maskeyi iletir (SABR gibi ön-yüklenemeyen hedefler).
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
