package dev.eytb.playback

/**
 * **403 ısınma tekrarı** — URL yenilemeden önce aynı çözülmüş akışı bir kez yeniden dene.
 *
 * Ölçüldü (2026-12-16, `docs/research/yt-dlp-study.md` §8.2): `tv_samsung` yanıtındaki
 * taze googlevideo adresleri yeni bir hostta ilk istekte HTTP 403 dönebiliyor; aynı adres
 * ve aynı başlıklarla birkaç saniye sonraki istek 206 dönüyor. URL'yi hemen yenilemek
 * (ADR-0016) gereksiz yeniden çözümleme + oynatma kesintisi demek. Bu yüzden 403/404/410
 * hatasında önce [WARMUP_RETRY_DELAY_MS] kadar bekletilip aynı medya bir kez yeniden
 * hazırlanır; ancak o deneme de aynı sınıf hatayla düşerse mevcut URL yenileme akışına
 * geçilir.
 *
 * Döngü yoktur: aynı hazırlama neslinde (`generation`) en fazla **bir** ısınma tekrarı
 * denenir; yeni hazırlama (yeni nesil) hakkı sıfırlar. Canlı yayında anlamsızdır (canlı
 * HLS manifestini Media3 kendisi yeniler) — kapalı.
 */
object WarmupRetryPolicy {

    /** Isınma tekrarı öncesi bekleme (ms). Ölçülen 3–12 sn'lik gecikmenin başlangıcı için
     *  2.5 sn: çoğu durumda tekrarı kısa tutar, başarısızsa URL yenileme devreye girer. */
    const val WARMUP_RETRY_DELAY_MS: Long = 2_500L

    /** Isınma tekrarına giren HTTP durum kodları — URL yenilemeyle **aynı küme** (tek kaynak). */
    val RETRY_HTTP: Set<Int> = UrlRefreshPolicy.EXPIRED_HTTP

    /**
     * `onPlayerError` yolunda URL yenilemeden önce aynı medya yeniden denenmeli mi?
     *
     * @param httpStatus hatadaki HTTP durum kodu (yoksa `null` — tekrar yok)
     * @param isLive canlı yayın mı (canlıda ısınma tekrarı yok)
     * @param generation şu anki hazırlama nesli
     * @param retriedGeneration bu nesilde ısınma tekrarının daha önce denendiği nesil
     */
    fun shouldWarmupRetry(
        httpStatus: Int?,
        isLive: Boolean,
        generation: Long,
        retriedGeneration: Long?,
    ): Boolean {
        if (isLive) return false
        if (httpStatus == null || httpStatus !in RETRY_HTTP) return false
        return retriedGeneration != generation
    }

    /** İki parametreli kısayol: canlı olmayan oynatma için [shouldWarmupRetry]. */
    fun shouldWarmupRetry(
        httpStatus: Int?,
        generation: Long,
        retriedGeneration: Long?,
    ): Boolean = shouldWarmupRetry(httpStatus, isLive = false, generation, retriedGeneration)
}
