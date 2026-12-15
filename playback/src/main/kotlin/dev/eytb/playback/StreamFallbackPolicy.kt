package dev.eytb.playback

/**
 * **HLS → progressive düşüş kararı** (ADR-0017) — saf kural, JVM'de test edilir.
 *
 * `web_embedded` yedeği HLS varyantıyla birlikte tek dosyalık progresif itag 18'i (360p) de
 * verir. HLS yolu seçildiyse ve oynatma sırasında hata alınırsa (segment 403/format/demux/
 * ağ), aynı hazırlama neslinde **en fazla bir kez** bu progresif kaynağa düşülür: aynı video,
 * aynı konum. Yeniden çözümleme yoktur (kaynak hazırlamada zaten kuruldu).
 *
 * Döngü yoktur: `usedGeneration` aynı nesilde ikinci düşüşü reddeder; yeni hazırlama yeni hak
 * verir. Yedek yoksa ya da düşüş de hata verirse davranış eskisidir: hata kartı.
 */
object StreamFallbackPolicy {
    fun shouldFallbackToProgressive(
        hasFallbackSource: Boolean,
        generation: Long,
        usedGeneration: Long?,
    ): Boolean = hasFallbackSource && usedGeneration != generation
}
