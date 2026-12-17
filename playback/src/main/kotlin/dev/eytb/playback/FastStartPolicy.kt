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
     * Tercih çözümlemesi bittikten sonra ısınma isteğinin (`StreamWarmup`) oturması ve
     * kullanıcının hızlı oynatmayı en az bir kare görmesi için beklenen süre.
     */
    const val PREFERRED_SETTLE_MS: Long = 700L

    /**
     * Geçişten önce hızlı kaynağın **önünde** en az bu kadar tampon olmalı: anlık bir ağ
     * dalgalanması sırasında değiştirmek, tamponun da boşalmasıyla birleşip görünür bir
     * duraklama yaratmasın.
     */
    const val MIN_BUFFER_AHEAD_MS: Long = 1_500L

    /** Geçiş maskesi (tampon göstergesini gizleme) en fazla bu kadar sürer; sonra dürüst durum. */
    const val HANDOVER_MASK_TIMEOUT_MS: Long = 3_000L

    /** Geçiş anının kararı — saf, Android'siz. */
    enum class HandoverReadiness {
        WAIT,
        APPLY_PLAYING,
        APPLY_PAUSED,
        GIVE_UP,
    }

    /**
     * **Hızlı kaynaktan tercih edilene ne zaman geçilmeli?**
     *
     * - Kullanıcı **duraklattıysa** (`!playWhenReady`): hemen değiştir. Oynatma yokken
     *   kaynak değişimi ne görüntü ne ses keser; kullanıcı devam ettirdiğinde tercih
     *   edilen kodek hazır olur.
     * - Oynatıyor ama henüz hazır değil / başlamadıysa: bekle; [WAIT_PLAY_TIMEOUT_MS]
     *   dolarsa vazgeç (eski davranış: takılan hazırlamayı sonsuza dek beklememek).
     * - Oynuyor ve hazır: tercih çözümlemesi [PREFERRED_SETTLE_MS]'yi geçmiş ve önde en az
     *   [MIN_BUFFER_AHEAD_MS] tampon varsa uygula (ya da bekleme tavanı dolduysa uygula —
     *   ağ yavaş diye tercih edilen kodek hiç uygulanmasın olmaz).
     */
    fun handoverReadiness(
        playWhenReady: Boolean,
        isPlaying: Boolean,
        isReady: Boolean,
        settledMs: Long,
        bufferAheadMs: Long,
        waitedMs: Long,
    ): HandoverReadiness = when {
        !playWhenReady -> HandoverReadiness.APPLY_PAUSED
        !isPlaying || !isReady ->
            if (waitedMs >= WAIT_PLAY_TIMEOUT_MS) HandoverReadiness.GIVE_UP else HandoverReadiness.WAIT
        waitedMs >= WAIT_PLAY_TIMEOUT_MS -> HandoverReadiness.APPLY_PLAYING
        settledMs >= PREFERRED_SETTLE_MS && bufferAheadMs >= MIN_BUFFER_AHEAD_MS ->
            HandoverReadiness.APPLY_PLAYING
        else -> HandoverReadiness.WAIT
    }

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
