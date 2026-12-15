package dev.eytb.data

/**
 * WebPO (BotGuard) PO-token tedarikçisi — `:data-extractor`ın `:app` tarafından sağlanan
 * **saf seam**'i.
 *
 * Token `web_embedded` SABR akışında `StreamerContext.poToken` alanına gider; olmadan
 * sunucu 60 s'den sonra `StreamProtectionStatus=3` (attestation required) döndürür.
 * Dönen değer **base64url WebPO token dizgisi**dir (isteğe giden ham baytlar
 * `SabrStreamReader` tarafından çözülür). `null`/hata akışı bozmaz: SABR token'sız
 * (60 s önizleme) devam eder.
 */
fun interface PoTokenProvider {
    /**
     * [visitorData] `web_embedded` embed bağlamından (`INNERTUBE_CONTEXT.client.visitorData`),
     * [videoId] oynatılacak video kimliğidir. WebPO akış (streaming) tokeni visitorData'ya
     * bağlanır (player tokeni videoId'ye bağlanır).
     */
    fun token(visitorData: String, videoId: String): String?
}
