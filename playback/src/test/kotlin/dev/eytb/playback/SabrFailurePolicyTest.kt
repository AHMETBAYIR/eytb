package dev.eytb.playback

import java.io.File
import java.io.IOException
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **SABR reddi** kararı (2026-12-16, cihazda "video oynatılmıyor" — `OK9-Q8P6s-s`): SABR bazı
 * videolarda hiç medya vermiyor; okuyucu `sabr: …` hatası fırlatır, servis aynı videoyu SABR'siz
 * bir kez yeniden çözer. Karar saf; kablolama kaynak düzeyinde beklenir.
 */
class SabrFailurePolicyTest {

    @Test
    fun `okuyucu hatasi sarili zincirda da taninir, benzeri degil`() {
        assertTrue(SabrFailurePolicy.isSabrFailure(IOException("sabr: no media")))
        assertTrue(
            SabrFailurePolicy.isSabrFailure(
                IllegalStateException("load failed", IOException("sabr: attestation required")),
            ),
        )
        assertFalse(SabrFailurePolicy.isSabrFailure(null))
        assertFalse(SabrFailurePolicy.isSabrFailure(IOException("Response code: 403")))
        // `IOException` olmayan ya da önekten önce başka şey yazan mesaj sayılmaz.
        assertFalse(SabrFailurePolicy.isSabrFailure(IllegalStateException("sabr: no media")))
        assertFalse(SabrFailurePolicy.isSabrFailure(IOException("önek: sabr: no media")))
    }

    @Test
    fun `karar yalniz sabr yolunda canli olmayanda ve nesil basina bir kez`() {
        assertTrue(SabrFailurePolicy.shouldResolveWithoutSabr(SourcePath.SABR_VOD, true, false, 5L, null))
        assertTrue(SabrFailurePolicy.shouldResolveWithoutSabr(SourcePath.SABR_VOD, true, false, 5L, 4L))
        assertFalse(SabrFailurePolicy.shouldResolveWithoutSabr(SourcePath.HLS_VOD, true, false, 5L, null))
        assertFalse(SabrFailurePolicy.shouldResolveWithoutSabr(SourcePath.SABR_VOD, false, false, 5L, null))
        assertFalse(SabrFailurePolicy.shouldResolveWithoutSabr(SourcePath.SABR_VOD, true, true, 5L, null))
        assertFalse(SabrFailurePolicy.shouldResolveWithoutSabr(SourcePath.SABR_VOD, true, false, 5L, 5L))
    }

    @Test
    fun `servis kablolamasi yerinde - siralamada isinma, sabr, url yenileme, progressive`() {
        val service = serviceSource()
        val warmup = service.indexOf("if (tryRefreshExpiredStreams(httpStatus)) return").let { refresh ->
            service.indexOf("scheduleWarmupRetry(httpStatus, error)").also { require(it >= 0) }
        }
        val sabr = service.indexOf("if (tryResolveWithoutSabr(error)) return")
        val refresh = service.indexOf("if (tryRefreshExpiredStreams(httpStatus)) return")
        val progressive = service.indexOf("if (tryProgressiveFallback()) return")
        assertTrue(warmup in 0 until sabr, "ısınma SABR'den önce: warmup=$warmup sabr=$sabr")
        assertTrue(sabr in 0 until refresh, "SABR reddi URL yenilemeden önce: sabr=$sabr refresh=$refresh")
        assertTrue(refresh in 0 until progressive, "URL yenileme progressive'den önce")
        assertTrue("VideoOption.NO_SABR_ID" in service, "yeniden çözümleme SABR'siz kimlikle istenir")
        assertTrue("noteStreamFailure(VideoId(videoId), SabrFailurePolicy.FAILURE_PATH)" in service, "kaynak reddi hatırlar")
        assertTrue("currentPath = resolution.outcome.sourcePath" in service, "yol her hazırlamada güncellenir")
        assertTrue("currentPath = null" in service, "duran oynatmanın yolu kalmaz")
    }

    private fun serviceSource(): String {
        val candidates = listOf(
            File("src/main/kotlin/dev/eytb/playback/PlaybackService.kt"),
            File("playback/src/main/kotlin/dev/eytb/playback/PlaybackService.kt"),
        )
        return candidates.firstOrNull { it.isFile }?.readText()
            ?: error("PlaybackService.kt bulunamadı (çalışma dizini ${File(".").absolutePath})")
    }
}
