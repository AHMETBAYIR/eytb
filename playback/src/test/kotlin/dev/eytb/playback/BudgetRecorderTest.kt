package dev.eytb.playback

import dev.eytb.policy.Minutes
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Milisaniye → dakika çevirisi: `:policy` `Minutes` aldığı için (`ticket-08` §9.1) tek
 * kayıp noktası burada. Naif kırpma — her flush'ı ayrı yuvarlamak — 15 s'lik tick'lerle
 * defteri **hiç** doldurmaz, yani bütçeyi bypass'a çevirir.
 */
class BudgetRecorderTest {

    private val recorded = mutableListOf<Minutes>()
    private val recorder = BudgetRecorder { recorded += it }

    @Test
    fun `dakika alti flushlar birikir ve dakikaya tamamlanir`() {
        repeat(3) { recorder.recordMillis(15_000L) } // 45 s
        assertEquals(emptyList(), recorded, "45 saniye henüz bir dakika değil")
        assertEquals(45_000L, recorder.pendingMillis())

        recorder.recordMillis(15_000L) // 60 s
        assertEquals(listOf(Minutes(1)), recorded)
        assertEquals(0L, recorder.pendingMillis(), "kırpıntı kalmamalı")
    }

    @Test
    fun `kalan kirinti bir sonraki dakikaya eklenir`() {
        recorder.recordMillis(59_000L)
        recorder.recordMillis(1_000L)
        assertEquals(listOf(Minutes(1)), recorded)
    }

    @Test
    fun `tek seferde buyuk aralik dogru bolunur`() {
        recorder.recordMillis(150_000L) // 2 dk 30 s
        assertEquals(listOf(Minutes(2)), recorded)
        assertEquals(30_000L, recorder.pendingMillis())
        assertEquals(2L, recorder.recordedMinutes())
    }
}
