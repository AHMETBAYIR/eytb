package dev.eytb.playback

import androidx.media3.common.Player

/** Oynat/duraklat düğmesinin kararı. */
sealed interface PlayAction {

    /** Oynuyor: duraklat. */
    data object Pause : PlayAction

    /** Duraklatılmış, video bitmemiş: sürdür. */
    data object Play : PlayAction

    /**
     * **Video bitti**: baştan başlat (`seekTo(0)` + `play()`).
     *
     * Ürün kuralı: bitmiş video tekrar açıldığında baştan başlar — `PlaybackResumePolicy`
     * bitmiş satırı 0 döndürüyor ([WatchStore][dev.eytb.playback.WatchStore] tarafı).
     * Media3'te `play()` yalnız `setPlayWhenReady(true)` demek; `STATE_ENDED`'daki bir
     * oynatıcıda hiçbir iş üretmiyor, yani düğme **ölü** kalıyordu (denetim
     * `player-ui.md` #1, `player-core.md` #5).
     */
    data object Restart : PlayAction
}

/** Bir seek isteğinin kararı. */
sealed interface SeekTarget {

    /**
     * **Yutuldu.** Süre bilinmiyor (canlı/tampon/`C.TIME_UNSET`): isteği uygulamak,
     * `coerceIn(0, 0)` yüzünden videoyu **başa sarardı** — kullanıcının istediği şeyin
     * tersi. Jest yok sayılır; şerit belirsiz (indeterminate) çizilir.
     */
    data object Ignore : SeekTarget

    /** Uygulanacak konum: `0..durationMs` aralığında, çağıranın istediğine en yakın. */
    data class Position(val positionMs: Long) : SeekTarget
}

/**
 * Oynatıcının **bitiş** ve **seek** politikası — saf, Android'siz, JVM'de test edilir
 * (`media3` `STATE_*` sabitleri derleme zamanı sabiti; çalışma zamanında Android sınıfı
 * yüklenmiyor).
 *
 * ## Neden ayrı sınıf
 *
 * Üç bulgu aynı kökten geliyordu (denetim `player-ui.md` #1, `player-core.md` #5): UI,
 * oynatıcının **gerçek** durumuna değil kendi tahminine bakıyordu.
 *
 * - `hasEnded = !isPlaying && positionMs >= durationMs - 1_000` bir **tahmin**: son
 *   saniyede duraklatan kullanıcıya "tekrar oynat" ikonu gösteriyor, video bitince ise
 *   `play()` çağrıldığı için hiçbir şey olmuyordu.
 * - `targetMs.coerceIn(0L, durationMs)` süre bilinmiyorken (`0`) hedefi **0**'a çekiyor:
 *   şeride dokunmak videoyu başa sarıyordu.
 *
 * ## Upstream
 *
 * - bitiş: Flow `EnhancedPlayerManager.kt:1064` (`playbackState == STATE_ENDED`),
 * - tekrar oynat: Flow `VideoStageControls.kt:158-169` (`if (hasEnded) replay()`),
 * - seek: Flow `PlayerSeekPolicy.kt:21-34` — bilinmeyen sürede **sınırsız** üst sınır.
 *
 * Bizdeki fark: bilinmeyen sürede "sınırsız" değil **yut** (sebep: bizim şeridimiz oranla
 * çalışıyor, oran da süre olmadan tanımsız; üstelik süre bilinmiyorken oynatıcı tamponda).
 */
object PlayerSeekPolicy {

    /**
     * Video **bitti** mi?
     *
     * Sıra önemli:
     * 1. `STATE_ENDED` → kesin cevap (oynatıcının kendi kararı).
     * 2. Süre bilinmiyor → `false`. Tahmin yürütmüyoruz; `STATE_ENDED` gelmeden "bitti"
     *    demek, 300 ms önce açılmış bir videoda "tekrar oynat" göstermek olurdu.
     * 3. Konum süreye ulaşmış (ya da geçmiş) → bitti (son kareye sürüklenip duraklatıldı).
     * 4. Oynatmıyor **ve** `PlaybackResumePolicy.isNearEnd` → bitti. Gerekçe: aynı satır
     *    yazma politikasında da "bitmiş" sayılıyor (`ResumeWrite.Finished`), yani
     *    oynatmak **baştan** başlamalı; ikon ile eylem aynı şeyi söylüyor.
     */
    fun ended(
        playbackState: Int,
        isPlaying: Boolean,
        positionMs: Long,
        durationMs: Long,
    ): Boolean {
        if (playbackState == Player.STATE_ENDED) return true
        if (durationMs <= 0L) return false
        if (positionMs >= durationMs) return true
        if (isPlaying) return false
        return PlaybackResumePolicy.isNearEnd(positionMs, durationMs)
    }

    /** Oynat/duraklat düğmesine basılınca ne olacak. */
    fun playAction(ended: Boolean, isPlaying: Boolean): PlayAction =
        when {
            ended -> PlayAction.Restart
            isPlaying -> PlayAction.Pause
            else -> PlayAction.Play
        }

    /**
     * Mutlak seek (şerit, ±10 sn, kaydetme sonrası geri yükleme).
     *
     * @param requestedMs istenen konum (negatif olabilir: "-10 sn" başlangıca yakın).
     * @param durationMs `Player.duration`; `<= 0` (ya da `C.TIME_UNSET`) = **bilinmiyor**.
     */
    fun seekTarget(requestedMs: Long, durationMs: Long): SeekTarget {
        if (durationMs <= 0L) return SeekTarget.Ignore
        if (requestedMs <= 0L) return SeekTarget.Position(0L)
        return SeekTarget.Position(requestedMs.coerceAtMost(durationMs))
    }

    /** Şerit sürüklenebilir mi? `false` → belirsiz (indeterminate) çizilir. */
    fun seekable(durationMs: Long): Boolean = durationMs > 0L

    /**
     * Şerit oranı; süre bilinmiyorsa `null` = **belirsiz**.
     *
     * `null` döndürmek bilinçli: `0f` döndürmek "video başında" iddiası olurdu ve şerit
     * yanlış bir konum gösterirdi.
     */
    fun progressFraction(positionMs: Long, durationMs: Long): Float? {
        if (durationMs <= 0L) return null
        if (positionMs <= 0L) return 0f
        return (positionMs.toDouble() / durationMs.toDouble()).toFloat().coerceIn(0f, 1f)
    }
}
