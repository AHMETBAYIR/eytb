package dev.eytb.data

/**
 * Bir akışın **türü**: canlı mı, yayın bittikten sonraki kayıt mı, yoksa normal video mu?
 *
 * Extractor'ın `StreamType` enum'unun ürüne giren üç değeri. Neden doğrudan extractor tipi
 * değil: yönlendirme kuralı **ağsız ve extractorsuz** test edilebilsin (bu modülün geri
 * kalanı gibi). Çeviri tek yerde: `NewPipeContentSource.natureOf`.
 */
internal enum class StreamNature {

    /** `LIVE_STREAM` — yayın **şu an** sürüyor. */
    LIVE,

    /** `POST_LIVE_STREAM` — yayın bitti, DVR kaydı hâlâ segment tabanlı. */
    POST_LIVE_DVR,

    /** `VIDEO_STREAM` (ve bilinmeyen): normal kayıt. */
    ON_DEMAND,
}

/** Akışın teslim biçimi — extractor'ın `DeliveryMethod`'ının ürüne giren iki değeri. */
internal enum class Delivery {

    /** Tek parça dosya + bayt aralıkları (`progressive`). */
    PROGRESSIVE,

    /** Numaralı parçalar (OTF/DVR) — bayt aralığı yok. */
    DASH,
}

/**
 * Bir akışı **hangi üreticinin** oynatılabilir hale getireceği.
 *
 * ## Neden ayrı ve neden tablo (ticket 37)
 *
 * Ticket'ın varsayımı "canlıyı `YoutubeOtfDashManifestCreator` ile oynat" idi. **Ölçüm
 * bunu çürüttü** (2026-12-13, Sky News canlı yayını — `docs/research/ticket-37-live.md`):
 *
 * - Extractor'ın iki DASH üreticisi de akışın **ilk** parçasını ister (`&sq=0`).
 *   Saatlerdir açık bir canlı yayında o parça sunulmuyor: `sq=0` → **HTTP 404**, buna
 *   karşılık canlı ucun yakınındaki `sq` değerleri → **200**. Yani `sq=0`'dan manifest
 *   üretmeye çalışan üretici, çalışan bir canlı yayında hiçbir zaman başarılı olamaz.
 * - Extractor'ın kendi yorumu da bu: `YoutubeOtfDashManifestCreator` KDoc'u "OTF akışlar
 *   **videolarda** bulunur; çoğunlukla az izlenen ya da yeni normal videoya dönüştürülmüş
 *   yayınlar" diyor; NewPipe uygulaması canlı için `ResolverException("DASH manifest
 *   generation of YouTube livestreams is not supported")` fırlatıyor.
 * - Canlı için extractor'ın **verdiği** şey HLS manifesti (`StreamInfo.getHlsUrl()`):
 *   kayan pencere, canlı uç, otomatik yenileme — Media3'ün HLS kaynağı bunu doğrudan oynatıyor.
 *
 * Bu yüzden tablo şu:
 *
 * | Tür | Teslim | Üretici | Neden |
 * |---|---|---|---|
 * | `LIVE` | herhangi | [Creator.HLS] | `sq=0` yok; HLS extractor'ın verdiği canlı yol |
 * | `POST_LIVE_DVR` | `DASH` | [Creator.POST_LIVE_DVR] | `X-Head-Seqnum`/`X-Head-Time-Millis` ile DVR zaman çizelgesi |
 * | `ON_DEMAND` | `DASH` | [Creator.OTF] | OTF biçimli **video** (bayt aralığı yok) |
 * | `ON_DEMAND` | `PROGRESSIVE` | [Creator.PROGRESSIVE] | bugünkü birincil yol |
 *
 * Yönlendirme **karar vermez**, yalnız hangi üreticinin çalışacağını söyler: izin sorusu
 * hâlâ `GatedContentSource`'ta (ADR-0001).
 */
internal enum class Creator {

    /** `YoutubeOtfDashManifestCreator` — OTF biçimli **video**. */
    OTF,

    /** `YoutubePostLiveStreamDvrDashManifestCreator` — bitmiş yayının DVR kaydı. */
    POST_LIVE_DVR,

    /** `YoutubeProgressiveDashManifestCreator` — tek parça dosya. */
    PROGRESSIVE,

    /** Canlı yayın: extractor'ın HLS manifesti, Media3 `HlsMediaSource`. */
    HLS,
}

internal object StreamRouting {

    /** Akış türü + teslim biçimi → üretici. Tablo [Creator] KDoc'unda, kural burada. */
    fun creatorFor(nature: StreamNature, delivery: Delivery): Creator = when (nature) {
        // Canlı: teslim biçimi ne olursa olsun HLS. `DASH` gelseydi bile `sq=0` yok.
        StreamNature.LIVE -> Creator.HLS
        StreamNature.POST_LIVE_DVR -> Creator.POST_LIVE_DVR
        StreamNature.ON_DEMAND -> when (delivery) {
            Delivery.PROGRESSIVE -> Creator.PROGRESSIVE
            Delivery.DASH -> Creator.OTF
        }
    }

    /**
     * Canlı yayında HLS manifesti **şart**. Yoksa oynatma kurulamaz — ve bu bir izin reddi
     * değil, teknik bir yokluk (çağıran `Unavailable` üretir).
     */
    fun hlsRequiredButMissing(nature: StreamNature, hlsUrl: String?): Boolean =
        nature == StreamNature.LIVE && hlsUrl.isNullOrBlank()
}
