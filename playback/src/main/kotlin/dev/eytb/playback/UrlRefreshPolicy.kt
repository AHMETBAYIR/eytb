package dev.eytb.playback

/**
 * **Süresi dolmuş akış adresi yenileme kararı** (ADR-0016) — saf kural, JVM'de test edilir.
 *
 * YouTube akış adresleri imza + `expire` taşır; ölçülen geçerlilik ~6 saattir. Gece boyunca
 * duraklatılan (ya da arka plan ses modunda bekletilen) oynatmanın adresleri sabah
 * googlevideo'ya **HTTP 403 / 404 / 410** verir. Bu bir ağ arızası değil, **zaman aşımıdır**:
 * kullanıcıya "İnternet yok" ya da "yeniden dene" kartı göstermek yanlış olur. Tek seferlik
 * bir yeniden çözümleme (aynı video, aynı kalite, aynı konum) yeni adreslerle devam eder.
 *
 * ## Neden yalnız bunlar ve bir kez
 * - Genel "otomatik yeniden deneme" bilinçli olarak **yoktur** (ticket 40): arka planda
 *   döngü günlük bütçeyi boşa yakardı. Bu istisna döngüsüzdür: aynı hazırlama neslinde
 *   (`generation`) en fazla **bir** yenileme yapılır; yenilenen akış da hata verirse kart
 *   görünür ve deneme kullanıcıya kalır.
 * - Yalnız HTTP 403/404/410 (imza süresi dolmuş adres) yenilenir. 5xx/ağ yokluğu, kodek
 *   arızası, demux hatası bu kurala girmez — onların kartı doğrudur.
 * - Canlı yayında yeniden çözümleme anlamsızdır (canlı HLS manifestini Media3 kendisi
 *   yeniler; konum kavramı yoktur) — kapalı.
 */
object UrlRefreshPolicy {

    /** İmza süresi dolmuş akış adresine googlevideo'nun verdiği durum kodları. */
    val EXPIRED_HTTP: Set<Int> = setOf(403, 404, 410)

    /**
     * `onPlayerError` yolunda otomatik yenileme denenmeli mi?
     *
     * @param httpStatus hatadaki HTTP durum kodu (yoksa `null` — yenileme yok)
     * @param isLive canlı yayın mı (canlıda yenileme yok)
     * @param generation şu anki hazırlama nesli ([PrepareGeneration.current])
     * @param refreshedGeneration bu video/oynatma için daha önce yenileme denenmiş nesil
     */
    fun shouldRefresh(
        httpStatus: Int?,
        isLive: Boolean,
        generation: Long,
        refreshedGeneration: Long?,
    ): Boolean {
        if (isLive) return false
        if (httpStatus == null || httpStatus !in EXPIRED_HTTP) return false
        return refreshedGeneration != generation
    }
}
