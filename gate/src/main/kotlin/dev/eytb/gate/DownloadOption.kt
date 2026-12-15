package dev.eytb.gate

/**
 * İndirme popup'ının **tek satırı**: hangi çözünürlük, hangi kodek, tahmini boyut.
 *
 * ## Kimlik taşır, **adres taşımaz**
 *
 * [VideoOption] ile aynı sözleşme (ADR-0001): bu tür bir *teklif*tir, bir *izin* değil.
 * Listedeki `id` indirme başlarken `ContentSource.streams(video, option)`'a **geri verilir**
 * ve kapı o çağrıda yeniden karar verir. Adres taşısaydı liste, kapının dışında dolaşan bir
 * yetenek belgesi olurdu — indirilen baytlar denetimden geçmemiş bir videoya ait olabilirdi.
 * Bu yüzden türde `url` alanı **yoktur** ve olmamalıdır (`seçenek kimliği taşır, url taşımaz`
 * testi bunu yansımayla denetler).
 *
 * ## Neden `kind` var
 *
 * ADR-0010: indirme bir **iz demeti**dir. `VIDEO_AUDIO` iki dosya (video + ses) üretir,
 * `AUDIO` tek dosya. Yani seçim yalnız "hangi kalite" değil, "kaç iz" sorusunu da cevaplıyor;
 * bunu UI'ın tahmin etmesi (ör. `height == null` ise ses-only) sessiz bir varsayım olurdu.
 */
data class DownloadOption(
    /**
     * Kararlı kimlik: `video-<itag>` (video+ses) ya da `audio-<itag>` (yalnız ses).
     *
     * `video-` öneki **[VideoOption.idOf]** ile **aynı** ad alanındadır: oynatıcı menüsündeki
     * `720p` satırı ile indirme popup'ındaki `720p` satırı aynı temsili gösterir. Bu bilinçli:
     * iki liste aynı `itag`'dan türüyor ve `itag` temsil başına sabit.
     */
    val id: String,
    val kind: Kind,
    /** Kodek **ailesi**: `av01`, `vp9`, `avc1`, `mp4a`. Kullanıcıya `AV1`/`H.264`/`AAC` diye yazılır. */
    val codec: String,
    /** Piksel yüksekliği (`720`); ses-only'de `null` — uydurma bir `0` "0p" satırı üretirdi. */
    val height: Int? = null,
    /** Tepe bit hızı (kbit/s) — aynı satırın okunur künyesi. */
    val bitrateKbps: Int? = null,
    /**
     * Tahmini **demet** boyutu (bayt): video seçeneğinde video **+** oynatıcının seçtiği ses,
     * ses-only'de yalnız ses. `null` = süre/bit hızı bilinmiyor.
     *
     * `Content-Length` değil `bitrate × süre`: fiyat sormak için ilk bayta kadar ağ isteği
     * harcamak, popup'ı açarken ikinci bir tur atmak olurdu. Değer bir **üst sınırdır**
     * (tepe bit hızı) ve UI `≈` ile yazar — `DownloadSheetChoices`'ın bugünkü davranışı.
     */
    val approxBytes: Long? = null,
) {

    /** Yalnız ses mi iniyor? (ADR-0010: tek izli demet.) */
    val audioOnly: Boolean get() = kind == Kind.AUDIO

    /** İz demetinin kaç dosya üreteceği — popup "toplam" derken bunu kastediyor. */
    val trackCount: Int get() = if (kind == Kind.VIDEO_AUDIO) 2 else 1

    enum class Kind {
        /** Video + ses: iki iz, iki dosya (mux yok). */
        VIDEO_AUDIO,

        /** Yalnız ses: tek iz, tek dosya. */
        AUDIO,

        /**
         * **Tek dosya (muxed progressive)** — yedek videolarda (web_embedded) itag 18:
         * ses + görüntü aynı dosyada, bayt aralığı yoktur; `.mp4` tek dosya iner
         * (ADR-0028, ADR-0010'un "mux yok" kuralının kaynak zaten muxed olduğu istisnası).
         */
        MUXED,
    }

    companion object {
        /** Yalnız-ses kimliğinin öneki. */
        const val AUDIO_PREFIX: String = "audio-"

        /** Video+ses kimliğinin öneki — [VideoOption.idOf] ile aynı. */
        const val VIDEO_PREFIX: String = "video-"

        /** Tek dosyalık (muxed) kimliğinin öneki (`single-18`). */
        const val SINGLE_PREFIX: String = "single-"

        /** `itag` → seçenek kimliği. `itag` temsil başına sabit, yani kimlik yeniden üretilebilir. */
        fun idOf(kind: Kind, itag: Int): String = when (kind) {
            Kind.VIDEO_AUDIO -> VideoOption.idOf(itag)
            Kind.AUDIO -> "$AUDIO_PREFIX$itag"
            Kind.MUXED -> "$SINGLE_PREFIX$itag"
        }

        /** Kimlikten `itag`; tanınmayan biçimde `null` (uydurma kimlik kapıyı açmaz). */
        fun itagOf(id: String): Int? = when {
            id.startsWith(AUDIO_PREFIX) -> id.removePrefix(AUDIO_PREFIX).toIntOrNull()
            id.startsWith(SINGLE_PREFIX) -> id.removePrefix(SINGLE_PREFIX).toIntOrNull()
            id.startsWith(VIDEO_PREFIX) -> id.removePrefix(VIDEO_PREFIX).toIntOrNull()
            else -> null
        }

        /** Kimlikten tür; tanınmayan biçimde `null`. */
        fun kindOf(id: String): Kind? = when {
            id.startsWith(AUDIO_PREFIX) -> Kind.AUDIO
            id.startsWith(SINGLE_PREFIX) -> Kind.MUXED
            id.startsWith(VIDEO_PREFIX) -> Kind.VIDEO_AUDIO
            else -> null
        }

        /**
         * **Yalnız türü** bilinen bir kimlik — liste yeniden çözüldüğünde satır artık
         * listede olmasa bile seçimin *şekli* (yalnız ses / video+ses) kaybolmasın diye.
         *
         * Kodek/boyut boş: indirme kararı onlara bakmıyor (rota ve roller kimlikten geliyor),
         * yalnız gösterim alanları. Uydurma bir boyut yazmak `≈` etiketini yalan yapardı.
         */
        fun kindOnly(id: String): DownloadOption? = kindOf(id)?.let { kind ->
            DownloadOption(id = id, kind = kind, codec = "")
        }
    }
}
