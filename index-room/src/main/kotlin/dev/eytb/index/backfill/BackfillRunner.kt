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
 * Tarama sürücüsü — kurallar [BackfillRules]'ta, burada yalnızca **sıra**.
 *
 * Bir geçiş iki adımdır (ticket 29, `docs/research/indexing-pinchflat.md` §8):
 *
 * 1. **Tazelik penceresi**: ilk sayfa her zaman `cursor = null` ile okunur. Yeni yüklemeler
 *    en üste düştüğü için, yarıda kalmış bir taramanın imleciyle devam etmek onları
 *    kaçırırdı. Pencere tek sayfa ≈ 30 video.
 * 2. **Konumsal duvar**: kanal hazır değilse imleçten (yoksa pencerenin `next`'inden)
 *    yürünür. **İmleç her sayfadan sonra diske yazılır** — 300. videoda süreç ölürse
 *    300 satır kaybolmaz, bir sonraki geçiş kaldığı yerden derinleşir.
 *
 * Bir çalıştırma en fazla [maxPages] sayfa okur: ekran kapanınca süreç ölür, iş yeniden
 * başlar, ilerleme imleçle korunur (rapor §4.3). **Sonsuz döngü yok**: `CONTINUE` dışındaki
 * her durum döngüyü bitirir, hata durumu kalıcı yazılır.
 *
 * `:app` bunu bir arka plan işinde çağırır; **WorkManager ile zamanlanmış içerik tazeleme
 * yok** (rapor §4.2) — çağrı uygulama açılışında ve ebeveyn kanal eklediğinde.
 *
 * @param isCancelled veli "Durdur"a bastığında `true`: her sayfa sınırında okunur. İptal
 *   bir **hata değildir**: durum `indexing` kalır, imleç kalır, sonraki geçiş sürer.
 * @param onProgress her `save`'den sonra çağrılır — arayüz ilerlemeyi bundan okur.
 */
class BackfillRunner(
    private val journal: BackfillJournal,
    private val pages: BackfillPages,
    private val clock: () -> Long = { System.currentTimeMillis() / 1000 },
    private val maxPages: Int = MAX_PAGES_PER_RUN,
    private val isCancelled: () -> Boolean = { false },
    private val onProgress: (BackfillProgress) -> Unit = {},
) {

    /** `null` = kanal izlenmiyor/çıkarılmış: yapılacak iş yok. */
    fun run(channel: ChannelId): BackfillProgress? {
        val before = journal.load(channel) ?: return null
        val start = BackfillRules.start(before, clock())
        if (start !is Start.Walk) return before
        if (isCancelled()) return before

        var progress = before.copy(startedAt = before.startedAt ?: clock())
        persist(progress)

        // Bu çalıştırmada görülen kimlikler: aynı sayfa ikinci kez yazılmaya çalışılmasın.
        val seen = mutableSetOf<String>()
        var pagesThisRun = 0

        try {
            // --- 1. tazelik penceresi ---------------------------------------------
            val window = pages.fetch(channel, cursor = null)
            val windowOutcome = BackfillRules.applyWindow(
                progress = progress,
                batch = window.toBatch(),
                known = knownOf(window, seen),
                now = clock(),
            )
            store(window, windowOutcome, channel, seen)
            progress = windowOutcome.progress
            persist(progress)
            pagesThisRun += 1

            // Bozuk sayfa tamam sayılmaz: duvar ilerlemedi, imleç atıldı, duruyoruz.
            if (windowOutcome.stop == StopReason.DEGRADED) return progress
            // Liste bitti ya da kanal zaten hazırdı: pencere tek başına yeter.
            if (progress.state == BackfillState.READY) return progress

            // --- 2. konumsal duvarın arkasından devam -----------------------------
            // Kayıtlı imleç taze ise oradan; değilse pencerenin `next`'inden (bir sayfa
            // yeniden okunur, bilinen satırlar atlanır — idempotent).
            var cursor: UploadsCursor? =
                BackfillRules.usableCursor(progress.cursor, clock()) ?: window.next

            while (pagesThisRun < maxPages) {
                if (isCancelled()) break

                val page = pages.fetch(channel, cursor)
                val outcome = BackfillRules.applyPage(
                    progress = progress,
                    mode = BackfillMode.FILL,
                    batch = page.toBatch(),
                    known = knownOf(page, seen),
                    now = clock(),
                    pagesThisRun = pagesThisRun,
                )

                store(page, outcome, channel, seen)
                progress = outcome.progress
                // **İmleç her sayfadan sonra yazılır.** Bir sonraki satır bu yüzden kayıp
                // penceresi bırakmaz: süreç ölürse en fazla bir sayfa yeniden okunur.
                persist(progress)
                pagesThisRun += 1

                if (outcome.stop != StopReason.CONTINUE) break
                cursor = progress.cursor?.cursor ?: break // `next` vardı ama imleç yazılamadı
            }
        } catch (e: Exception) {
            // Ağ/oran hatası: durum kalıcı yazılır, tekrar deneme sayacı artar. Yutulan
            // istisna yok — mesaj `index_error` sütununda görünür. İmleç atılıyor: süresi
            // dolmuş bir token ile aynı hata tekrar ederdi; satırlar korunur.
            progress = BackfillRules.failure(
                progress = progress,
                message = e.message ?: e.javaClass.simpleName,
                now = clock(),
                dropCursor = true,
            )
            persist(progress)
        }

        return progress
    }

    private fun persist(progress: BackfillProgress) {
        journal.save(progress)
        onProgress(progress)
    }

    private fun knownOf(page: UploadsPage, seen: Set<String>): Set<String> {
        val ids = page.items.map { it.videoId.value }
        val known = HashSet<String>(ids.size * 2)
        ids.filterTo(known) { it in seen }
        known += pages.knownAmong(ids)
        return known
    }

    private fun store(
        page: UploadsPage,
        outcome: PageOutcome,
        channel: ChannelId,
        seen: MutableSet<String>,
    ) {
        if (outcome.accept.isNotEmpty()) {
            val accept = outcome.accept.toHashSet()
            // Sıra korunur: kabul sırası kanal içinde kronolojiktir (rapor §3.3).
            pages.store(channel, page.items.filter { it.videoId.value in accept })
        }
        seen += outcome.accept
    }

    private fun UploadsPage.toBatch() = UploadsBatch(
        videoIds = items.map { it.videoId.value },
        next = next,
        degraded = degraded,
    )

    companion object {
        /**
         * Bir çalıştırmada okunacak en fazla sayfa. 500'lük hedef ≈ 17 sayfa, yani
         * varsayılan doldurma tek çalıştırmada biter; 2 000'lik hedef 3 çalıştırmaya
         * bölünür ve imleçle sürer. Pencere sayfası bu bütçeye dahildir.
         */
        const val MAX_PAGES_PER_RUN = 40
    }
}
