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

    /** Donanım kod çözücülerin pratikte her cihazda desteklediği kodekler. */
    const val H264 = "avc1"
    const val AAC = "mp4a"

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
    ): Int? {
        if (candidates.isEmpty()) return null

        val h264 = candidates.withIndex().filter {
            it.value.codec.contains(H264, ignoreCase = true)
        }
        val pool = h264.ifEmpty { candidates.withIndex().toList() }

        val withinCap = pool.filter { it.value.height in 1..maxHeight }
        if (withinCap.isNotEmpty()) {
            return withinCap.maxWithOrNull(
                compareBy({ it.value.height }, { it.value.bitrate }),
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
