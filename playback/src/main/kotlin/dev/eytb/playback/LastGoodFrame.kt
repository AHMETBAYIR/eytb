package dev.eytb.playback

import androidx.media3.common.Player

/**
 * Hata anındaki **son sağlam kare** (parity #10).
 *
 * `onPlayerError` çalıştığında media3 oynatıcıyı zaten IDLE'a düşürmüştür: ne konum ne
 * `playbackState` o anda "çocuk nerede bıraktı" sorusunun cevabı. Bu sınıf, her
 * `recordResume` turunda (oynatma başlangıcı, duraklama, arama, 10 sn'lik yazma) IDLE dışı
 * bir durumdan tazelenen kareyi tutar; hata yolu kararı ([writeOnError]) bundan verir.
 *
 * Karar JVM'de test edilir (`LastGoodFrameTest`): `PlaybackService` bir
 * `MediaSessionService` olduğu için burada yalnız uygular.
 */
class LastGoodFrame {

    /** Hatadan **önce** görülen oynatıcı durumu. */
    data class Frame(val positionMs: Long, val playbackState: Int)

    private var owner: String? = null
    private var positionMs: Long = 0L
    private var playbackState: Int = Player.STATE_IDLE

    /**
     * Kareyi tazeler — yalnız IDLE **dışı** durumdan.
     *
     * IDLE'ı atlamak şart: `stop()`/hazırlama sonrası `currentPosition` 0'dır ve onu
     * "son bilinen konum" diye saklamak hata yolunu baştan başlatırdı.
     */
    fun remember(videoId: String?, positionMs: Long, playbackState: Int) {
        if (playbackState == Player.STATE_IDLE) return
        owner = videoId
        this.positionMs = positionMs
        this.playbackState = playbackState
    }

    /** Öğe değişti / oynatma durduruldu / video bitti: kare yok sayılır. */
    fun forget() {
        owner = null
        positionMs = 0L
        playbackState = Player.STATE_IDLE
    }

    /**
     * [videoId] için hatadan önce görülen son sağlam kare; başka videonun karesi ya da
     * hiç kare yoksa `null` — A'nın konumu B'nin satırına yazılamaz (P0, `LastGoodFrameTest`).
     */
    fun frameFor(videoId: String): Frame? {
        if (owner != videoId) return null
        return Frame(positionMs, playbackState)
    }

    /**
     * Hata anındaki yazma kararı — [PlaybackResumePolicy.writeOnError] aynı kalır (`Skip` /
     * `Position` / `Finished` kuralları değişmez); bu sınıf yalnız **hangi kare** sorusunu cevaplar.
     */
    fun writeOnError(videoId: String, durationMs: Long): ResumeWrite =
        frameFor(videoId)?.let { frame ->
            PlaybackResumePolicy.writeOnError(frame.positionMs, durationMs, frame.playbackState)
        } ?: ResumeWrite.Skip
}
