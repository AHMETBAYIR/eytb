package dev.eytb.playback

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 403 ısınma tekrarı kararı: URL yenilemeden önce aynı medya bir kez denenir, döngü yok.
 * Servis JVM'de kurulamadığı için bağlantı gövde metniyle denetlenir (desen:
 * `BackgroundAudioServiceTest`).
 */
class WarmupRetryPolicyTest {

    @Test
    fun `403, 404, 410 isinma tekrarina girer`() {
        for (status in listOf(403, 404, 410)) {
            assertTrue(
                WarmupRetryPolicy.shouldWarmupRetry(status, isLive = false, generation = 7, retriedGeneration = null),
                "HTTP $status önce tekrar denenmeliydi",
            )
        }
    }

    @Test
    fun `5xx, ag yoklugu ve bilinmeyen durum isinma tekrarina girmez`() {
        for (status in listOf(null, 0, 408, 429, 500, 502, 503)) {
            assertFalse(
                WarmupRetryPolicy.shouldWarmupRetry(status, isLive = false, generation = 7, retriedGeneration = null),
            )
        }
    }

    @Test
    fun `canli yayinda isinma tekrari yok`() {
        assertFalse(
            WarmupRetryPolicy.shouldWarmupRetry(403, isLive = true, generation = 7, retriedGeneration = null),
        )
    }

    @Test
    fun `ayni nesilde ikinci kez isinma tekrari yok - yeni nesil sifirlar`() {
        assertFalse(
            WarmupRetryPolicy.shouldWarmupRetry(403, isLive = false, generation = 7, retriedGeneration = 7),
        )
        assertTrue(
            WarmupRetryPolicy.shouldWarmupRetry(403, isLive = false, generation = 8, retriedGeneration = 7),
        )
    }

    @Test
    fun `iki parametreli kisayol canli olmayan icin ayni karari verir`() {
        assertTrue(WarmupRetryPolicy.shouldWarmupRetry(403, generation = 7, retriedGeneration = null))
        assertFalse(WarmupRetryPolicy.shouldWarmupRetry(403, generation = 7, retriedGeneration = 7))
    }

    @Test
    fun `gecikme sabiti 2-5 saniye araliginda`() {
        assertEquals(2_500L, WarmupRetryPolicy.WARMUP_RETRY_DELAY_MS)
        assertTrue(WarmupRetryPolicy.WARMUP_RETRY_DELAY_MS in 2_000L..5_000L)
        assertEquals(setOf(403, 404, 410), WarmupRetryPolicy.RETRY_HTTP)
    }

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

    @Test
    fun `servis once isinma tekrari planlar, sonra URL yenilemeye duser`() {
        val service = repoFile("playback/src/main/kotlin/dev/eytb/playback/PlaybackService.kt")
        val onError = body(service, "override fun onPlayerError(")
        val warmupAt = onError.indexOf("WarmupRetryPolicy.shouldWarmupRetry")
        val refreshAt = onError.indexOf("tryRefreshExpiredStreams")
        assertTrue(warmupAt >= 0, "onPlayerError ısınma politikasına bakmalı")
        assertTrue(refreshAt > warmupAt, "ısınma tekrarı URL yenilemeden önce gelmeli")
        assertTrue("scheduleWarmupRetry(" in onError, "ısınma tekrarı planlanmalı")

        val schedule = body(service, "private fun scheduleWarmupRetry(")
        assertTrue("mainHandler.postDelayed(" in schedule, "gecikme main thread Handler ile")
        assertTrue("WarmupRetryPolicy.WARMUP_RETRY_DELAY_MS" in schedule, "gecikme sabiti tek kaynaktan")
        assertTrue("prepareGeneration.isCurrent(" in schedule, "nesil değişince tekrar düşmeli")
        assertTrue("LogRef.of(" in schedule, "log gizliliği: ham video kimliği yazılmaz")

        val cancel = body(service, "private fun cancelWarmupRetry(")
        assertTrue("mainHandler.removeCallbacks(" in cancel, "bekleyen tekrar iptal edilebilmeli")

        for (signature in listOf(
            "private fun stopFunnel(",
            "private fun prepareSingle(",
            "private fun prepareQueue(",
            "private fun applyResolution(",
            "private fun tryRefreshExpiredStreams(",
        )) {
            assertTrue(
                "cancelWarmupRetry()" in body(service, signature),
                "$signature bekleyen ısınma tekrarını iptal etmeli",
            )
        }
        val destroy = body(service, "override fun onDestroy(")
        assertTrue("cancelWarmupRetry()" in destroy, "onDestroy bekleyen tekrarı iptal etmeli")
    }
}
