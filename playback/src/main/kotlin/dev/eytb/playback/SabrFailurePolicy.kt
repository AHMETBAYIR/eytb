package dev.eytb.playback

import dev.eytb.gate.VideoOption
import java.io.IOException

/**
 * **SABR reddi kararı** — saf kural, JVM'de test edilir (`SabrFailurePolicyTest`).
 *
 * Neden var (2026-12-16 ölçümü, video `OK9-Q8P6s-s`): bazı videolarda SABR sunucusu hiç medya
 * vermiyor — her itag için yanıt yalnız `SABR_CONTEXT_UPDATE` + `SNACKBAR_MESSAGE` + boş
 * çerezli `NEXT_REQUEST_POLICY`. Okuyucu bunu `sabr: …` `IOException`'ı olarak bildirir.
 * Eskiden bu sessizce akış sonuna düşüyor, ExoPlayer "konteyner çözülemedi" diyor ve oynatma
 * çıkmaza giriyordu ("tekrar dene" yine SABR'i seçiyordu).
 *
 * Karar: yol SABR ise ve hata okuyucununki ise, aynı video **SABR'siz** bir kez yeniden
 * çözümlenir (`VideoOption.NO_SABR_ID`): kaynak aynı yanıtın HLS/doğrudan adaylarından en
 * iyisini verir. Döngü yoktur — nesil başına bir kez; o da başarısızsa mevcut zincir
 * (URL yenileme → progressive yedeği → hata kartı) sürer.
 */
object SabrFailurePolicy {

    /** Okuyucu hatalarının öneki (`sabr: no media`, `sabr: attestation required`, …). */
    const val ERROR_PREFIX = "sabr: "

    /** [dev.eytb.gate.ContentSource.noteStreamFailure]'a verilen yol adı (tek kaynak: `:gate`). */
    const val FAILURE_PATH: String = VideoOption.SABR_FAILURE_PATH

    /**
     * Hata zincirinde SABR okuyucusunun hatası var mı? ExoPlayer hatayı sarabilir
     * (`Loader.UnexpectedLoaderException` → `IOException`); zincir en fazla [MAX_DEPTH]
     * derine iner. Adres/imza okunmaz — yalnız mesaj öneki.
     */
    fun isSabrFailure(error: Throwable?): Boolean {
        var cause = error
        var depth = 0
        while (cause != null && depth < MAX_DEPTH) {
            val message = cause.message
            if (cause is IOException && message != null && message.startsWith(ERROR_PREFIX)) {
                return true
            }
            cause = cause.cause
            depth += 1
        }
        return false
    }

    /**
     * SABR'siz yeniden çözümleme denensin mi?
     *
     * @param path oynatılan kaynağın yolu (yalnız `SABR_VOD`)
     * @param isSabrFailure hata okuyucunun hatası mı ([isSabrFailure])
     * @param isLive canlı yayın mı (SABR canlıda yok; karar kapalı)
     * @param generation şu anki hazırlama nesli
     * @param retriedGeneration bu nesilde SABR'siz yeniden çözümlemenin yapıldığı nesil
     */
    fun shouldResolveWithoutSabr(
        path: SourcePath?,
        isSabrFailure: Boolean,
        isLive: Boolean,
        generation: Long,
        retriedGeneration: Long?,
    ): Boolean =
        path == SourcePath.SABR_VOD && isSabrFailure && !isLive && retriedGeneration != generation

    private const val MAX_DEPTH = 16
}
