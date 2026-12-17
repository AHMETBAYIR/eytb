package dev.eytb.data

import dev.eytb.gate.DownloadOption
import dev.eytb.gate.VideoOption

/**
 * Oynatılacak parçayı seçme kuralları — extractor tiplerinden bağımsız, saf hesap.
 *
 * Neden ayrı: bu mantık extractor'ın `VideoStream`/`AudioStream` nesnelerine bağlı
 * olsaydı, test etmek için `ItagItem` kurmak gerekirdi ve kural sessizce bozulabilirdi.
 * Burada girdi düz veridir, kural tek bakışta okunur ve testi saniyeler sürer.
 *
 * Ürün bağlamı: ilk uygulamada `firstOrNull()` kullanılıyordu ve extractor listenin
 * başına **240p / 48 kbps** koyuyor — çocuk uygulamasında kabul edilemez.
 */
object TrackSelector {

    /** Bir akış parçasının seçim için gereken özellikleri. */
    data class Candidate(
        val itag: Int,
        /** Ör. `avc1.4d401f`, `vp9`, `mp4a.40.2`. Bilinmiyorsa boş. */
        val codec: String,
        /** Yalnızca video için anlamlı; ses için 0. */
        val height: Int,
        /** Video için bit hızı, ses için ortalama bit hızı. */
        val bitrate: Int,
        /** Video kare/sn; bilinmiyorsa `0` (menü etiketi ayrımı için). */
        val fps: Int = 0,
    )

    /** Donanım kod çözücülerin pratikte her cihazda desteklediği kodek. */
    const val H264 = "avc1"

    /**
     * **Tercih edilen** kodekler: aynı kalitede daha az veri.
     *
     * Ürün kararı: H.264'ü yalnız AV1/VP9 **yoksa** kullan. Ama tercih sırası tek başına
     * yetmez: cihazın o kodeki çözemediği durumda seçmek videoyu **açılmaz** yapar. Bu yüzden
     * çağıran taraf `supportedCodecs` verir (cihazın `MediaCodecList`'inden) ve sıra yalnız
     * desteklenenler arasında işler.
     */
    const val AV1 = "av01"
    const val VP9 = "vp9"

    const val AAC = "mp4a"

    /** Tercih sırası: AV1 → VP9 → H.264. Küçük rank = daha çok tercih edilir. */
    private fun codecRank(codec: String): Int = when {
        codec.contains(AV1, ignoreCase = true) -> 0
        isVp9(codec) -> 1
        codec.contains(H264, ignoreCase = true) -> 2
        else -> 3
    }

    /**
     * VP9 kodek dizgisi iki biçimde gelir: extractor/itag adı `vp9`, DASH/HLS manifest
     * kodek dizgisi `vp09.00.40.08` (`vp09` — sıfırlı). `"vp09".contains("vp9")` **yanlış**tır;
     * yalnız `vp9` aramak manifest kodekli adayları "bilinmeyen aile" yapıp elerdi.
     */
    private fun isVp9(codec: String): Boolean =
        codec.contains(VP9, ignoreCase = true) || codec.contains("vp09", ignoreCase = true)

    /** Cihazın çözebildiği kodek aileleri; bilinmeyen kodekler eşleşmez. */
    fun codecFamily(codec: String): String? = when {
        codec.contains(AV1, ignoreCase = true) -> AV1
        isVp9(codec) -> VP9
        codec.contains(H264, ignoreCase = true) -> H264
        else -> null
    }

    /**
     * Çoğu çocuk tabletinde 1080p+ fayda etmiyor ama veri ve batarya yakıyor.
     * 720p, keskinlik ile maliyet arasındaki denge.
     */
    const val MAX_VIDEO_HEIGHT = 720

    /**
     * Video parçası seçimi.
     *
     * Sıra (ürün kararı, 2026-12-16): **kodek önce** — AV1 → VP9 → H.264 — sonra sınıra kadar
     * en yüksek çözünürlük, sonra en yüksek bit hızı. Kodek tercihi **çözünürlükten önce**
     * gelir: video AV1 sunuyorsa 480p AV1, 720p VP9'a tercih edilir (varsa öncelikli olarak
     * AV1 → VP9 → AVC1/H.264). Kodek `supportedCodecs` dışındaysa (cihaz çözemiyorsa) hiç
     * yarışmaz. Sınırın **altında** hiç aday yoksa en küçüğü seçilir, en büyüğü değil:
     * sınırın niyeti gereksiz büyük indirmeyi önlemek.
     *
     * Dönen değer, `candidates` listesindeki **indeks**tir.
     */
    fun pickVideoIndex(
        candidates: List<Candidate>,
        maxHeight: Int = MAX_VIDEO_HEIGHT,
        supportedCodecs: Set<String> = setOf(VP9, H264),
    ): Int? = ranked(candidates, maxHeight, supportedCodecs).firstOrNull()?.index

    /**
     * Kullanıcıya **sunulan** kalite seçenekleri — çözünürlük azalan, yükseklik başına tek satır.
     *
     * ## Neden tercih sırası burada, menüde değil
     *
     * Menü yalnız *ne var* sorusunu cevaplar. Aynı yükseklikte iki kodek (VP9 + H.264) iki
     * satır olsaydı kullanıcıya anlamı olmayan bir seçim sorulurdu; NewPipe da listeyi
     * yükseklik başına tekilleştiriyor (`ListHelper.getSortedStreamVideosList`). Kalan aday,
     * seçicinin **kendi** tercih sırasına göre en iyisidir (yükseklik başına en iyi kodek).
     * Menü yükseklik azalan sıralanır; **varsayılan seçim** kodek önceliğine göre ayrıca
     * belirlenir (`pickVideoIndex`) ve o satır menüde mutlaka bulunur.
     *
     * ## Sınır (ebeveyn ayarı) menüyü de bağlar
     *
     * `maxHeight` bir üst sınırdır, yalnız varsayılan seçim için değil. Listeye sınırın
     * üstündeki bir çözünürlük koysaydık, "veri tasarrufu" açıkken menü ebeveynin
     * kapattığı kaliteyi sunardı — ayar sessizce delinirdi. Sınırın altında hiç aday yoksa
     * (nadir) mevcut en küçük aday listelenir: seçilebilir tek şey odur.
     *
     * `height`/`itag` bilinmeyen adaylar listeye girmez: menüde `0p` satırı olamaz ve
     * kimliksiz bir satır seçilemez.
     */
    fun videoOptions(
        candidates: List<Candidate>,
        maxHeight: Int = MAX_VIDEO_HEIGHT,
        supportedCodecs: Set<String> = setOf(VP9, H264),
    ): List<VideoOption> =
        ranked(candidates, maxHeight, supportedCodecs)
            .filter { it.value.height > 0 && it.value.itag > 0 }
            .distinctBy { it.value.height }
            .sortedByDescending { it.value.height }
            .map { entry ->
                VideoOption(
                    id = VideoOption.idOf(entry.value.itag),
                    height = entry.value.height,
                    codec = entry.value.codec,
                    bitrate = entry.value.bitrate,
                    fps = entry.value.fps,
                )
            }

    /**
     * Adayların tercih sırası — seçim ile menü **aynı** listeden türüyor, yoksa
     * "menüde seçili görünen kalite" ile "gerçekten oynayan temsil" çelişebilirdi.
     *
     * İlk eleman [pickVideoIndex]'in cevabıdır.
     */
    private fun ranked(
        candidates: List<Candidate>,
        maxHeight: Int,
        supportedCodecs: Set<String>,
    ): List<IndexedValue<Candidate>> {
        if (candidates.isEmpty()) return emptyList()

        val supported = candidates.withIndex().filter { c ->
            val family = codecFamily(c.value.codec)
            family != null && family in supportedCodecs
        }
        // Cihaz hiçbir bilinen kodeki çözemediğini söylüyorsa H.264'e düş: evrensel taban.
        val pool = supported.ifEmpty {
            candidates.withIndex().filter { it.value.codec.contains(H264, ignoreCase = true) }
                .ifEmpty { candidates.withIndex().toList() }
        }

        val withinCap = pool.filter { it.value.height in 1..maxHeight }
        if (withinCap.isNotEmpty()) {
            // Sıra: **kodek tercihi (AV1 → VP9 → H.264)** → çözünürlük (sınır içinde en
            // yüksek) → bit hızı. Ürün kararı (2026-12-16): varsa öncelikli olarak AV1,
            // yoksa VP9, yoksa H.264 — kodek çözünürlükten önce gelir.
            return withinCap.sortedWith(
                compareBy({ codecRank(it.value.codec) }, { -it.value.height }, { -it.value.bitrate }),
            )
        }

        // Sınırın altında hiç aday yok: en küçüğü (en az veri) başta.
        return pool.sortedWith(
            compareBy({ it.value.height }, { codecRank(it.value.codec) }, { -it.value.bitrate }),
        )
    }

    /**
     * İndirme popup'ının **isimlendirilmiş** seçenek listesi (ticket 33).
     *
     * ## Neden burada, `TrackSelector` içinde
     *
     * Sıralama bir **ürün kararı**dır ve oynatıcının seçimiyle aynı sıradan gelmek zorunda:
     * "menüde ilk satır" ile "oynayacak temsil" çelişirse kullanıcı seçtiğini almaz. Bu
     * yüzden sıra [ranked] ile aynı ölçütleri kullanıyor: kodek tercihi (AV1 → VP9 → H.264)
     * ve bit hızı. Ek olarak çözünürlük **azalan** — indirmede ilk akla gelen soru
     * "ne kadar büyük olsun", kodek ikinci soru.
     *
     * ## Cihaz yeteneği
     *
     * `supportedCodecs` **dışarıdan** gelir (cihazın `MediaCodecList`'i, `:app/CodecCapability`):
     * bu modül Android'siz derleniyor. Çözemeyeceğimiz bir kodeki listelemek, seçilebilir ama
     * **açılmaz** bir indirme sunmak olurdu. AV1 bu yüzden ancak cihaz `av01` çözüyorsa görünür.
     *
     * ## Ses-only
     *
     * Yalnız **AAC** (`mp4a`) listeleniyor: her Android cihazın AAC çözücüsü var. Opus'u
     * listelemek Media3'ün ayrı ses çözücü eklentisini gerektirir ve cihazda ölçülmedi —
     * "seçilebilir ama oynatılamaz" satır üretmemek için listeye girmiyor. Ses satırı tepe
     * bit hızına göre en fazla [MAX_AUDIO_OPTIONS] tanedir: aynı kodekin beş bit hızı
     * seçim değil, gürültü olurdu.
     *
     * ## Tavan (ticket 48) bu listeyi de bağlar
     *
     * `maxHeight` **oynatıcının** tavanıdır, indirmenin kendi tavanı değil: ikinci bir cap
     * mekanizması yok, `NewPipeContentSource` aynı `videoHeightCap()` tedarikçisini buraya
     * geçiriyor. Tavan üstündeki çözünürlük **hiç listelenmez** — devre dışı bırakılmış ya
     * da "tavan 720p" notlu bir satır, tıklanınca reddedilecek bir teklif göstermek olurdu.
     * `videoOptions`'tan farkı: sınırın altında aday yoksa **en küçüğe düşülmez**, liste boş
     * kalır (indirme bir tekliftir, "mecburen tek seçenek" değil).
     *
     * Ses satırları tavandan **etkilenmez**: yükseklikleri yok, boyutları küçük.
     *
     * @param durationSeconds demet boyutu tahmini için; `0` → `approxBytes = null` (uydurma yok).
     * @param maxHeight video satırları için üst piksel yüksekliği; `videoOptions` ile **aynı** değer.
     * @return video satırları (çözünürlük azalan) **sonra** ses satırları (bit hızı azalan).
     */
    fun downloadOptions(
        videoCandidates: List<Candidate>,
        audioCandidates: List<Candidate>,
        durationSeconds: Long,
        maxHeight: Int = MAX_VIDEO_HEIGHT,
        supportedCodecs: Set<String> = setOf(VP9, H264),
    ): List<DownloadOption> {
        // Demet toplamı: oynatıcının seçeceği ses parçası her video satırına dahil.
        val bundledAudio = audioCandidates.getOrNull(pickAudioIndex(audioCandidates) ?: -1)
        val bundledAudioBitrate = bundledAudio?.bitrate ?: 0

        val videos = videoCandidates
            .filter { it.height > 0 && it.itag > 0 }
            .filter { candidate -> codecFamily(candidate.codec) in supportedCodecs }
            // Tavan: üstündeki satır **hiç** yok (bkz. KDoc). Ses listesi aşağıda, ayrı.
            .filter { candidate -> candidate.height <= maxHeight }
            // Aynı çözünürlük + aynı kodek ailesi = tek satır; en yüksek bit hızı kalır
            // (YouTube aynı kombinasyonu bazen iki temsille sunuyor).
            .groupBy { it.height to codecFamily(it.codec) }
            .mapNotNull { (_, group) -> group.maxByOrNull { it.bitrate } }
            .sortedWith(
                compareByDescending<Candidate> { it.height }
                    .thenBy { codecRank(it.codec) }
                    .thenByDescending { it.bitrate },
            )
            .take(MAX_VIDEO_OPTIONS)
            .map { candidate ->
                DownloadOption(
                    id = DownloadOption.idOf(DownloadOption.Kind.VIDEO_AUDIO, candidate.itag),
                    kind = DownloadOption.Kind.VIDEO_AUDIO,
                    codec = codecFamily(candidate.codec) ?: candidate.codec,
                    height = candidate.height,
                    bitrateKbps = candidate.bitrate / 1000,
                    approxBytes = approxBytes(candidate.bitrate.toLong() + bundledAudioBitrate, durationSeconds),
                )
            }

        val audios = audioCandidates
            .filter { it.itag > 0 && it.codec.contains(AAC, ignoreCase = true) }
            .sortedByDescending { it.bitrate }
            .distinctBy { it.bitrate / 1000 }
            .take(MAX_AUDIO_OPTIONS)
            .map { candidate ->
                DownloadOption(
                    id = DownloadOption.idOf(DownloadOption.Kind.AUDIO, candidate.itag),
                    kind = DownloadOption.Kind.AUDIO,
                    codec = AAC,
                    height = null,
                    bitrateKbps = candidate.bitrate / 1000,
                    approxBytes = approxBytes(candidate.bitrate.toLong(), durationSeconds),
                )
            }

        return videos + audios
    }

    /** `bit/s × saniye / 8`; süre ya da bit hızı bilinmiyorsa `null` (uydurma boyut yok). */
    private fun approxBytes(bitsPerSecond: Long, durationSeconds: Long): Long? =
        if (durationSeconds <= 0L || bitsPerSecond <= 0L) null else bitsPerSecond * durationSeconds / 8L

    /** Popup'ın tek ekranda okunabilir kalması için üst sınırlar. */
    const val MAX_VIDEO_OPTIONS: Int = 6
    const val MAX_AUDIO_OPTIONS: Int = 2

    /** Hızlı başlangıçta hedeflenen en yüksek yükseklik (mobil veri/ilk segment yükü). */
    const val FAST_START_MAX_HEIGHT: Int = 480

    /**
     * **Hızlı başlangıç** seçimi (2026-12-17): "Önce hızlı aç" açıkken tercih edilen kodek
     * (AV1/VP9) beklenirken oynatılacak adayın indeksi.
     *
     * Kural: cihazın çözebildiği aileler içinde, sınır içinde (1..maxHeight) **H.264 (avc1)**
     * varsa o — donanım kod çözücü en hızlı başlar; H.264 içinde [FAST_START_MAX_HEIGHT]
     * (480p) altındakilerin en yükseği, yoksa en küçüğü. H.264 hiç yoksa sınır içindeki
     * **en küçük yükseklik** (en az ilk segment). Sınır altında hiç aday yoksa [pickVideoIndex]
     * gibi en küçük aday. `null` = aday yok.
     *
     * Bu seçim **yalnız ilk saniyeler** içindir; tercih edilen seçim arka planda çözülüp
     * aynı konumdan devralır (bkz. `FastStartPolicy`). Menüde satırı yoktur.
     */
    fun pickFastStartIndex(
        candidates: List<Candidate>,
        maxHeight: Int = MAX_VIDEO_HEIGHT,
        supportedCodecs: Set<String> = setOf(VP9, H264),
    ): Int? {
        if (candidates.isEmpty()) return null
        val supported = candidates.withIndex().filter { c ->
            val family = codecFamily(c.value.codec)
            family != null && family in supportedCodecs
        }
        val pool = supported.ifEmpty {
            candidates.withIndex().filter { it.value.codec.contains(H264, ignoreCase = true) }
                .ifEmpty { candidates.withIndex().toList() }
        }
        val withinCap = pool.filter { it.value.height in 1..maxHeight }
        val eligible = withinCap.ifEmpty { pool.filter { it.value.itag > 0 } }
        if (eligible.isEmpty()) return null

        val avc = eligible.filter { codecFamily(it.value.codec) == H264 }
        val pick: IndexedValue<Candidate> =
            if (avc.isNotEmpty()) {
                val small = avc.filter { it.value.height <= FAST_START_MAX_HEIGHT }
                if (small.isNotEmpty()) {
                    small.maxWithOrNull(compareBy({ it.value.height }, { it.value.bitrate }))!!
                } else {
                    avc.minWithOrNull(compareBy({ it.value.height }, { it.value.bitrate }))!!
                }
            } else {
                // H.264 yok: sınır içinde en küçük yükseklik (en küçük ilk segment).
                val bounded = if (withinCap.isNotEmpty()) withinCap else eligible
                bounded.minWithOrNull(compareBy({ it.value.height }, { it.value.bitrate }))!!
            }
        return pick.index
    }

    /**
     * Ses parçası seçimi: AAC tercih (uyumluluk), sonra en yüksek ortalama bit hızı.
     * Dönen değer **indeks**tir.
     */
    fun pickAudioIndex(candidates: List<Candidate>): Int? {
        if (candidates.isEmpty()) return null

        val aac = candidates.withIndex().filter {
            it.value.codec.contains(AAC, ignoreCase = true)
        }
        val pool = aac.ifEmpty { candidates.withIndex().toList() }

        return pool.maxByOrNull { it.value.bitrate }?.index
    }

    /** `"720p60"` → 720. Bilinmeyen biçimde 0 (sıralamada en alta düşer). */
    fun heightOf(resolution: String?): Int =
        Regex("\\d+").find(resolution.orEmpty())?.value?.toIntOrNull() ?: 0
}
