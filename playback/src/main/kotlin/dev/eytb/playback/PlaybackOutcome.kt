package dev.eytb.playback

import android.os.Bundle
import androidx.media3.session.SessionResult
import dev.eytb.policy.DenyReason

/**
 * Oynatma isteğinin **üç ayrı** sonucu.
 *
 * Bu üçlü, ürünün en kolay bozulan değişmezi: *izin reddi* ile *teknik arıza* asla
 * birbirine karışmamalı (ADR-0001; `docs/research/ticket-07-playback.md` §5.4).
 * Karışırsa ebeveyn "kapı çalışıyor" sanır, çocuk "hata verdi" sanır.
 *
 * Kural, kod incelemesinde aranan iki cümle:
 * 1. [Refused] **yalnızca** `:gate`'in `ContentDenied`'ından üretilir.
 * 2. Hiçbir `PlaybackException` kodu [Refused]'a eşlenmez — `ERROR_CODE_PERMISSION_DENIED`
 *    (-4) ve `ERROR_CODE_PARENTAL_CONTROL_RESTRICTED` (-105) dahil. Onlar "bir komut
 *    yasak" / "cihaz ebeveyn denetimiyle kısıtlı" demek; bizim kapımızla ilgisi yok.
 *    Bu yüzden [Unavailable]'a düşerler.
 */
sealed interface PlaybackOutcome {

    /**
     * Kaynak hazır ve oynatıcıya verildi. [sourcePath] hangi yolun kullanıldığını söyler:
     * DASH (birincil) mı, progressive (yedek) mı. Teşhis için loglanır, kullanıcıya gösterilmez.
     */
    data class Prepared(val videoId: String, val sourcePath: SourcePath) : PlaybackOutcome

    /** **İçerik kapısı** reddetti. Gerekçe taşınır ki arayüz "neden"i anlatabilsin. */
    data class Refused(val reason: DenyReason) : PlaybackOutcome

    /** Teknik olarak oynatılamıyor: 403/410, extractor hatası, kodek yetersizliği, bozuk manifest. */
    data class Unavailable(val detail: String) : PlaybackOutcome

    /**
     * YouTube bu video için **oturum doğrulaması** istiyor (bot kontrolü / "Please sign in").
     * Teknik arıza ya da politika reddi değil; uygulamada hesap yok, oynatılamaz — kart metni
     * genel "açılamıyor"dan ayrıdır.
     */
    data class SignInRequired(val detail: String) : PlaybackOutcome

    /** Ağ yok / zaman aşımı. Otomatik yeniden denenebilir. */
    data object NetworkUnavailable : PlaybackOutcome
}

/** Kaynağın hangi yoldan kurulduğu — logda ve raporda görünür. */
enum class SourcePath {
    /** İki tek-`Representation`'lı DASH kaynağı + `MergingMediaSource` (birincil yol). */
    DASH_MERGED,

    /** İki `ProgressiveMediaSource` + `MergingMediaSource` (DASH kurulamazsa yedek). */
    PROGRESSIVE_MERGED,

    /**
     * **Canlı yayın**: extractor'ın HLS manifesti → `HlsMediaSource` (ticket 37).
     *
     * Ayrı bir değer olması kanıt için: cihaz logunda hangi yolun kurulduğu görünüyor ve
     * "canlı gerçekten HLS'ten mi oynadı" sorusu tahminle değil logla cevaplanıyor.
     */
    HLS_LIVE,

    /**
     * **Tek dosyalık (muxed) progressive akış**: `web_embedded` yedeğinin itag 18 (360p) URL'i →
     * tek `ProgressiveMediaSource` ([StreamSources.build]). Extractor'ın asıl istemcisi akış
     * veremediğinde (LOGIN_REQUIRED) kullanılan yedek yolun **HLS'siz** hali.
     */
    PROGRESSIVE_SINGLE,

    /**
     * **Kayıt (VOD) HLS'i**: `web_embedded` yedeğinin seçilen varyant playlist'i →
     * `HlsMediaSource` ([StreamSources.build]); playlist/parça adreslerindeki `n` değerleri
     * `VideoStreams.hlsNsig` eşlemesiyle okuma sırasında değiştirilir.
     */
    HLS_VOD,

    /**
     * **SABR (UMP) VOD'u**: `web_embedded` yedeğinin adaptif VP9/Opus çifti → iki
     * `ProgressiveMediaSource` ([SabrDataSource] ile beslenir) + `MergingMediaSource`.
     * Tokens-free'de ilk 60 saniye çalışır; sonra `StreamProtectionStatus=3` attestation
     * hatası verir ve progressive yedeğe düşülür (ADR-0017 yolu).
     */
    SABR_VOD,
}

/**
 * [PlaybackOutcome]'ı oturum komutunun `Bundle`'ı üzerinden taşır.
 *
 * Neden `SessionResult.resultCode` ile değil: resultCode Media3'ün *taşıma* protokolüne
 * ait (`RESULT_SUCCESS`, `RESULT_ERROR_*`). Bizim üçlümüz ise *ürün* sonucu; ikisini
 * aynı tamsayıda birleştirmek "izin reddi" ile "komut desteklenmiyor"u tekrar
 * karıştırırdı. Bu yüzden taşıma her zaman başarılı sayılır, sonuç gövdede taşınır.
 *
 * Çözülemeyen gövde [Unavailable] olur, [Refused] **asla**: bilinmeyen bir yanıtı
 * "izin yok" diye göstermek, yanlış güven yönünde yanılmak olurdu.
 *
 * ## Oynatma sürerken verilen karar
 *
 * Aynı gövde iki yolda taşınır: `SessionResult` (istem → servis yanıtı) ve
 * `MediaSession.sendCustomCommand` (servis → denetleyici yayını,
 * [Playback.ACTION_ENFORCEMENT_STOPPED]). İkisi de [encodeToBundle]/[decodeBundle]
 * kullanır; "izin yok" metni iki ayrı yerde yazılsaydı biri diğerinden sapardı.
 */
object PlaybackOutcomes {

    private const val KEY_KIND = "dev.eytb.playback.outcome.KIND"
    private const val KEY_VIDEO_ID = "dev.eytb.playback.outcome.VIDEO_ID"
    private const val KEY_SOURCE_PATH = "dev.eytb.playback.outcome.SOURCE_PATH"
    private const val KEY_DENY_REASON = "dev.eytb.playback.outcome.DENY_REASON"
    private const val KEY_DETAIL = "dev.eytb.playback.outcome.DETAIL"

    private const val KIND_PREPARED = "PREPARED"
    private const val KIND_REFUSED = "REFUSED"
    private const val KIND_UNAVAILABLE = "UNAVAILABLE"
    private const val KIND_SIGN_IN_REQUIRED = "SIGN_IN_REQUIRED"
    private const val KIND_NETWORK = "NETWORK_UNAVAILABLE"

    fun encode(outcome: PlaybackOutcome): SessionResult = SessionResult(
        SessionResult.RESULT_SUCCESS,
        encodeToBundle(outcome),
    )

    /**
     * Aynı gövde, oturumdan **denetleyiciye** giden yol için: oynatma sürerken verilen
     * durdurma kararı bir `SessionResult` vaadi taşımaz, yayınlanır. Kodlama tek yerde
     * kalsın diye iki yol da bu yöntemi kullanır.
     */
    fun encodeToBundle(outcome: PlaybackOutcome): Bundle = when (outcome) {
        is PlaybackOutcome.Prepared -> Bundle().apply {
            putString(KEY_KIND, KIND_PREPARED)
            putString(KEY_VIDEO_ID, outcome.videoId)
            putString(KEY_SOURCE_PATH, outcome.sourcePath.name)
        }
        is PlaybackOutcome.Refused -> Bundle().apply {
            putString(KEY_KIND, KIND_REFUSED)
            putString(KEY_DENY_REASON, outcome.reason.name)
        }
        is PlaybackOutcome.Unavailable -> Bundle().apply {
            putString(KEY_KIND, KIND_UNAVAILABLE)
            putString(KEY_DETAIL, outcome.detail)
        }
        is PlaybackOutcome.SignInRequired -> Bundle().apply {
            putString(KEY_KIND, KIND_SIGN_IN_REQUIRED)
            putString(KEY_DETAIL, outcome.detail)
        }
        PlaybackOutcome.NetworkUnavailable -> Bundle().apply {
            putString(KEY_KIND, KIND_NETWORK)
        }
    }

    fun decode(result: SessionResult): PlaybackOutcome = decodeBundle(result.extras)

    /** [encodeToBundle]'in tersi. Bilinmeyen gövde [Unavailable], **asla** [Refused]. */
    fun decodeBundle(extras: Bundle): PlaybackOutcome =
        when (val kind = extras.getString(KEY_KIND)) {
            KIND_PREPARED -> {
                val videoId = extras.getString(KEY_VIDEO_ID).orEmpty()
                val path = SourcePath.entries
                    .firstOrNull { it.name == extras.getString(KEY_SOURCE_PATH) }
                    ?: SourcePath.DASH_MERGED
                PlaybackOutcome.Prepared(videoId, path)
            }
            KIND_REFUSED -> {
                // Bilinmeyen gerekçe adı `UNDECIDABLE`'a düşer: fail-closed, ret rettir.
                val reason = DenyReason.entries
                    .firstOrNull { it.name == extras.getString(KEY_DENY_REASON) }
                    ?: DenyReason.UNDECIDABLE
                PlaybackOutcome.Refused(reason)
            }
            KIND_UNAVAILABLE -> PlaybackOutcome.Unavailable(
                extras.getString(KEY_DETAIL).orEmpty(),
            )
            KIND_SIGN_IN_REQUIRED -> PlaybackOutcome.SignInRequired(
                extras.getString(KEY_DETAIL).orEmpty(),
            )
            KIND_NETWORK -> PlaybackOutcome.NetworkUnavailable
            else -> PlaybackOutcome.Unavailable(
                "oturum yanıtı çözülemedi (kind=$kind)",
            )
        }
}
