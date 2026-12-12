package dev.eytb.playback

/**
 * İzleme süresi muhasebesi — **R1** (`docs/research/ticket-08-budget-accounting.md` §1.2, §7.1).
 *
 * ## Kural, tek cümle
 *
 * `isPlaying == true` bir **açık aralık** açar; `isPlaying == false` kapatır ve aralığın
 * uzunluğu `elapsedRealtime()` farkıdır. İçerik konumu, tick sayısı, oynatma hızı bu
 * hesaba **hiç girmez**.
 *
 * Neden bu ve neden yalnızca bu:
 *
 * - **Duraklatma / tamponlama / ses odağı kaybı** `isPlaying == false` demektir; ayrı bir
 *   özel durum yazmaya gerek yok, yanlışlıkla fatura da kesilmez.
 * - **Arama (seek) bedavadır.** Aranan 10 dakika `getCurrentPosition()`'ı değiştirir, duvar
 *   saatini değiştirmez. Bu sınıfın konumu okuyacak bir API'si **yoktur** — kural kod
 *   yapısıyla da yasaklanmıştır ([onSeek] yalnızca teşhis sayacı tutar).
 * - **Arka planda çalan ses faturalanır.** Görünürlük bir kenar üretmez, dolayısıyla
 *   aralık kapanmaz; ekran kapalıyken dinlemek bütçeyi tüketir (story 18).
 * - **Derin uyku.** `elapsedRealtime()` uykuda da ilerler; geciken bir tick tüm aralığı
 *   faturalar. Yön doğru: çocuk geç durur, eksik ödemez.
 *
 * ## Kalıcılık ve ölüm
 *
 * Bu sınıf kalıcı değildir; [sink]'e **milisaniye** verir ve verdiğini bir daha saymaz.
 * Süreç öldürülürse en fazla son flush'tan sonraki kuyruk kaybolur; kuyruk
 * [flushIntervalMs] ile sınırlıdır çünkü servis her saniye [tick] çağırır (§2.4).
 * Sözleşme: `kayıp ≤ flushIntervalMs`.
 *
 * ## Neden kendi defteri yok
 *
 * Tek defter `:policy`'deki `BudgetLedger`. [sink] oraya giden yoldur; burada ikinci bir
 * sayaç tutulmaz — yalnızca *henüz verilmemiş* milisaniyeler bekler.
 *
 * Saftır: Android tipi yok, saat enjekte edilir ([elapsedNow]), bu yüzden emülatörsüz
 * JVM testinde kuralları kanıtlanır.
 *
 * **İş parçacığı**: kenarlar oynatıcı thread'inden, tick'ler servisin kendi thread'inden
 * gelir. Aralık durumu paylaşıldığı için tüm metotlar `@Synchronized`.
 */
class WatchAccountant(
    private val elapsedNow: () -> Long,
    private val sink: (watchedMillis: Long) -> Unit,
    private val flushIntervalMs: Long = FLUSH_INTERVAL_MS,
    private val minBillableMs: Long = MIN_BILLABLE_MS,
    private val maxSessionMs: Long = MAX_SESSION_MS,
) {

    init {
        require(flushIntervalMs > 0) { "flush aralığı pozitif olmalı: $flushIntervalMs" }
        require(minBillableMs >= 0) { "en küçük faturalanabilir süre negatif olamaz" }
        require(maxSessionMs > 0) { "oturum tavanı pozitif olmalı: $maxSessionMs" }
    }

    /** Açık aralığın çıpası: `isPlaying == true` olduğu andaki `elapsedRealtime()`. */
    private var openSince: Long? = null

    /** Kapanmış aralıkların toplamı (kırpılmış, en küçük süreden küçükler atılmış). */
    private var closedMs: Long = 0L

    /** [sink]'e şimdiye kadar verilen toplam. */
    private var billedMs: Long = 0L

    private var lastFlushAt: Long = 0L
    private var droppedIntervals: Int = 0
    private var clampedIntervals: Int = 0
    private var seenSeeks: Int = 0

    /** Bir anlık görüntü: testler ve arayüz geri sayımı için. */
    data class Snapshot(
        val isOpen: Boolean,
        val watchedMillis: Long,
        val billedMillis: Long,
        val unbilledMillis: Long,
        val droppedIntervals: Int,
        val clampedIntervals: Int,
        val seeks: Int,
    )

    /**
     * `Player.Listener.onIsPlayingChanged` → buraya. Kenar **tekrarı** yok sayılır: iki kez
     * `true` iki aralık açmaz (§5.3 "iki oynatma iki kez faturalanamaz").
     */
    @Synchronized
    fun onPlayingChanged(isPlaying: Boolean) {
        val now = elapsedNow()
        if (isPlaying) {
            if (openSince != null) return
            openSince = now
            lastFlushAt = now
            return
        }

        // Kapanış: aralığı ölç, kurallara göre kabul et, sonra *zorunlu* flush.
        val since = openSince ?: run {
            flush(now, force = true)
            return
        }
        val watched = (now - since).coerceAtLeast(0L)
        openSince = null
        accept(watched)
        flush(now, force = true)
    }

    /**
     * Her saniye çağrılır (servisin kendi thread'i). Yalnızca [flushIntervalMs] dolduysa
     * yazar; arada geçen süre ZATEN sayılmıştır, tick sayısı hiçbir şey ifade etmez.
     */
    @Synchronized
    fun tick() {
        flush(elapsedNow(), force = false)
    }

    /**
     * `onPositionDiscontinuity(SEEK)` → buraya. **Fatura kesmez.**
     *
     * Metot bilerek var: "arama bedava" kuralı kodda bir *davranış* olarak dursun, bir
     * yorum satırı olarak kalmasın. Burada yalnızca teşhis sayacı artar.
     */
    @Synchronized
    fun onSeek() {
        seenSeeks++
    }

    /** Açık aralığı kapatır ve kuyruğu yazar. Süreç ölmeden önce / servis kapanırken. */
    @Synchronized
    fun finish() {
        onPlayingChanged(false)
    }

    @Synchronized
    fun snapshot(): Snapshot {
        val now = elapsedNow()
        val watched = watchedTotal(now)
        return Snapshot(
            isOpen = openSince != null,
            watchedMillis = watched,
            billedMillis = billedMs,
            unbilledMillis = (watched - billedMs).coerceAtLeast(0L),
            droppedIntervals = droppedIntervals,
            clampedIntervals = clampedIntervals,
            seeks = seenSeeks,
        )
    }

    /** Kırpıntısız, sınır durumları için: aralık kabulü tek yerde. */
    private fun accept(watched: Long) {
        when {
            watched < minBillableMs -> droppedIntervals++
            watched > maxSessionMs -> {
                clampedIntervals++
                closedMs += maxSessionMs
            }
            else -> closedMs += watched
        }
    }

    private fun watchedTotal(now: Long): Long {
        val since = openSince ?: return closedMs
        val open = (now - since).coerceIn(0L, maxSessionMs)
        return closedMs + open
    }

    private fun flush(now: Long, force: Boolean) {
        val due = now - lastFlushAt >= flushIntervalMs
        if (!due && !force) return
        lastFlushAt = now

        val pending = watchedTotal(now) - billedMs
        if (pending <= 0L) return
        billedMs += pending
        sink(pending)
    }

    companion object {
        /**
         * §2.3 / §8.2: yazma sıklığı değil, **kayıp sınırı** bu sayıyı belirler. 15 s =
         * süreç öldürülürse en fazla 15 s'lik izleme faturasızdır.
         */
        const val FLUSH_INTERVAL_MS: Long = 15_000L

        /** §1.3.9: 500 ms altı bir blip faturaya yazılmaz; oynat'a basıp durmak bedava. */
        const val MIN_BILLABLE_MS: Long = 500L

        /** §1.3.7: 4 saatten uzun tek aralık "saat bizsiz ilerledi" demektir, kırpılır. */
        const val MAX_SESSION_MS: Long = 4L * 60L * 60L * 1000L
    }
}
