package dev.eytb.index.feed

import dev.eytb.gate.VideoSummary
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import java.time.Duration
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Boru hattı** (Flow'un `buildHomeFeedLanes`'i) ve **önbellek anahtarı**.
 *
 * Buradaki testler sıralayıcıyı **sahte** bir motorla koşuyor: Flow'un kararı buydu —
 * `rank` parametre, yani boru hattı motorsuz test edilebilir. Gerçek motorla birleşik
 * davranış [OfflineRankerTest]'te.
 */
class FeedAssemblyTest {

    private val now: Instant = Instant.parse("2026-12-27T12:00:00Z")
    private val a = ChannelId("A")
    private val b = ChannelId("B")

    @Test
    fun `boru hatti siralayiciyi parametre olarak cagirir`() {
        var called = 0
        val lanes = buildHomeFeedLanes(
            pool = listOf(video("a-1", a, 1), video("b-1", b, 1)),
            history = emptyList(),
            allowList = setOf(a, b),
            now = now,
            rank = { pool, history, allow, at ->
                called++
                // Girdi gerçekten geldi mi: havuz, geçmiş, allowlist, saat.
                assertEquals(2, pool.size)
                assertEquals(setOf(a, b), allow)
                assertEquals(now, at)
                RankedFeed(pool, emptyList(), metrics(pool.size))
            },
        )

        assertAll(
            { assertEquals(1, called) },
            { assertEquals(2, lanes.ranked.size) },
            { assertEquals(2, lanes.metrics.pool) },
        )
    }

    @Test
    fun `ayni video iki kez gelirse tek satir`() {
        val duplicate = video("a-1", a, 1)
        val lanes = pipeline(listOf(duplicate, duplicate, video("b-1", b, 1)))

        assertEquals(listOf("a-1", "b-1"), lanes.ranked.map { it.videoId.value })
    }

    @Test
    fun `shorts havuza girmez`() {
        val lanes = pipeline(
            listOf(
                video("a-short", a, 1, isShort = true),
                video("a-1", a, 1),
                video("a-bilinmiyor", a, 1, isShort = null),
            ),
        )

        // `null` ("bilinmiyor") atılmaz: indeksten gelen satırların çoğu böyle.
        assertEquals(listOf("a-1", "a-bilinmiyor"), lanes.ranked.map { it.videoId.value })
    }

    @Test
    fun `kanal adi kanal basina bir kez cozulur`() {
        var asked = 0
        val lanes = buildHomeFeedLanes(
            pool = listOf(video("a-1", a, 1), video("a-2", a, 2), video("b-1", b, 1)),
            history = emptyList(),
            allowList = setOf(a, b),
            now = now,
            rank = { pool, _, _, _ -> RankedFeed(pool, emptyList(), metrics(pool.size)) },
            nameOf = { channel ->
                asked++
                "ad-${channel.value}"
            },
        )

        assertAll(
            { assertEquals(2, asked, "kanal başına tek sorgu bekleniyordu") },
            { assertEquals(mapOf(a to "ad-A", b to "ad-B"), lanes.channelNames) },
        )
    }

    @Test
    fun `adi bilinmeyen kanal haritaya yazilmaz`() {
        val lanes = buildHomeFeedLanes(
            pool = listOf(video("a-1", a, 1)),
            history = emptyList(),
            allowList = setOf(a),
            now = now,
            rank = { pool, _, _, _ -> RankedFeed(pool, emptyList(), metrics(pool.size)) },
            nameOf = { null },
        )

        assertTrue(lanes.channelNames.isEmpty())
    }

    // ------------------------------------------------------------------ önbellek

    @Test
    fun `onbellek ayni anahtarla taze doner`() {
        FeedCache.clear()
        val key = FeedCache.keyOf("p1", listOf(a, b), emptyList(), indexVideoCount = 10)
        val lanes = pipeline(listOf(video("a-1", a, 1)))
        FeedCache.put(key, lanes, now)

        assertAll(
            { assertNotNull(FeedCache.get(key, now)) },
            // Aynı allowlist, farklı sıra → aynı anahtar (küme, sıra değil).
            {
                assertEquals(
                    key,
                    FeedCache.keyOf("p1", listOf(b, a), emptyList(), indexVideoCount = 10),
                )
            },
            // TTL dolunca düşer.
            { assertNull(FeedCache.get(key, now.plus(Duration.ofMinutes(31)))) },
        )
    }

    @Test
    fun `onbellek kanal cikinca duser`() {
        FeedCache.clear()
        val both = FeedCache.keyOf("p1", listOf(a, b), emptyList(), 10)
        FeedCache.put(both, pipeline(listOf(video("a-1", a, 1))), now)

        // Kanal allowlist'ten çıktı: anahtar değişir → giriş **kendiliğinden** geçersiz.
        val onlyA = FeedCache.keyOf("p1", listOf(a), emptyList(), 10)
        assertAll(
            { assertNull(FeedCache.get(onlyA, now)) },
            { assertNotNull(FeedCache.get(both, now)) },
        )
    }

    @Test
    fun `onbellek gecmis ve profil degisince duser`() {
        FeedCache.clear()
        val key = FeedCache.keyOf("p1", listOf(a), emptyList(), 10)
        FeedCache.put(key, pipeline(listOf(video("a-1", a, 1))), now)
        val history = listOf(
            WatchSignal(VideoId("a-1"), a, WatchState.FINISHED, now.minus(Duration.ofHours(1))),
        )

        assertAll(
            { assertNull(FeedCache.get(FeedCache.keyOf("p1", listOf(a), history, 10), now)) },
            { assertNull(FeedCache.get(FeedCache.keyOf("p2", listOf(a), emptyList(), 10), now)) },
            // İndeks yeni video aldı (tarama bitti): akış kendini tazeler.
            { assertNull(FeedCache.get(FeedCache.keyOf("p1", listOf(a), emptyList(), 11), now)) },
        )
    }

    // ---------------------------------------------------------------------- yardımcılar

    /** Gerçek motorla, tek kanallı havuzda boru hattı. */
    private fun pipeline(pool: List<VideoSummary>): FeedLanes {
        val ranker = OfflineRanker()
        return buildHomeFeedLanes(
            pool = pool,
            history = emptyList(),
            allowList = setOf(a, b),
            now = now,
            rank = ranker::rank,
        )
    }

    private fun metrics(poolSize: Int) = RankMetrics(
        pool = poolSize,
        allowed = poolSize,
        droppedByAllowList = 0,
        fresh = 0,
        resume = 0,
        demotedFinished = 0,
        maxChannelRun = 1,
        headChannelRun = 1,
        firstScreenChannels = emptyList(),
        liftedChannel = null,
    )

    private fun video(
        id: String,
        channel: ChannelId,
        daysAgo: Int,
        isShort: Boolean? = null,
    ): VideoSummary = VideoSummary(
        videoId = VideoId(id),
        channelId = channel,
        title = id,
        durationSeconds = 600,
        thumbnailUrl = null,
        isShort = isShort,
        uploadedAt = now.minus(Duration.ofDays(daysAgo.toLong())),
    )
}
