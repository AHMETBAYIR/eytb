package dev.eytb.index.backfill

import dev.eytb.gate.UploadsCursor
import dev.eytb.gate.UploadsPage
import dev.eytb.gate.VideoSummary
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Döngü sürücüsü — kurallar [BackfillRules]'ta, burada sıralama ve sürdürme.
 *
 * Sahte portlarla koşuyor: Room, ağ ve Android yok. Gerçek FTS davranışı cihaz testinde.
 */
class BackfillRunnerTest {

    private val channel = ChannelId("UC" + "d".repeat(22))
    private var now = 1_000_000L

    private fun id(page: Int, index: Int) = "p$page-$index"

    /** Sahte kaynak: sayfalar sırayla; imleç `token[0]` = sonraki sayfa numarası. */
    private class FakePages(
        val channel: ChannelId,
        val pageCount: Int,
        val perPage: Int,
    ) : BackfillPages {

        val known = mutableSetOf<String>()
        val stored = mutableListOf<String>()
        val cursors = mutableListOf<UploadsCursor?>()
        var fetches = 0
        var failWith: Exception? = null

        override fun fetch(channel: ChannelId, cursor: UploadsCursor?): UploadsPage {
            failWith?.let { throw it }
            cursors += cursor
            val page = cursor?.token?.firstOrNull()?.toInt() ?: 0
            fetches += 1

            val items = (0 until perPage).map { index ->
                VideoSummary(
                    videoId = VideoId("p$page-$index"),
                    channelId = channel,
                    title = "Sayfa $page video $index",
                    durationSeconds = 60,
                    thumbnailUrl = null,
                    isShort = null,
                )
            }
            val next = if (page + 1 < pageCount) {
                UploadsCursor(
                    url = "https://example.invalid/page/${page + 1}",
                    ids = emptyList(),
                    token = byteArrayOf((page + 1).toByte()),
                )
            } else {
                null
            }
            return UploadsPage(items = items, next = next)
        }

        override fun knownAmong(videoIds: List<String>): Set<String> = videoIds.filter { it in known }.toSet()

        override fun store(channel: ChannelId, items: List<VideoSummary>): Int {
            val new = items.map { it.videoId.value }.filter { it !in known }
            known += new
            stored += new
            return new.size
        }
    }

    private class FakeJournal(var progress: BackfillProgress?) : BackfillJournal {
        val saves = mutableListOf<BackfillProgress>()

        override fun load(channel: ChannelId): BackfillProgress? = progress

        override fun save(progress: BackfillProgress) {
            this.progress = progress
            saves += progress
        }
    }

    private fun runner(pages: FakePages, journal: FakeJournal, maxPages: Int = BackfillRunner.MAX_PAGES_PER_RUN) =
        BackfillRunner(journal, pages, clock = { now }, maxPages = maxPages)

    private fun progress(
        state: BackfillState = BackfillState.PENDING,
        target: Int = 500,
        indexed: Int = 0,
        lastRefreshAt: Long? = null,
    ) = BackfillProgress(
        channel = channel,
        target = target,
        state = state,
        indexedCount = indexed,
        lastRefreshAt = lastRefreshAt,
    )

    @Test
    fun `liste tukenince hazir ve tum videolar yazilmis`() {
        val pages = FakePages(channel, pageCount = 3, perPage = 10)
        val journal = FakeJournal(progress())

        val result = runner(pages, journal).run(channel)!!

        assertAll(
            { assertEquals(BackfillState.READY, result.state) },
            { assertEquals(30, result.indexedCount) },
            { assertEquals(3, pages.fetches) },
            { assertEquals(30, pages.stored.size) },
            { assertEquals(30, pages.stored.distinct().size, "idempotent: tekrar yok") },
            { assertNull(result.cursor) },
            { assertEquals(now, result.lastSuccessAt) },
        )
    }

    @Test
    fun `hedefe ulasinca durur - tum listeyi yurumez`() {
        // 30 sayfa x 30 video = 900; hedef 500 → 17. sayfada durmalı.
        val pages = FakePages(channel, pageCount = 30, perPage = 30)
        val journal = FakeJournal(progress(target = 500))

        val result = runner(pages, journal).run(channel)!!

        assertAll(
            { assertEquals(BackfillState.READY, result.state) },
            { assertEquals(500, result.indexedCount) },
            { assertTrue(pages.fetches in 1..30) },
            { assertTrue(pages.fetches <= 20, "900 satırın tamamı yürünmemeli: ${pages.fetches} sayfa") },
        )
    }

    @Test
    fun `yarida kesilen doldurma imlecten surer`() {
        val pages = FakePages(channel, pageCount = 5, perPage = 10)
        val journal = FakeJournal(progress(target = 500))

        val first = runner(pages, journal, maxPages = 2).run(channel)!!
        assertEquals(BackfillState.INDEXING, first.state)
        assertEquals(20, first.indexedCount)
        assertNotNull(first.cursor, "kesintiden sonra imleç kalıcı olmalı")

        val second = runner(pages, journal, maxPages = 10).run(channel)!!

        assertAll(
            { assertEquals(BackfillState.READY, second.state) },
            { assertEquals(50, second.indexedCount) },
            // İkinci çalıştırma ilk sayfadan değil, imlecin gösterdiği sayfadan başladı.
            { assertEquals(2, pages.cursors[2]?.token?.first()?.toInt()) },
            { assertEquals(5, pages.fetches) },
        )
    }

    @Test
    fun `bayat imlec bastan yurutur ve idempotens kalir`() {
        val pages = FakePages(channel, pageCount = 4, perPage = 10)
        pages.known += (0 until 2).flatMap { page -> (0 until 10).map { id(page, it) } }

        val stale = ResumeCursor(
            cursor = UploadsCursor("https://example.invalid/page/3", emptyList(), byteArrayOf(3)),
            storedAt = now - BackfillRules.CURSOR_MAX_AGE_SECONDS - 1,
        )
        val journal = FakeJournal(progress(state = BackfillState.INDEXING, indexed = 20).copy(cursor = stale))

        val result = runner(pages, journal).run(channel)!!

        assertAll(
            // İmleç atıldı: ilk çağrı `cursor = null` ile yapıldı.
            { assertNull(pages.cursors.first()) },
            { assertEquals(BackfillState.READY, result.state) },
            { assertEquals(40, result.indexedCount) },
            { assertEquals(20, pages.stored.size, "bilinen 20 satır yeniden yazılmadı") },
        )
    }

    @Test
    fun `hazir kanalin tazelemesi ilk bilinen videoda durur`() {
        val pages = FakePages(channel, pageCount = 4, perPage = 10)
        // Önceki doldurma: 40 satırın tamamı depoda.
        pages.known += (0 until 4).flatMap { page -> (0 until 10).map { id(page, it) } }

        // Kanalın başına 2 yeni video ekleyelim.
        val withNew = object : BackfillPages by pages {
            override fun fetch(channel: ChannelId, cursor: UploadsCursor?): UploadsPage {
                val page = pages.fetch(channel, cursor)
                if (cursor != null) return page
                val fresh = listOf("yeni-1", "yeni-2").map {
                    VideoSummary(VideoId(it), channel, "Yeni $it", 60, null, null)
                }
                return page.copy(items = fresh + page.items)
            }
        }

        val journal = FakeJournal(
            progress(state = BackfillState.READY, indexed = 40, lastRefreshAt = now - 100_000),
        )
        val result = BackfillRunner(journal, withNew, clock = { now }).run(channel)!!

        assertAll(
            { assertEquals(BackfillState.READY, result.state) },
            { assertEquals(42, result.indexedCount) },
            { assertEquals(1, pages.fetches, "ilk bilinen videoda duruldu, ikinci sayfa istenmedi") },
            { assertEquals(listOf("yeni-1", "yeni-2"), pages.stored) },
        )
    }

    @Test
    fun `taze kanalda hic istek atilmaz`() {
        val pages = FakePages(channel, pageCount = 1, perPage = 10)
        val journal = FakeJournal(
            progress(state = BackfillState.READY, indexed = 10, lastRefreshAt = now - 60),
        )

        val result = runner(pages, journal).run(channel)!!

        assertAll(
            { assertEquals(0, pages.fetches) },
            { assertEquals(BackfillState.READY, result.state) },
            { assertTrue(journal.saves.isEmpty(), "kaydedilecek bir değişiklik de yok") },
        )
    }

    @Test
    fun `izlenmeyen kanal icin is yok`() {
        val pages = FakePages(channel, pageCount = 1, perPage = 10)
        val journal = FakeJournal(progress = null)

        assertNull(runner(pages, journal).run(channel))
        assertEquals(0, pages.fetches)
    }

    @Test
    fun `cikarilmis kanal icin is yok`() {
        val pages = FakePages(channel, pageCount = 1, perPage = 10)
        val journal = FakeJournal(progress(state = BackfillState.REMOVED))

        val result = runner(pages, journal).run(channel)!!

        assertAll(
            { assertEquals(BackfillState.REMOVED, result.state) },
            { assertEquals(0, pages.fetches) },
        )
    }

    @Test
    fun `hatalar birikir ve ucuncu denemede error`() {
        val pages = FakePages(channel, pageCount = 1, perPage = 10)
        pages.failWith = IllegalStateException("HTTP 429")
        val journal = FakeJournal(progress())

        repeat(3) { runner(pages, journal).run(channel) }
        val final = journal.progress!!

        assertAll(
            { assertEquals(BackfillState.FAILED, final.state) },
            { assertEquals(3, final.failedAttempts) },
            { assertEquals("HTTP 429", final.error) },
            { assertEquals(0, final.indexedCount) },
        )
    }

    @Test
    fun `sonsuz dongu yok - sayfa butcesi`() {
        val pages = FakePages(channel, pageCount = 1000, perPage = 10)
        val journal = FakeJournal(progress(target = BackfillRules.MAX_DEPTH))

        val result = runner(pages, journal, maxPages = 5).run(channel)!!

        assertAll(
            { assertEquals(5, pages.fetches) },
            { assertEquals(50, result.indexedCount) },
            { assertEquals(BackfillState.INDEXING, result.state) },
        )
    }
}
