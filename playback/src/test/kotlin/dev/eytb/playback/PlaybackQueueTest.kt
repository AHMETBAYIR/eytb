package dev.eytb.playback

import dev.eytb.policy.DenyReason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Kuyruk karar tablosu — brief §4'ün beş satırı, ayrı ayrı.
 *
 * Bu testlerin varlık sebebi tek bir cümle: **kuyruk kapıyı atlamaz**. Atlama kararı
 * yalnız `Denied(CHANNEL_NOT_ALLOWED)` için verilir; bütçe bitince liste taranmaz.
 */
class PlaybackQueueTest {

    private fun prepared() = PlaybackOutcome.Prepared("v", SourcePath.DASH_MERGED)

    private fun queue(vararg ids: String) = PlaybackQueue(ids.toList())

    private fun step(
        queue: PlaybackQueue,
        outcome: (String) -> PlaybackOutcome,
    ): Pair<QueueStep, List<Pair<Int, DenyReason>>> {
        val skips = ArrayList<Pair<Int, DenyReason>>()
        val step = queue.step(
            resolve = outcome,
            onSkip = { index, _, reason -> skips += index to reason },
        )
        return step to skips
    }

    @Test
    fun `izinli oge oynatilir`() {
        val q = queue("v1", "v2")

        val (result, skips) = step(q) { prepared() }

        assertEquals(QueueStep.Play(0, "v1"), result)
        assertTrue(skips.isEmpty())
    }

    @Test
    fun `kanal izni yoksa atlanir ve sirnakine gecilir`() {
        val q = queue("v1", "v2")

        val (result, skips) = step(q) { id ->
            if (id == "v1") PlaybackOutcome.Refused(DenyReason.CHANNEL_NOT_ALLOWED) else prepared()
        }

        assertEquals(QueueStep.Play(1, "v2"), result)
        assertEquals(listOf(0 to DenyReason.CHANNEL_NOT_ALLOWED), skips)
    }

    @Test
    fun `butce bittiyse durur listeyi taramaz`() {
        val q = queue("v1", "v2", "v3")
        var resolved = 0

        val (result, skips) = step(q) {
            resolved++
            PlaybackOutcome.Refused(DenyReason.BUDGET_EXHAUSTED)
        }

        assertEquals(QueueStep.Stop(PlaybackOutcome.Refused(DenyReason.BUDGET_EXHAUSTED)), result)
        assertEquals(1, resolved)
        assertTrue(skips.isEmpty())
    }

    @Test
    fun `pencere disinda da durur`() {
        val q = queue("v1", "v2")

        val (result, _) = step(q) { PlaybackOutcome.Refused(DenyReason.OUTSIDE_SCHEDULE) }

        assertIs<QueueStep.Stop>(result)
    }

    @Test
    fun `kurulum eksikse durur`() {
        val q = queue("v1", "v2")

        val (result, _) = step(q) { PlaybackOutcome.Refused(DenyReason.NO_BUDGET_CONFIGURED) }

        assertIs<QueueStep.Stop>(result)
    }

    @Test
    fun `teknik ariza atlanmaz`() {
        val q = queue("v1", "v2")

        val (result, skips) = step(q) { PlaybackOutcome.Unavailable("403") }

        assertEquals(QueueStep.Stop(PlaybackOutcome.Unavailable("403")), result)
        assertTrue(skips.isEmpty())
    }

    @Test
    fun `ag yoksa atlanmaz`() {
        val q = queue("v1", "v2")

        val (result, _) = step(q) { PlaybackOutcome.NetworkUnavailable }

        assertEquals(QueueStep.Stop(PlaybackOutcome.NetworkUnavailable), result)
    }

    @Test
    fun `liste bitti hata degil`() {
        // Tek öğe ve izni yok: atla → liste bitti. Hata yok, son karede kalınır.
        val q = queue("v1")

        val (result, skips) = step(q) { PlaybackOutcome.Refused(DenyReason.CHANNEL_NOT_ALLOWED) }

        assertIs<QueueStep.Stop>(result)
        assertNull((result as QueueStep.Stop).outcome)
        assertEquals(1, skips.size)
    }

    @Test
    fun `art arda N atlama listede biter`() {
        val q = queue("v1", "v2", "v3", "v4")
        var resolved = 0

        val (result, skips) = step(q) {
            resolved++
            PlaybackOutcome.Refused(DenyReason.CHANNEL_NOT_ALLOWED)
        }

        assertIs<QueueStep.Stop>(result)
        // Döngü ids.size ile sınırlı: her kimlik **en fazla bir kez** çözüldü.
        assertEquals(4, resolved)
        assertEquals(4, skips.size)
        assertEquals(listOf(0, 1, 2, 3), skips.map { it.first })
    }

    @Test
    fun `imlec ayni indeksi iki kez dondurmez`() {
        val q = queue("v1", "v2", "v3")
        val seen = mutableListOf(q.index)

        assertTrue(q.advance())
        seen += q.index
        assertTrue(q.advance())
        seen += q.index
        // Sonda: advance false, indeks yerinde kalır.
        assertFalse(q.advance())
        seen += q.index

        assertEquals(listOf(0, 1, 2, 2), seen)
        assertEquals(3, q.size)
    }

    @Test
    fun `baslangic indeksi verilebilir`() {
        val q = PlaybackQueue(listOf("v1", "v2", "v3"), startIndex = 2)

        val (result, _) = step(q) { prepared() }

        assertEquals(QueueStep.Play(2, "v3"), result)
    }

    @Test
    fun `peekAfterCurrent sirali ogeyi verir, son ogede null`() {
        val q = PlaybackQueue(listOf("a", "b", "c"), startIndex = 0)
        assertEquals("b", q.peekAfterCurrent())
        q.advance()
        assertEquals("c", q.peekAfterCurrent())
        q.advance()
        assertNull(q.peekAfterCurrent())
    }

}
