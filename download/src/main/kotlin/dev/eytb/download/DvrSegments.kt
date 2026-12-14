package dev.eytb.download

/**
 * DVR kaydının **parça (segment) planı** — DASH `SegmentTemplate` + `SegmentTimeline`'ın
 * indirici için gereken üç alanı.
 *
 * ## Neden bayt aralığı değil
 *
 * Normal bir YouTube videosu tek dosyadır ve `Range: bytes=…` ile indirilir. Yayını
 * **bitmiş** canlı yayının DVR kaydı böyle değil: extractor'ın
 * `YoutubePostLiveStreamDvrDashManifestCreator`'ı manifeste
 * `<SegmentTemplate startNumber="0" media="BASE&sq=$Number$">` ve
 * `<SegmentTimeline><S d="…" r="segmentCount"/></SegmentTimeline>` yazıyor
 * (`references/newpipeextractor/.../YoutubeDashManifestCreatorsUtils.java:519-546`).
 * Yani kayıt, `sq=0 … sq=N` numaralı ayrı HTTP kaynaklarından oluşuyor; taban URL `sq`
 * olmadan istendiğinde 404 dönüyor (üreticinin kendi KDoc'u bunu söylüyor). Ticket 37'nin
 * "DVR indirilemiyor" bulgusu tam olarak buradan geliyordu: hat `Range` ile **tek** dosya
 * indiriyor, elde ise numaralı parçalar var.
 *
 * ## Sıra ve bütünlük
 *
 * Parçalar **sırayla**, dosyanın sonuna eklenerek yazılıyor: `sq=0` (başlangıç kümesi dahil
 * ilk parça) + `sq=1` + … sırası, DASH oynatıcısının gördüğü sıranın aynısı. DVR
 * manifestinde ayrı bir `initialization` segmenti **yok** (üretici onu yalnız OTF'a yazıyor),
 * yani birleştirme sonucu baştan sona eksiksiz bir fragmented MP4 oluyor — mux aşaması
 * herhangi bir fMP4 gibi okuyor.
 *
 * @property template `media` şablonu; `$Number$` yer tutucusunu taşır (`…&sq=$Number$`).
 * @property first `startNumber` — DVR için üretici `0` yazıyor.
 * @property count **parça sayısı** (`<S r="N">` → `N+1`; DASH'te `r` *tekrar* sayısıdır).
 * @property estimatedBytes sunucudan öğrenilemeyen toplam boyut tahmini
 *   (`bitrate × süre`). `0` = tahmin yok: ön kontrol fail-closed davranır.
 */
data class SegmentPlan(
    val template: String,
    val first: Int,
    val count: Int,
    val estimatedBytes: Long = 0,
) {
    init {
        require(template.contains(TEMPLATE_PLACEHOLDER)) {
            "parça şablonu $TEMPLATE_PLACEHOLDER taşımıyor: $template"
        }
        require(first >= 0) { "startNumber negatif: $first" }
        require(count > 0) { "parça sayısı pozitif olmalı: $count" }
    }

    /** Son parçanın numarası (`sq`). */
    val last: Int get() = first + count - 1

    /** `n` numaralı parçanın adresi. */
    fun urlOf(number: Int): String = template.replace(TEMPLATE_PLACEHOLDER, number.toString())

    companion object {
        /** DASH `$Number$` yer tutucusu — Media3 ve extractor aynı biçimi kullanıyor. */
        const val TEMPLATE_PLACEHOLDER = "\$Number\$"
    }
}

/**
 * DVR DASH manifestinden [SegmentPlan] çıkarma.
 *
 * ## Neden manifestten, neden `:data-extractor`'da değil
 *
 * Parça sayısı operatörde **yok**: `X-Head-Seqnum` başlığından geliyor ve o başlığı yalnız
 * üretici okuyor, sonra manifeste `<S r="…">` olarak yazıyor. Manifesti `:download`'a
 * `VideoStreams` zaten taşıyor (`audioDashManifest`/`videoDashManifest`) — yani doğru
 * kaynak, oynatıcının da kullandığı belgenin kendisi. Ayrı bir alan icat etmek, bayat
 * manifest ile taze plan arasında yeni bir uyumsuzluk sınıfı açardı.
 *
 * Ayrıştırma **fail-closed**: beklenen öznitelik yoksa `null`, çağıran indirmeyi reddeder.
 * Uydurma bir plan üretmek, eksik parçalarla yarım bir MP4 üretmek demek olurdu.
 */
object DvrSegments {

    private val MEDIA = Regex("""media="([^"]+)"""")
    private val START = Regex("""startNumber="(\d+)"""")
    private val REPEAT = Regex("""<S\b[^>]*\br="(\d+)"""")
    private val REPRESENTATION_START = Regex("""<Representation\b""")

    /**
     * @param manifest `DashManifests.postLiveDvr` çıktısı (tek `Representation`).
     * @param bitrateBps parçanın bit hızı (`StreamTrack.bitrate`); tahmin için.
     * @param durationSeconds kaydın süresi; tahmin için.
     * @return plan, ya da manifest DVR biçiminde değilse `null`.
     */
    fun planOf(manifest: String?, bitrateBps: Int, durationSeconds: Long): SegmentPlan? {
        val text = manifest?.trim().orEmpty()
        if (text.isEmpty()) return null

        // DVR manifestinde `initialization` **yok** (üretici onu yalnız OTF'a yazıyor).
        // Varsa bu bir OTF manifestidir: parça sayısı bilinmiyor, indirme planı kurulamaz.
        if (text.contains("initialization=")) return null

        val media = MEDIA.find(text)?.groupValues?.get(1) ?: return null
        val template = media.replace("&amp;", "&")
        val repeat = REPEAT.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val first = START.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0

        return SegmentPlan(
            template = template,
            first = first,
            // `<S r="N">`: N kez **tekrar** → N+1 parça.
            count = repeat + 1,
            estimatedBytes = estimate(bitrateBps.toLong(), durationSeconds),
        )
    }

    /**
     * `bitrate` (bit/s) × süre → bayt. DVR'da toplam boyut sunucudan öğrenilemiyor
     * (her parça kendi kaynağı), yani ön kontrolün elinde yalnız tahmin var. Tahmin
     * **sıfır** ise ölçüm sayılmaz: ön kontrol reddeder, sessizce başlamaz.
     */
    private fun estimate(bitrateBps: Long, durationSeconds: Long): Long {
        if (bitrateBps <= 0L || durationSeconds <= 0L) return 0L
        return bitrateBps / 8L * durationSeconds
    }

    /** Manifest gerçekten tek `Representation`'lı bir DVR belgesi mi (teşhis için). */
    fun looksLikeDvrManifest(manifest: String?): Boolean =
        manifest?.let { REPRESENTATION_START.containsMatchIn(it) && planOf(it, 0, 0) != null } == true
}
