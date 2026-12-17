package dev.eytb.playback

import dev.eytb.gate.VideoOption

/**
 * **Hızlı başlangıç → tercih edilen kaynağa geçiş kararı** (2026-12-17, ADR-0038).
 *
 * "Önce hızlı aç" açıkken video önce en hızlı açılan seçimle (H.264/≤480p, yedek yolda
 * token istemeyen HLS) başlar; tercih edilen kaynak (AV1 → VP9 → H.264) arka planda
 * çözülür ve oynatma başlayınca **aynı konumdan** devralır. Burada yalnız karar kuralları
 * var (saf, JVM testli); uygulama `PlaybackService`'te.
 */
internal object FastStartPolicy {

    /** Ön-yükleme durumunu yoklama aralığı (ms). */
    const val SWITCH_POLL_MS: Long = 100L

    /**
     * **Hedef akış ön-yüklenirken mevcut akış oynamaya devam eder** (2026-12-17 ürün sahibi:
     * "geçilecek akış tamamen hazır olmadan diğer akış düşmesin"). Geçiş için hedefin aktif
     * konumun **önünde** en az bu kadar tamponu önbelleğe yazmış olması gerekir.
     */
    const val PRELOAD_AHEAD_MS: Long = 5_000L

    /**
     * Ön-yükleme bu süre içinde yetişmezse vazgeçilir/seçilen kalite doğrudan uygulanır.
     * Cihaz ölçümü (0.12.16): SABR hedefte ilk açılış + uzun konum atlaması 20 sn'yi
     * aşabiliyor; bu süre boyunca hızlı akış oynamaya devam eder.
     */
    const val PRELOAD_TIMEOUT_MS: Long = 30_000L

    /** Geçiş maskesi (tampon göstergesini gizleme) en fazla bu kadar sürer; sonra dürüst durum. */
    const val HANDOVER_MASK_TIMEOUT_MS: Long = 3_000L

    /** Ön-yükleme kararı — saf, Android'siz. */
    enum class PreloadVerdict {
        WAIT,
        READY,
        FAILED,
        TIMEOUT,
    }

    /**
     * Hedef akış **tamamen hazır** mı? Mevcut akış ancak bu `READY` olunca değiştirilir:
     * - hata varsa `FAILED`,
     * - hedef `READY` ve önbellekte aktif konumun [PRELOAD_AHEAD_MS] önüne kadar veri varsa
     *   `READY`,
     * - [PRELOAD_TIMEOUT_MS] dolduysa `TIMEOUT`,
     * - aksi hâlde `WAIT` (mevcut akış oynamaya devam eder).
     */
    fun preloadVerdict(
        standbyReady: Boolean,
        hasError: Boolean,
        bufferedAheadMs: Long,
        waitedMs: Long,
    ): PreloadVerdict = when {
        hasError -> PreloadVerdict.FAILED
        standbyReady && bufferedAheadMs >= PRELOAD_AHEAD_MS -> PreloadVerdict.READY
        waitedMs >= PRELOAD_TIMEOUT_MS -> PreloadVerdict.TIMEOUT
        else -> PreloadVerdict.WAIT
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
     * **SABR tercihi için ön-yüklenebilir alternatif** (2026-12-17): SABR hedefi ortak HTTP
     * önbelleğiyle ön-yüklenemediği için hızlı HLS akışı bırakılıp doğrudan SABR'a geçmek
     * oynatmayı donduruyordu. Tercih edilen SABR seçeneğiyle **aynı yükseklikte** H.264
     * (`avc1`) bir seçenek varsa onu döndürür (HLS/doğrudan → `SimpleCache` ile sessiz ikinci
     * oynatıcıda ön-yüklenir, mevcut akış hazır olana kadar oynar). Yoksa `null`: hızlı akış
     * kesintisiz kalır; SABR yalnız kullanıcı elle seçerse zaman-seek ile uygulanır.
     */
    fun preloadableAlternative(
        options: List<VideoOption>,
        selectedOption: String?,
    ): VideoOption? {
        val selected = options.firstOrNull { it.id == selectedOption } ?: return null
        if (selected.height <= 0) return null
        return options.firstOrNull { option ->
            option.id != selected.id &&
                option.height == selected.height &&
                option.codec.contains("avc1", ignoreCase = true)
        }
    }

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
