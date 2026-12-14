package dev.eytb.index

/**
 * #60 — **ilk indeks sayfası** nerede zaman harcıyor?
 *
 * ## Neden bu tip var
 *
 * `docs/research/architecture-options.md` §2 ilk sayfayı `≈4 600 ms` olarak ölçtü ama
 * *içini* bölmedi ("ağ ve parse'ın kendi aralarındaki bölünmesi ölçülmedi"). Bu dosya o
 * bölünmeyi **hesaplanabilir** yapıyor: `:app` yalnız damga vuruyor, sayılar burada
 * toplanıyor. Böylece "toplam ölçülen süreye yakınsıyor mu" sorusu cihazsız test edilir
 * (`FirstPageTallyTest`).
 *
 * ## Aşamalar bir **zaman bölümü**, ayrı sayaçlar değil
 *
 * Damgalar sırayla vurulur ([FirstPageTally.begin] → [FirstPageTally.toPreparation] →
 * [FirstPageTally.toFetch] → [FirstPageTally.toUpsert] → [FirstPageTally.stop]), her aşama
 * iki ardışık damga arasıdır. Tek istisna ağ/parse ayrımı: ağ süresi fetcher'ın kendi
 * sayacından **düşülür** (aşama içinde sürekli bir aralık olmadığı için bölünemez), kalan
 * parse sayılır. Yani toplam, tanımı gereği ölçülen pencereye eşit çıkar — sayı **kanıt**
 * değil, damgaların tutarlılık denetimi.
 *
 * @property startupMs süreç başlangıcı → tarama başlangıcı (geri yükleme, thread kurulumu).
 * @property dbMs Room açılışı + ilk sorgular (indeks listesi, kanal `track`).
 * @property prepareMs tazelik kararı (RSS isteği dahil) + `journal.load`.
 * @property networkMs ilk sayfanın **ağ** payı (fetcher sayacından).
 * @property parseMs ilk sayfanın ağ dışı payı (extractor ayrıştırması + eşleme).
 * @property upsertMs `knownAmong` + `store` + imlecin diske yazımı.
 */
data class FirstPagePhases(
    val startupMs: Long,
    val dbMs: Long,
    val prepareMs: Long,
    val networkMs: Long,
    val parseMs: Long,
    val upsertMs: Long,
) {

    /** Aşamaların toplamı — ölçülen ilk-sayfa penceresiyle karşılaştırılır. */
    val totalMs: Long get() = startupMs + dbMs + prepareMs + networkMs + parseMs + upsertMs

    /** En büyük aşama: adı + süresi (rapor "hangi aşama baskın" sorusunu buradan yanıtlar). */
    fun dominant(): Pair<String, Long> = listOf(
        "açılış" to startupMs,
        "db" to dbMs,
        "hazırlık" to prepareMs,
        "ağ" to networkMs,
        "parse" to parseMs,
        "upsert" to upsertMs,
    ).maxBy { it.second }

    /** Toplamın binde kaçı — [phase] bu toplamda ne kadar yer tutuyor. */
    fun sharePermille(phaseMs: Long): Int =
        if (totalMs <= 0L) 0 else ((phaseMs * 1000L) / totalMs).toInt()

    /** Ölçülen pencereden sapma, binde (mutlak). */
    fun deviationPermille(observedMs: Long): Int {
        if (observedMs <= 0L) return 0
        val diff = kotlin.math.abs(totalMs - observedMs)
        return ((diff * 1000L) / observedMs).toInt()
    }

    /**
     * Aşama toplamı ölçülen süreye yakınsıyor mu?
     *
     * Tolerans **±%10**: daha sıkısı, damga aralıklarındaki (ağ sayacı okuması, imleç
     * yazımının `onProgress`'e kadarki kuyruğu) mikrosaniyeleri ölçmeye çalışıp yanlış bir
     * kesinlik iddia etmek olurdu. Tolerans büyütülmez: dışına çıkıyorsa bölünme yanlıştır.
     */
    fun agreesWith(observedMs: Long, tolerancePermille: Int = TOLERANCE_PERMILLE): Boolean =
        observedMs > 0L && deviationPermille(observedMs) <= tolerancePermille

    /** Cihazda tek `Log.i` satırı — sayı odaklı, tek satır. */
    fun report(observedMs: Long): String =
        "ilk sayfa: toplam=$totalMs ms ölçülen=$observedMs ms " +
            "sapma=${permilleText(deviationPermille(observedMs))}" +
            " · açılış=$startupMs db=$dbMs hazırlık=$prepareMs " +
            "ağ=$networkMs parse=$parseMs upsert=$upsertMs" +
            " · baskın=${dominant().let { (name, ms) -> "$name ${sharePermille(ms)}‰" }}"

    companion object {
        /** ±%10 (`AGENTS.md`: ölçüm iddiası tolerans büyüterek kurtarılmaz). */
        const val TOLERANCE_PERMILLE: Int = 100

        /** Binde → "%4,3" (Türkçe ondalık virgül, `Locale` çağrısı yok). */
        internal fun permilleText(permille: Int): String =
            "%${permille / 10},${permille % 10}%"
    }
}

/**
 * İlk sayfanın aşama damgaları (ticket 60). **Süreç başına tek** örnek.
 *
 * ## Yalnız ilk sayfa
 *
 * [running] ilk [stop] ile kapanır; sonraki sayfalar/kanallar `System.nanoTime` bile
 * okumaz (`if (!running) return` ilk satır), yani ölçüm kendi kendini kapatıyor. Cihazda
 * sayfa 1 dışında log satırı düşmez.
 *
 * ## Neden `clock` parametresi
 *
 * Üretimde `SystemClock.uptimeMillis` (ekran uykusunda duran saat, `Process.getStartUptimeMillis`
 * ile aynı taban), testte sahte sayaç: damgalar saniyenin altında oynuyor ve testin
 * gerçek zaman beklememesi gerekiyor.
 *
 * @param processStartMs süreç başlangıcı (`Process.getStartUptimeMillis`) — açılış aşaması
 *   buradan ölçülür, yani `Application.onCreate` öncesi (dex/class-init) de harcamaya dahil.
 * @param networkMs fetcher'ın **kümülatif** ağ sayacı; ağ/parse ayrımı bu farktan çıkar.
 */
class FirstPageTally(
    private val processStartMs: Long,
    private val clock: () -> Long,
    private val networkMs: () -> Long = { 0L },
) {

    private var running = true
    private var tBegin = -1L
    private var tPrep = -1L
    private var tFetch = -1L
    private var tUpsert = -1L
    private var netAtFetch = -1L

    /** İlk sayfa hâlâ ölçülüyor mu? (Ölçüm kapanınca kalıcı olarak `false`.) */
    fun running(): Boolean = running

    /** Tarama başladı: açılış aşaması burada biter. */
    fun begin() {
        if (!running || tBegin >= 0L) return
        tBegin = clock()
    }

    /** Room açılışı + ilk sorgular bitti (kanal `track`'ten sonra). */
    fun toPreparation() {
        if (!running || tBegin < 0L || tPrep >= 0L) return
        tPrep = clock()
    }

    /** Sayfa isteği başladı — hazırlık (RSS, `journal.load`) burada biter. */
    fun toFetch() {
        if (!running || tPrep < 0L || tFetch >= 0L) return
        tFetch = clock()
        netAtFetch = networkMs()
    }

    /** Sayfa yazılmaya başladı — ağ bitti, `knownAmong` geliyor. */
    fun toUpsert() {
        if (!running || tFetch < 0L || tUpsert >= 0L) return
        tUpsert = clock()
    }

    /**
     * Ölçümü kapatır: ya aşamalar ya `null` (ilk sayfa hiç istenmediyse — örneğin
     * allowlist boş ya da ilk kanal tazelikten atlandı).
     */
    fun stop(): FirstPagePhases? {
        if (!running) return null
        val start = tBegin
        if (start < 0L) {
            running = false
            return null
        }
        // **Sayfa henüz yazılmadı**: `BackfillRunner` ilk `persist`'i pencere isteğinden
        // *önce* yapıyor (başlama damgası). O ilerleme bir ilk sayfa değil; ölçüm kapanmaz,
        // gerçek sayfa yazıldığında kapanır.
        if (tFetch < 0L || tUpsert < 0L) return null
        running = false

        val end = clock()
        val prep = if (tPrep in start..end) tPrep else start
        val fetch = if (tFetch in prep..end) tFetch else prep
        val upsert = if (tUpsert in fetch..end) tUpsert else end

        val pageMs = (upsert - fetch).coerceAtLeast(0L)
        val netMs = if (tFetch in prep..end && netAtFetch >= 0L) {
            (networkMs() - netAtFetch).coerceIn(0L, pageMs)
        } else {
            0L
        }

        return FirstPagePhases(
            startupMs = (start - processStartMs).coerceAtLeast(0L),
            dbMs = (prep - start).coerceAtLeast(0L),
            prepareMs = (fetch - prep).coerceAtLeast(0L),
            networkMs = netMs,
            parseMs = pageMs - netMs,
            upsertMs = (end - upsert).coerceAtLeast(0L),
        )
    }

    /** Süreç başlangıcından bu yana geçen süre — karşılaştırmanın **ölçülen** tarafı. */
    fun observedMs(): Long = (clock() - processStartMs).coerceAtLeast(0L)
}
