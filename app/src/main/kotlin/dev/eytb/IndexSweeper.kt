package dev.eytb

import android.util.Log
import dev.eytb.gate.ChannelFeedSource
import dev.eytb.gate.ContentSource
import dev.eytb.index.backfill.BackfillProgress
import dev.eytb.index.backfill.BackfillRules
import dev.eytb.index.backfill.BackfillRunner
import dev.eytb.index.backfill.BackfillState
import dev.eytb.index.room.ChannelSweep
import dev.eytb.index.room.ContentSourcePages
import dev.eytb.index.room.RoomVideoSearchIndex
import dev.eytb.policy.ChannelId
import dev.eytb.policy.LogRef
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock

/**
 * **Tam indeks taramasının sürücüsü** (ticket 29) — ince bir kabuk.
 *
 * Kurallar `:index-room`'da ([BackfillRules], [BackfillRunner]) ve JVM'de test edilir;
 * burada yalnızca *ne zaman* ve *hangi kanal için* çalıştığı, iptal, ve arayüz için
 * ilerleme anlık görüntüsü var. Ağ yolu **tek**: sayfalar [ContentSource]'dan, yani
 * `GatedContentSource`'tan geliyor (ADR-0001). Bu sınıf extractor görmez.
 *
 * ## Neden WorkManager yok
 *
 * Zamanlanmış içerik tazeleme bilinçli olarak yok ([rapor §4.2]): tarama uygulama
 * açılışında ve ebeveyn kanal eklediğinde çalışır. Bir iş kuyruğu, pil tasarrufu
 * kısıtları ve "iş neden çalışmadı" hata sınıfı getirirdi; kazanç yok — indeks
 * bir önbellek ve uygulama açılışta zaten çalışıyor.
 *
 * ## İki katman (Pinchflat modeli)
 *
 * 1. **RSS tazelik** ([ChannelFeedSource]): tek istek, extractor yok. Kanal hazırsa ve
 *    akışta indekste olmayan kimlik yoksa **hiç sayfa istenmez**. Bu, günde birkaç kez
 *    açılan uygulamada kanal başına 0 içerik isteği demek.
 * 2. **Tam tarama** ([BackfillRunner]): en yeni pencere + konumsal duvarın arkası.
 *
 * ## Profil sınırı (ADR-0006)
 *
 * Tarama **bütün profillerin allowlist birleşimi** için yapılır: indeks cihaz başına tek
 * bir önbellek, ama arama aktif profilin allowlist'iyle süzülüyor ([dev.eytb.index.room.VideoSearch]).
 * Bu yüzden bir profilin kanalını indekslemek diğerinin aramasında görünmez; buna karşılık
 * **iki profilden birinde** kalan bir kanalın satırları silinmez — silme yalnız kanal
 * hiçbir profilde kalmadığında olur.
 */
class IndexSweeper(
    private val index: RoomVideoSearchIndex,
    private val content: ContentSource,
    private val feed: ChannelFeedSource,
    /** **Bütün** profillerin allowlist birleşimi — her geçişte taze okunur. */
    private val allowListed: () -> Set<ChannelId>,
    private val nameOf: (ChannelId) -> String?,
    /** Arayüz tazelemesi; ana thread'e post etmek çağıranın işi. */
    private val onChanged: () -> Unit,
    /**
     * #60: ilk sayfanın aşama damgaları. Süreç başına **tek**; ilk sayfa bitince kendini
     * kapatır, sonraki turlarda hiçbir şey ölçülmez.
     */
    private val tally: dev.eytb.index.FirstPageTally,
) {

    private val lock = ReentrantLock()
    private val scheduled = AtomicBoolean(false)

    @Volatile
    private var cancelled = false

    @Volatile
    private var current: Set<ChannelId> = emptySet()

    /** Şu anda taranan kanallar — arayüz "tarıyor" rozetini buradan alır. */
    fun running(): Set<ChannelId> = current

    /** Arayüzün okuduğu satırlar: kanal başına durum, ilerleme, sınır. */
    fun sweeps(): List<ChannelSweep> = index.sweeps(running())

    /**
     * Arka planda bir geçiş ister. Zaten süren bir geçiş varsa **yenisini başlatmaz**
     * (aynı kanal için iki tarama = iki kez indirilen sayfalar).
     */
    fun request(force: Boolean = false) {
        if (!scheduled.compareAndSet(false, true)) return
        Thread({
            try {
                sweep(force)
            } catch (t: Throwable) {
                Log.e(TAG, "indeks taraması düştü", t)
            } finally {
                scheduled.set(false)
                onChanged()
            }
        }, "eytb-index-sweeper").start()
    }

    /**
     * Geçişi **çağıran thread'de** koşar — debug köprüsü sayısal kanıtı beklemek zorunda
     * kalmadan alsın diye. Süren bir geçiş varsa onu bekler (kilit).
     */
    fun sweepBlocking(force: Boolean) {
        lock.lock()
        try {
            sweep(force)
        } finally {
            lock.unlock()
        }
    }

    /** Veli "Durdur": bir sonraki sayfa sınırında durur, satırlar ve imleç kalır. */
    fun cancel() {
        cancelled = true
        onChanged()
    }

    private fun sweep(force: Boolean) {
        if (!lock.tryLock()) return // başka bir geçiş sürüyor
        try {
            cancelled = false
            sweepLocked(force)
        } finally {
            current = emptySet()
            lock.unlock()
            onChanged()
        }
    }

    private fun sweepLocked(force: Boolean) {
        // #60: açılış aşaması burada biter (geri yükleme + thread kurulumu).
        tally.begin()
        val wanted = allowListed()

        // Allowlist'ten (hiçbir profilde kalmamış) çıkan kanalların **satırları silinir**.
        // Filtre unutulabilir, silinmiş satır unutulamaz (ADR-0001). Tombstone kanal satırı
        // kalır: allowlist değil, türetilmiş veri.
        for (sweep in index.sweeps()) {
            if (sweep.channel !in wanted) {
                runCatching { index.removeChannel(sweep.channel) }
                    .onFailure { Log.e(TAG, "kanal indeksten çıkarılamadı: ${LogRef.of(sweep.channel.value)}", it) }
            }
        }

        if (wanted.isEmpty()) {
            onChanged()
            return
        }

        val runner = BackfillRunner(
            journal = index,
            // #60: aşama damgaları sayfanın **içinde** vuruluyor (ağ/parse sınırı orada).
            pages = ContentSourcePages(content, index, tally),
            // Runner `clock()` saniye bekliyor; `System.currentTimeMillis()` duvar saati.
            clock = { System.currentTimeMillis() / 1000 },
            isCancelled = { cancelled },
            onProgress = { progress -> publish(progress) },
        )

        for (channel in wanted) {
            if (cancelled) break
            current = current + channel
            onChanged()

            try {
                // Kanalı izlemeye al: allowlist'te yeni bir kanal varsa satır burada doğar.
                val progress = index.track(
                    channel = channel,
                    // Ad bilinmiyorsa **boş** yazılır, kimlik değil (ticket 71): indekse
                    // ham `UC…` ad olarak girmesi, o adı okuyan yüzeye kimliği taşıyordu.
                    // Ad sonradan gelince ticket 47'nin yeniden adlandırması tazeler.
                    name = nameOf(channel).orEmpty(),
                    target = BOUND_PER_CHANNEL,
                )

                // #60: Room açılışı + ilk sorgular bitti; sayfa isteği bundan sonra.
                tally.toPreparation()

                if (!force && skipByFreshness(channel, progress)) {
                    Log.i(TAG, "rss: ${LogRef.of(channel.value)} yeni video yok, tarama atlandı")
                    continue
                }
                runner.run(channel)
            } catch (t: Throwable) {
                // Tek kanalın hatası turu bitirmez: diğer kanallar indekslenmeye devam eder.
                Log.e(TAG, "kanal taranamadı: ${LogRef.of(channel.value)}", t)
            }
        }
    }

    /**
     * **RSS tazelik kararı** — tam tarama başlatmaya değer mi?
     *
     * Üç koşul birlikte: kanal hazır, son tarama **12 saatten eski** (yani tazeleme zamanı
     * gelmiş) ve RSS'in gösterdiği kimliklerin hepsi indekste. O zaman tam tarama hiçbir şey
     * eklemez — harcanan tek istek RSS olur.
     *
     * `false` dönerse tarama **yine** yapılır: RSS bilinmiyor/bozuksa temkinli taraf
     * taramaktır (tazelik bir iyileştirme, doğruluk şartı değil).
     */
    private fun skipByFreshness(channel: ChannelId, progress: BackfillProgress): Boolean {
        if (progress.state != BackfillState.READY) return false
        if (BackfillRules.isFresh(progress.lastRefreshAt, nowSeconds())) return false

        val recorded = feed.feed(channel) ?: return false
        if (recorded.videos.isEmpty()) return false
        val known = index.knownAmong(recorded.videos.map { it.videoId })
        return recorded.unseenAmong(known).isEmpty()
    }

    private fun publish(progress: BackfillProgress) {
        // #60: ilk sayfa yazıldı (store + imleç) — aşamaları tek satırda bırak ve kapan.
        tally.stop()?.let { phases -> Log.i(TAG, phases.report(tally.observedMs())) }
        Log.i(
            TAG,
            "indeks ${LogRef.of(progress.channel.value)}: ${progress.state.stored} " +
                "${progress.indexedCount}/${progress.target} " +
                "duvar=${progress.lastSeenVideoId?.let { LogRef.of(it) } ?: "-"} " +
                "sayfa=${progress.sweptPages} bozuk=${progress.degraded}",
        )
        onChanged()
    }

    private fun nowSeconds(): Long = System.currentTimeMillis() / 1000

    companion object {
        /**
         * **Açık sınır**: kanal başına en fazla bu kadar video — [BackfillRules.DEFAULT_DEPTH].
         *
         * 2026-12-14'e dek 500'di (ticket 29 önerisi; ≈17 sayfa). Ürün sahibi cihazda 500'den
         * fazla videolu iki kanalın tam 500'de durduğunu, eski videoların **aranamadığını**
         * gördü; bunu değiştirecek bir ebeveyn ayarı olmadığı için varsayılan tavana (2 000 ≈
         * 67 sayfa) çekildi. Sınır yine sessiz değil: ebeveyn ekranı "hazır · 2000/2000
         * (sınır)" yazar ve arama ekranı indeksin kısmi olabileceğini söyler. Daha derine
         * çıkmak için arayüz hâlâ yok — bu bilinçli (v1 kapsamı). Mevcut kanallar `track()`'in
         * "derinlik artırıldıysa hazır kanal yeniden doldurulur" yoluyla yeni hedefe yürür.
         */
        const val BOUND_PER_CHANNEL: Int = BackfillRules.DEFAULT_DEPTH

        private const val TAG = "EytbIndex"
    }
}
