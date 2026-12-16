package dev.eytb.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** "İstatistikler" sayfası köprüsü: servis metrikleri yayınlar, arayüz okur. */
class PlaybackRuntimeMetricsTest {

    @Test
    fun `metrics yayini okunur ve sifirlanabilir`() {
        val original = PlaybackRuntime.metrics
        try {
            PlaybackRuntime.publishMetrics(
                PlaybackRuntime.Metrics(
                    sourcePath = SourcePath.SABR_VOD,
                    videoDecoder = "c2.qti.vp9.decoder",
                    audioDecoder = "c2.android.opus.decoder",
                    videoRenderedFrames = 1200,
                    videoDroppedFrames = 3,
                    bandwidthEstimateBps = 9_300_000L,
                ),
            )
            val m = PlaybackRuntime.metrics
            assertEquals(SourcePath.SABR_VOD, m.sourcePath)
            assertEquals("c2.qti.vp9.decoder", m.videoDecoder)
            assertEquals("c2.android.opus.decoder", m.audioDecoder)
            assertEquals(1200, m.videoRenderedFrames)
            assertEquals(3, m.videoDroppedFrames)
            assertEquals(9_300_000L, m.bandwidthEstimateBps)
        } finally {
            PlaybackRuntime.publishMetrics(original)
        }
    }

    @Test
    fun `prepared quality source path varsayilani null`() {
        val q = PlaybackRuntime.PreparedQuality(videoId = "v", options = emptyList(), selectedOption = null)
        assertNull(q.sourcePath)
        val withPath = q.copy(sourcePath = SourcePath.HLS_VOD)
        assertEquals(SourcePath.HLS_VOD, withPath.sourcePath)
    }
}
