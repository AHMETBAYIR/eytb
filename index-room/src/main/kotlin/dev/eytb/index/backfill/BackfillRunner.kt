package dev.eytb.index.backfill

import dev.eytb.gate.UploadsCursor
import dev.eytb.gate.UploadsPage
import dev.eytb.gate.VideoSummary
import dev.eytb.policy.ChannelId

/**
 * Kalıcı indeksleme durumu (port). Room implementasyonu: `RoomVideoSearchIndex`.
 *
 * Port arayüzü sayesinde [BackfillRunner] Room'suz test edilir.
 */
interface BackfillJournal {
    /** İzlenmeyen veya allowlist'ten çıkarılmış kanal için `null`: indekslenecek bir şey yok. */
    fun load(channel: ChannelId): BackfillProgress?

    fun save(progress: BackfillProgress)
}

/** Kaynak + yazma (port). */
interface BackfillPages {
    /** `cursor = null` ilk sayfayı ister. Ağ hatası istisna fırlatır. */
    fun fetch(channel: ChannelId, cursor: UploadsCursor?): UploadsPage

    /** Bu `videoId`'lerden indekste zaten olanlar — tek sorgu, sayfa başına bir kez. */
    fun knownAmong(videoIds: List<String>): Set<String>

    /** Videoları **idempotent** yazar; gerçekten eklenen satır sayısını döner. */
    fun store(channel: ChannelId, items: List<VideoSummary>): Int
}

/**
 * Doldurma/tazeleme döngüsü — kurallar [BackfillRules]'ta, burada yalnızca sıralama.
 *
 * Bir çalıştırma en fazla [maxPages] sayfa okur: ekran kapanınca süreç ölür, iş
 * yeniden başlar, ilerleme imleçle korunur (rapor §4.3). **Sonsuz döngü yok**:
 * `CONTINUE` dışındaki her durum döngüyü bitirir, hata durumu kalıcı yazılır.
 *
 * `:app` bunu bir arka plan işinde çağırır; **WorkManager ile zamanlanmış içerik
 * tazeleme yok** (rapor §4.2) — çağrı uygulama açılışında ve ebeveyn kanal eklediğinde.
 */
class BackfillRunner(
    private val journal: BackfillJournal,
    private val pages: BackfillPages,
    private val clock: () -> Long = { System.currentTimeMillis() / 1000 },
    private val maxPages: Int = MAX_PAGES_PER_RUN,
) {

    /** `null` = kanal izlenmiyor/çıkarılmış: yapılacak iş yok. */
    fun run(channel: ChannelId): BackfillProgress? {
        val before = journal.load(channel) ?: return null
        val start = BackfillRules.start(before, clock())
        if (start !is Start.Walk) return before

        var progress = before.copy(startedAt = before.startedAt ?: clock())
        journal.save(progress)

        var pagesThisRun = 0
        var cursor = start.from

        try {
            while (pagesThisRun < maxPages) {
                val page = pages.fetch(channel, cursor)
                val ids = page.items.map { it.videoId.value }
                val known = pages.knownAmong(ids)

                val outcome = BackfillRules.applyPage(
                    progress = progress,
                    mode = start.mode,
                    batch = UploadsBatch(videoIds = ids, next = page.next),
                    known = known,
                    now = clock(),
                    pagesThisRun = pagesThisRun,
                )

                if (outcome.accept.isNotEmpty()) {
                    val accept = outcome.accept.toHashSet()
                    // Sıra korunur: `id` kabul sırasıdır, kanal içinde kronolojik (rapor §3.3).
                    pages.store(channel, page.items.filter { it.videoId.value in accept })
                }

                progress = outcome.progress
                journal.save(progress)
                pagesThisRun += 1

                if (outcome.stop != StopReason.CONTINUE) break
                cursor = progress.cursor?.cursor
                if (cursor == null) break // `next` vardı ama imleç yazılamadı: tur sonu
            }
        } catch (e: Exception) {
            // Ağ/oran hatası: durum kalıcı yazılır, tekrar deneme sayacı artar. Yutulan
            // istisna yok — mesaj `index_error` sütununda görünür.
            progress = BackfillRules.failure(progress, e.message ?: e.javaClass.simpleName, clock())
            journal.save(progress)
        }

        return progress
    }

    companion object {
        /**
         * Bir çalıştırmada okunacak en fazla sayfa. 500'lük hedef ≈ 17 sayfa, yani
         * varsayılan doldurma tek çalıştırmada biter; 2 000'lik hedef 3 çalıştırmaya
         * bölünür ve imleçle sürer.
         */
        const val MAX_PAGES_PER_RUN = 40
    }
}
