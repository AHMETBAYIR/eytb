package dev.eytb.playback

import androidx.media3.common.PlaybackException
import dev.eytb.policy.LogRef

/**
 * `PlaybackException` + extractor istisnalarını üç sonuçtan **ikisine** eşler.
 *
 * Bu dosyanın varlık sebebi bir yasak: hiçbir oynatıcı hata kodu
 * [PlaybackOutcome.Refused] üretemez. `ERROR_CODE_PERMISSION_DENIED` (-4) adı
 * "izin yok" gibi okunuyor ama anlamı "bir *komut* kabul edilmedi"; cihazın ebeveyn
 * denetimi ise `ERROR_CODE_PARENTAL_CONTROL_RESTRICTED` (-105) ile gelir ve o da
 * **bizim kapımız değil**, cihazın kendi kısıtı. İkisi de [PlaybackOutcome.Unavailable].
 *
 * Ayrıca Android'e bağımlı değil (sadece `int` ve `Throwable`): kural JVM testinde
 * kanıtlanabilsin diye tamsayı sabitlerine karşı test edilir, kopya sayı yazılmaz
 * (`PlaybackErrorClassifierTest`).
 */
object PlaybackErrorClassifier {

    /** Bir oynatıcı hatasının ürüne dönüşmüş hâli. `Refused` burada **yok**, olamaz. */
    fun classify(errorCode: Int, httpStatus: Int?, errorCodeName: String): PlaybackOutcome =
        when (errorCode) {
            // Ağ: yeniden denenebilir. Kullanıcıya "internet yok" denir.
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_TIMEOUT,
            -> PlaybackOutcome.NetworkUnavailable

            // HTTP durumu: 403/410 = imzalı URL'nin ömrü bitti ya da içerik kaldırıldı.
            // Bu "ağ yok" değil; yeniden *çözümleme* gerekir (manifest altı saat yaşıyor).
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                PlaybackOutcome.Unavailable(
                    "akış isteği HTTP ${httpStatus ?: "?"} döndü ($errorCodeName)" +
                        if (httpStatus == 403 || httpStatus == 410) {
                            " — imzalı akış adresinin ömrü bitmiş ya da içerik kaldırılmış"
                        } else {
                            ""
                        },
                )

            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                PlaybackOutcome.Unavailable("akış bulunamadı (HTTP 404) — $errorCodeName")

            // Bizim ürettiğimiz MPD ya da extractor drift etti: teknik, izinle ilgisi yok.
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            -> PlaybackOutcome.Unavailable("manifest/konteyner çözülemedi — $errorCodeName")

            // Kodek rung'u cihaz için ağır (ör. 2160p60 VP9). Kalite tavanı düşürülmeli.
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            -> PlaybackOutcome.Unavailable("cihaz bu kodeği çözemiyor — $errorCodeName")

            // TUZAK: ikisi de *bizim* kapımız değil. Ayrı bir metinle işaretlenir ki
            // loglarda "politika reddi" sanılmasın.
            PlaybackException.ERROR_CODE_PERMISSION_DENIED,
            PlaybackException.ERROR_CODE_PARENTAL_CONTROL_RESTRICTED,
            -> PlaybackOutcome.Unavailable(
                "Media3 komut/cihaz kısıtı — $errorCodeName ($errorCode). " +
                    "Bu eytb'nin içerik kapısı DEĞİL.",
            )

            else -> PlaybackOutcome.Unavailable("oynatma hatası $errorCodeName ($errorCode)")
        }

    /**
     * Kapıdan gelen istisnayı sonuca çevirir. Tek ayrım noktası burasıdır:
     * [dev.eytb.gate.ContentDenied] → [PlaybackOutcome.Refused]; her şey → teknik sonuç.
     *
     * Ağ hatası ayrımı istisna zincirine bakılarak yapılır, çünkü extractor'ın kendi
     * HTTP yığını Media3'ün `PlaybackException`'ını hiç görmez (ticket-07 §5.2):
     * URL ömrü bitmişse hata `streams()` sırasında, oynatıcı doğmadan gelir.
     */
    fun classifyThrowable(error: Throwable): PlaybackOutcome {
        if (error is dev.eytb.gate.ContentDenied) {
            return PlaybackOutcome.Refused(error.reason)
        }

        val chain = generateSequence(error) { it.cause }.take(8).toList()

        // YouTube'un "oturum doğrulaması" cevabı — teknik arızadan ayrı sonuç (ayrı kart).
        if (chain.any { it is dev.eytb.gate.SignInRequiredException }) {
            val detail = LogRef.redact(error.message.orEmpty())
            return PlaybackOutcome.SignInRequired(detail)
        }

        val network = chain.any {
            it is java.net.UnknownHostException ||
                it is java.net.ConnectException ||
                it is java.net.SocketTimeoutException ||
                it is java.net.NoRouteToHostException ||
                it is java.io.InterruptedIOException && it.message?.contains("timeout", true) == true
        }
        if (network) return PlaybackOutcome.NetworkUnavailable

        // İstisna metni imzalı adres ya da ham video kimliği taşıyabilir: sonuç `detail`'i
        // loga ve hata kartına gidiyor, bu yüzden kaynağında gizlenir.
        val detail = chain.firstOrNull()?.let {
            "${it.javaClass.simpleName}: ${LogRef.redact(it.message.orEmpty())}"
        } ?: error.javaClass.simpleName
        return PlaybackOutcome.Unavailable(detail)
    }
}
