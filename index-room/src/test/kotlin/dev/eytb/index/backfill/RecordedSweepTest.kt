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
 * **Kaydedilmiş yanıtlarla**, ağsız tarama testi (ticket 29 maddesi).
 *
 * `src/test/resources/recorded/kurzgesagt-pages.txt` **gerçek** bir çalıştırmadan geldi:
 * `:canary:run` (2026-12-13) 30'dan fazla videolu bir kanalda `channelUploads` ile iki
 * sayfa çekti ve kimlikleri bu dosyaya yazdı. İçinde uydurma veri yok — ama bu testler
 * YouTube'a **çıkmaz**: sayfalar dosyadan okur, yani ağ kesildiğinde de koşar.
 *
 * Sınanan şey kural değil **sürücü**: gerçek iki sayfayla (a) tam tarama, (b) birinci
 * sayfadan sonra "süreç öldü" ve (c) sürdürme. Kimliklerin çakışmaması da kontrol
 * ediliyor — sayfalama onarımı geri gelirse iki sayfa aynı 30 videoyu döndürür.
 */
class RecordedSweepTest {

    private val channel = ChannelId("UCsXVk37bltHxD1rDPwtNM8Q")
    private var now = 2_000_000L

    /** Kaydedilmiş sayfalar: her `page N` satırı yeni bir sayfa, altındaki satırlar kimlik. */
    private fun recordedPages(): List<List<String>> {
        val text = checkNotNull(javaClass.getResourceAsStream("/recorded/kurzgesagt-pages.txt")) {
            "kayıtlı yanıt yok: /recorded/kurzgesagt-pages.txt"
        }.use { it.readBytes().toString(Charsets.UTF_8) }

        val pages = mutableListOf<MutableList<String>>()
        for (line in text.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            if (trimmed.startsWith("page")) {
                pages += mutableListOf<String>()
            } else {
                check(pages.isNotEmpty()) { "kimlik sayfa başlığından önce geldi: $trimmed" }
                pages.last() += trimmed
            }
        }
        return pages
    }

    /**
     * Kaydedilmiş yanıtları sırayla sunan sahte kaynak.
     *
     * İmleç `token[0]` = sonraki sayfanın **0 tabanlı** indeksi; `storedAt` sürücünün
     * imleç tazeliğini uygulamasını sağlıyor.
     */
    private class RecordedPages(
        private val channel: ChannelId,
        private val pages: List<List<String>>,
    ) : BackfillPages {

        val stored = mutableListOf<String>()
        var fetches = 0
        val cursors = mutableListOf<UploadsCursor?>()

        override fun fetch(channel: ChannelId, cursor: UploadsCursor?): UploadsPage {
            val index = cursor?.token?.firstOrNull()?.toInt() ?: 0
            fetches += 1
            cursors += cursor
            val ids = pages[index]
            val items = ids.map {
                VideoSummary(VideoId(it), channel, "Kayıtlı $it", 300, null, null)
            }
            val next = if (index + 1 < pages.size) {
                UploadsCursor(
                    url = "https://www.youtube.com/youtubei/v1/browse?prettyPrint=false",
                    ids = listOf(ids.last()),
                    token = byteArrayOf((index + 1).toByte()),
                )
            } else {
                null
            }
            return UploadsPage(items = items, next = next)
        }

        override fun knownAmong(videoIds: List<String>): Set<String> =
            videoIds.filterTo(mutableSetOf()) { it in stored }

        override fun store(channel: ChannelId, items: List<VideoSummary>): Int {
            val fresh = items.map { it.videoId.value }.filter { it !in stored }
            stored += fresh
            return fresh.size
        }
    }

    private class MemoryJournal(var progress: BackfillProgress?) : BackfillJournal {
        val saves = mutableListOf<BackfillProgress>()

        override fun load(channel: ChannelId): BackfillProgress? = progress

        override fun save(progress: BackfillProgress) {
            this.progress = progress
            saves += progress
        }
    }

    private fun progress() = BackfillProgress(channel = channel, target = BackfillRules.DEFAULT_DEPTH)

    private fun runner(pages: RecordedPages, journal: MemoryJournal, maxPages: Int = 40) =
        BackfillRunner(journal = journal, pages = pages, clock = { now }, maxPages = maxPages)

    @Test
    fun `kayitli iki sayfa tam taramada birikir`() {
        val recorded = recordedPages()
        val pages = RecordedPages(channel, recorded)
        val journal = MemoryJournal(progress())

        val result = runner(pages, journal).run(channel)!!

        val allIds = recorded.flatten()
        assertAll(
            { assertEquals(2, recorded.size) },
            { assertEquals(30, recorded[0].size) },
            { assertEquals(30, recorded[1].size) },
            // Kayıtlı iki sayfa çakışmıyor: sayfalama gerçekten ilerliyor.
            { assertTrue(recorded[0].intersect(recorded[1].toSet()).isEmpty()) },
            { assertEquals(BackfillState.READY, result.state) },
            { assertEquals(60, result.indexedCount) },
            { assertEquals(allIds.toSet(), pages.stored.toSet()) },
            { assertNull(result.cursor, "liste bitti: imleç kalmamalı") },
            { assertEquals(recorded[0].first(), result.newestVideoId) },
            { assertEquals(recorded[1].last(), result.lastSeenVideoId) },
            { assertTrue(!result.bounded, "60 < 500: sınır uygulanmadı") },
        )
    }

    @Test
    fun `birinci sayfadan sonra olum ikinci sayfayi kaybettirmez`() {
        val recorded = recordedPages()
        val pages = RecordedPages(channel, recorded)
        val journal = MemoryJournal(progress())

        // Pencere tek sayfa: 30 video yazıldı, süreç "öldü".
        val killed = runner(pages, journal, maxPages = 1).run(channel)!!

        assertAll(
            { assertEquals(BackfillState.INDEXING, killed.state) },
            { assertEquals(30, killed.indexedCount) },
            { assertNotNull(killed.cursor) },
        )

        // Yeni sürücü, yalnız defter: 2. sayfayı da alır, 1. sayfayı yeniden yazmaz.
        val resumed = runner(pages, journal).run(channel)!!

        assertAll(
            { assertEquals(BackfillState.READY, resumed.state) },
            { assertEquals(60, resumed.indexedCount) },
            { assertEquals(60, pages.stored.size, "hiçbir kimlik iki kez yazılmadı") },
        )
    }

    @Test
    fun `tarama bittikten sonra taze kanalda istek atilmaz`() {
        val pages = RecordedPages(channel, recordedPages())
        val journal = MemoryJournal(progress())

        runner(pages, journal).run(channel)
        val before = pages.fetches
        val again = runner(pages, journal).run(channel)!!

        assertAll(
            { assertEquals(before, pages.fetches, "12 saat dolmadan pencere bile istenmez") },
            { assertEquals(BackfillState.READY, again.state) },
        )
    }
}
