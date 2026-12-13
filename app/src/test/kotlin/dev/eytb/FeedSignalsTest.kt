package dev.eytb

import dev.eytb.index.feed.WatchState
import dev.eytb.playback.WatchRow
import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * **Geçmiş satırı → sıralayıcı sinyali** (ticket 35).
 *
 * Barajlar burada **icat edilmiyor**: `:playback`'in `ContinueWatchingRule`'u (%3–%90) ve
 * `WatchRow.isFinished` (`konum ≥ süre`) neyi "yarıda kalan" / "bitmiş" sayıyorsa o.
 * Bu test o eşlemenin **sınırlarını** kilitliyor, çünkü sınırlar ürün kararı:
 *
 * - `%0–%3` bir saniye dokunma → **sinyal yok**: kanal "izlenmiş" olmamalı ki taze kanal
 *   önyüklemesi (kural 5) çalışsın.
 * - `%90–%100` ve bitmemiş → **sinyal yok**: jeneriği izleyen çocuk "yarıda kalan" diye
 *   şeride düşmemeli (bitmiş de sayılmamalı — sıralamada ceza yok).
 *
 * İkinci kanıt: `WatchState` adları sıralayıcının anladığı **tek** dil; `:app` başka bir
 * sınıflandırma üretirse sıralayıcı onu göremez.
 */
class FeedSignalsTest {

    private val profile = ProfileId("p1")
    private val channel = ChannelId("A")
    private val video = VideoId("video-1")
    private val durationMs = 100_000L

    @Test
    fun `yuzde uc ile doksan arasi yarida kalan`() {
        assertEquals(WatchState.IN_PROGRESS, signalAt(3_000L)?.state)
        assertEquals(WatchState.IN_PROGRESS, signalAt(50_000L)?.state)
        assertEquals(WatchState.IN_PROGRESS, signalAt(90_000L)?.state)
    }

    @Test
    fun `bitmis satir finished`() {
        assertEquals(WatchState.FINISHED, signalAt(durationMs)?.state)
        assertEquals(WatchState.FINISHED, signalAt(durationMs + 5_000L)?.state)
    }

    @Test
    fun `dokunulmus ama baslamamis satir sinyal uretmez`() {
        assertNull(signalAt(0L))
        assertNull(signalAt(1_000L))
        assertNull(signalAt(2_999L))
    }

    @Test
    fun `sona yakin ama bitmemis satir sinyal uretmez`() {
        // %95: ne şerit (yarıda kalan değil) ne geri çekme (bitmiş değil).
        assertNull(signalAt(95_000L))
    }

    @Test
    fun `sure bilinmiyorsa sinyal yok`() {
        val row = row(positionMs = 10_000L, durationMs = 0L)

        assertNull(watchSignalOf(row))
    }

    @Test
    fun `sinyal satirin kimligini ve zamanini tasir`() {
        val row = row(positionMs = 40_000L, updatedAtMs = 1_700_000_000_000L)

        val signal = watchSignalOf(row)!!

        assertEquals(profile, row.profile)
        assertEquals(video, signal.videoId)
        assertEquals(channel, signal.channelId)
        assertEquals(1_700_000_000_000L, signal.lastWatchedAt.toEpochMilli())
    }

    private fun signalAt(positionMs: Long) = watchSignalOf(row(positionMs = positionMs))

    private fun row(
        positionMs: Long,
        durationMs: Long = this.durationMs,
        updatedAtMs: Long = 1_700_000_000_000L,
    ) = WatchRow(
        profile = profile,
        video = video,
        channel = channel,
        title = "başlık",
        durationMs = durationMs,
        positionMs = positionMs,
        updatedAtMs = updatedAtMs,
    )
}
