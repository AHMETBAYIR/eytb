package dev.eytb.playback

import dev.eytb.policy.ChannelId

/**
 * Ölçülen anın üç girdisi. Hepsi tek yerde toplanır ki "sayılıyor mu" sorusunun tek bir
 * cevabı olsun — çağıran taraf `foreground || playing` kararını kendi başına kurmasın.
 */
data class SessionState(
    /** Uygulama önplanda mı (kilit ekranı **değil**: bkz. [SessionAccountant] KDoc'u). */
    val foreground: Boolean = false,

    /** Ses/video gerçekten oynuyor mu — arka planda da olsa. */
    val audioPlaying: Boolean = false,

    /** Şu an oynayan içeriğin kanalı; bilinmiyorsa `null`. */
    val channel: ChannelId? = null,
) {

    /** **Günlük bütçe** bu anda sayılıyor mu? İki kaynağın **birleşimi**. */
    val counting: Boolean get() = foreground || audioPlaying

    /**
     * Bu anda **kanal başına kullanım**'a yazılacak kanal.
     *
     * Kanal yalnızca oynatma sürerken verilir. Duraklatılmış bir videonun kanalını
     * taşımak, çocuğun feed'de gezinme süresini o kanala yazmak olurdu: "bugün 40 dakika,
     * bunun 30'u X kanalından" cümlesi o zaman yalan söylerdi.
     */
    val billableChannel: ChannelId? get() = if (audioPlaying) channel else null
}

/**
 * **Uygulamada geçirilen süre**nin muhasebesi — eski `WatchAccountant`'ın yerine.
 *
 * ## Kural, tek cümle
 *
 * Sayılan süre = uygulama **önplanda** olduğu süre ∪ **arka planda ses çaldığı** süre.
 * Video izlemek, feed'de gezinmek, duraklatıp gezinmek, ekran kapalıyken dinlemek sayılır;
 * uygulama ölüyken ya da arka planda ses yokken geçen süre sayılmaz.
 *
 * Neden bu: eski kural (`isPlaying == true`) çocuğun feed'de geçirdiği saati **bedava**
 * bırakıyordu. Uygulamayı açıp iki saat başlık kaydırmak bütçeden hiçbir şey düşürmüyordu;
 * yani bütçe "izleme süresi" olarak kalıyordu, "ekran süresi" olarak değil
 * (`docs/research/ticket-08-budget-accounting.md` §1.2 bu kuralı zaten bir seçenek olarak
 * yazıyordu; ürün sahibi 2026-12'de onu seçti).
 *
 * ## Neden hâlâ zaman, konum değil
 *
 * İçerik konumu, tick sayısı, oynatma hızı bu hesaba **hiç girmez**. Bu sınıfın konumu
 * okuyacak bir API'si yoktur, dolayısıyla "aramak bedava" kuralı kod yapısıyla korunur:
 * arama duvar saatini değiştirmez, sadece konumu değiştirir.
 *
 * ## Aralık ölçümü
 *
 * [onState] sayılan bir duruma geçişte **açık aralık** başlatır; sayılmayan bir duruma
 * geçişte kapatır ve uzunluğu `elapsedNow()` farkından verir. Kanal değişimi de bir
 * sınırdır: süre, geçtiği anda açık olan kanala yazılır (bkz. `UsageMeter` — dakikaya
 * çevirme kanal başına ayrı yapılır, böylece kırpıntı kaybolmaz).
 *
 * [tick] açık aralığı **bölerek** yayınlar: defter böylece en fazla bir tick gecikir,
 * kalıcılık (60 s'lik flush) defterin o anki hâlini yazar. Bu yüzden [tick] sık (1 s)
 * çağrılmalıdır; çağrılmazsa süre kaybolmaz ama tek büyük interval olarak ve
 * [maxIntervalMs] tavanına kırpılarak gelir — yön yine çocuğun aleyhine değil, lehine
 * yanlış olur, o yüzden tick zorunludur.
 *
 * ## Ölü bant ve tavan
 *
 * - **500 ms altı** aralık yazılmaz: oynat'a basıp hemen durmak bütçeye işlemez.
 * - **4 saat üstü** aralık [maxIntervalMs]'e kırpılır: bu, "saat bizsiz ilerledi" demektir
 *   (ticker öldü, süreç askıda kaldı) ve tamamını fatura etmek uydurma saat olurdu.
 *
 * ## Kalıcılık
 *
 * Bu sınıf **kalıcı değildir**: ölçtüğünü [sink]'e milisaniye olarak verir ve verdiğini
 * bir daha saymaz. Kuyruğun diske yazılması `BudgetPersister`'ın işidir; kayıp sınırı
 * oradaki flush aralığıdır (60 s).
 *
 * Saftır: Android tipi yok, saat enjekte edilir; bu yüzden kurallar emülatörsüz JVM
 * testinde kanıtlanır. Android'de `elapsedNow = SystemClock.elapsedRealtime` verilir —
 * `System.nanoTime()` **değil**: derin uykuda ilerlemez (T08 §3.1).
 *
 * **İş parçacığı**: durum main thread'den (yaşam döngüsü, oynatıcı), tick'ler süpervizör
 * thread'inden gelir. Aralık durumu paylaşıldığı için tüm metotlar `@Synchronized`.
 */
class SessionAccountant(
    private val elapsedNow: () -> Long,
    private val sink: (watchedMillis: Long, channel: ChannelId?) -> Unit,
    private val minBillableMs: Long = MIN_BILLABLE_MS,
    private val maxIntervalMs: Long = MAX_INTERVAL_MS,
) {

    init {
        require(minBillableMs >= 0) { "en küçük faturalanabilir süre negatif olamaz" }
        require(maxIntervalMs > 0) { "aralık tavanı pozitif olmalı: $maxIntervalMs" }
    }

    private var state: SessionState = SessionState()

    /** Açık aralığın çıpası (`elapsedRealtime`). `null` = sayılmıyor. */
    private var openSince: Long? = null

    /** Açık aralığın kanalı — değişirse aralık bölünür. */
    private var openChannel: ChannelId? = null

    private var billedMs: Long = 0L
    private var droppedIntervals: Int = 0
    private var clampedIntervals: Int = 0

    /** Teşhis ve arayüz için anlık görüntü. */
    data class Snapshot(
        val state: SessionState,
        val isOpen: Boolean,
        val billedMillis: Long,
        val droppedIntervals: Int,
        val clampedIntervals: Int,
    )

    /**
     * Yaşam döngüsü ve oynatıcı kenarları buraya. Aynı durumla tekrar çağrılmak
     * zararsızdır: sayım durumu da kanal da değişmediyse hiçbir aralık bölünmez.
     */
    @Synchronized
    fun onState(next: SessionState) {
        if (next.counting == state.counting && next.billableChannel == state.billableChannel) {
            state = next
            return
        }

        val now = elapsedNow()
        close(now)

        state = next
        if (next.counting) {
            openSince = now
            openChannel = next.billableChannel
        } else {
            openSince = null
            openChannel = null
        }
    }

    /** Açık aralığın şimdiye kadarki kısmını yayınlar ve aralığı yerinde yeniden açar. */
    @Synchronized
    fun tick() {
        if (openSince == null) return
        val now = elapsedNow()
        close(now)
        if (state.counting) openSince = now
    }

    /** Açık aralığı kapatır ve yayınlar. Süreç/servis kapanmadan önce. */
    @Synchronized
    fun finish() {
        close(elapsedNow())
        openSince = null
        openChannel = null
    }

    @Synchronized
    fun snapshot(): Snapshot = Snapshot(
        state = state,
        isOpen = openSince != null,
        billedMillis = billedMs,
        droppedIntervals = droppedIntervals,
        clampedIntervals = clampedIntervals,
    )

    /**
     * Tek kabul noktası: ölü bant, tavan ve yayın. Aralığı **kapatır**, açmaz.
     *
     * Kanal, aralık **açıldığında** geçerli olandır — aralık bittiğinde değil.
     */
    private fun close(now: Long) {
        val since = openSince ?: return
        openSince = null

        val raw = now - since
        if (raw == 0L) return

        if (raw < minBillableMs) {
            // Negatif (saat geri gitti) ve 500 ms altı blip: yazılmaz.
            droppedIntervals++
            return
        }

        val billable = if (raw > maxIntervalMs) {
            clampedIntervals++
            maxIntervalMs
        } else {
            raw
        }

        billedMs += billable
        sink(billable, openChannel)
    }

    companion object {
        /** Oynat'a basıp hemen durmak bedava: bu süreden kısa aralık yazılmaz. */
        const val MIN_BILLABLE_MS: Long = 500L

        /** Tek aralık için tavan: bundan uzun aralık "saat bizsiz ilerledi" demektir. */
        const val MAX_INTERVAL_MS: Long = 4L * 60L * 60L * 1000L
    }
}
