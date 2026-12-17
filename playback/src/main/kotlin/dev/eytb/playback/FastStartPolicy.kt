package dev.eytb.playback

/**
 * **Hızlı başlangıç → tercih edilen kaynağa geçiş kararı** (2026-12-17, ADR-0038).
 *
 * "Önce hızlı aç" açıkken video önce en hızlı açılan seçimle (H.264/≤480p, yedek yolda
 * token istemeyen HLS) başlar; tercih edilen kaynak (AV1 → VP9 → H.264) arka planda
 * çözülür ve oynatma başlayınca **aynı konumdan** devralır. Burada yalnız karar kuralları
 * var (saf, JVM testli); uygulama `PlaybackService`'te.
 */
internal object FastStartPolicy {

    /** Oynatma başlamayı beklerken yoklama aralığı (ms). */
    const val SWITCH_POLL_MS: Long = 100L

    /** Oynatma bu süre içinde başlamazsa geçiş iptal edilir (kullanıcı duraklattı / ağ yok). */
    const val WAIT_PLAY_TIMEOUT_MS: Long = 6_000L

    /**
     * Tercih edilen kaynak, hızlı kaynaktan **farklı** mı? Aynı yol + aynı seçenekse
     * yeniden hazırlama (kısa kesinti) anlamsız — geçiş yapılmaz.
     */
    fun needsSwitch(
        fastPath: SourcePath?,
        fastSelected: String?,
        preferredPath: SourcePath?,
        preferredSelected: String?,
    ): Boolean = fastPath != preferredPath || fastSelected != preferredSelected

    /**
     * Tercih edilen kaynak o an uygulanabilir mi? Bekleyen geçiş var, nesil ve video aynı,
     * hızlı kaynak hâlâ seçili (kullanıcı arada kalite seçmedi / hata yolu değiştirmedi) ve
     * canlı değil (canlıda tek HLS yolu var).
     */
    fun shouldApplyPreferred(
        pending: Boolean,
        generationMatches: Boolean,
        videoMatches: Boolean,
        fastStillSelected: Boolean,
        isLive: Boolean,
    ): Boolean =
        pending && generationMatches && videoMatches && fastStillSelected && !isLive
}
