package dev.eytb.data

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
        codec.contains(VP9, ignoreCase = true) -> 1
        codec.contains(H264, ignoreCase = true) -> 2
        else -> 3
    }

    /** Cihazın çözebildiği kodek aileleri; bilinmeyen kodekler eşleşmez. */
    fun codecFamily(codec: String): String? = when {
        codec.contains(AV1, ignoreCase = true) -> AV1
        codec.contains(VP9, ignoreCase = true) -> VP9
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
     * Sıra: H.264 tercih (evrensel donanım desteği) → sınıra kadar en yüksek çözünürlük →
     * en yüksek bit hızı. Sınırın **altında** hiç aday yoksa en küçüğü seçilir, en büyüğü
     * değil: sınırın niyeti gereksiz büyük indirmeyi önlemek.
     *
     * Dönen değer, `candidates` listesindeki **indeks**tir.
     */
    fun pickVideoIndex(
        candidates: List<Candidate>,
        maxHeight: Int = MAX_VIDEO_HEIGHT,
        /**
         * Cihazın çözebildiği kodek aileleri (`av01`, `vp9`, `avc1`).
         *
         * **Varsayılan AV1'i içermez** — bilinçli: bu modül Android'siz (testler ve canary
         * burada koşuyor), yeteneği yalnız `:app` bilebilir. `:app` `MediaCodecList`'ten
         * gerçek listeyi geçirir; wiring unutulursa AV1 seçilmez, çözemeyeceğimiz bir akış
         * yüklenmez. VP9 varsayılanda var: Android 10+ cihazlarda yazılım çözücüsü yaygın.
         */
        supportedCodecs: Set<String> = setOf(VP9, H264),
    ): Int? {
        if (candidates.isEmpty()) return null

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
            // Sıra: çözünürlük (görsel kalite) → **kodek tercihi** (aynı kalitede daha az veri)
            // → bit hızı. Kodek ikinci sırada, çünkü 480p AV1'i 720p VP9'a tercih etmek
            // kullanıcıya daha kötü görüntü verirdi.
            return withinCap.minWithOrNull(
                compareBy({ -it.value.height }, { codecRank(it.value.codec) }, { -it.value.bitrate }),
            )?.index
        }

        return pool.minByOrNull { it.value.height }?.index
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
