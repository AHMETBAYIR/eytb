package dev.eytb.playback

import java.io.File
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
    fun `servis kablolamasi - hizli cozum, arka plan tercih, iptaller ve canli konum`() {
        val service = source("PlaybackService.kt")
        assertTrue("val stagedFastStart = option == null && PlaybackRuntime.fastStartEnabled" in service)
        assertTrue("resolveSafely(VideoOption.FAST_START_ID)" in service)
        assertTrue("schedulePreferredAfterFast(" in service)
        assertTrue("FastStartPolicy.needsSwitch(" in service)
        assertTrue("FastStartPolicy.shouldApplyPreferred(" in service)
        assertTrue("startPositionOverrideMs = livePositionMs" in service)
        assertTrue("startPositionOverrideMs ?: resolution.startMs" in service)
        // İptaller: yeni hazırlama (kullanıcı kalite seçimi dahil), durdurma, yok etme.
        assertTrue(Regex("""private fun prepareSingle\(args: Bundle\)[\s\S]{0,300}fastSwitchClear\(\)""").containsMatchIn(service))
        assertTrue(Regex("""private fun stopFunnel\(reason: String\)[\s\S]{0,400}fastSwitchClear\(\)""").containsMatchIn(service))
        assertTrue(Regex("""override fun onDestroy\(\)[\s\S]{0,600}fastSwitchClear\(\)""").containsMatchIn(service))
        // Kapalı ayarda eski tek adımlı yol: `resolveSafely(option)`.
        assertTrue("resolveSafely(option)" in service)
    }

    private fun source(name: String): String =
        listOf(
            File("src/main/kotlin/dev/eytb/playback/$name"),
            File("playback/src/main/kotlin/dev/eytb/playback/$name"),
        ).firstOrNull { it.isFile }?.readText()
            ?: error("$name bulunamadı (çalışma dizini ${File(".").absolutePath})")
}
