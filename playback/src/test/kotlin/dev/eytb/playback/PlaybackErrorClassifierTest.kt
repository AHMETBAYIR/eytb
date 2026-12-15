package dev.eytb.playback

import androidx.media3.common.PlaybackException
import dev.eytb.gate.ContentDenied
import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import dev.eytb.policy.VideoId
import java.net.UnknownHostException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Üç sonucun **ayrık** kaldığını kanıtlar (ADR-0001; ticket-07 §5.4).
 *
 * Bu testin varlık sebebi tek bir yasak: hiçbir `PlaybackException` kodu
 * [PlaybackOutcome.Refused] üretemez. Sabitler elle yazılmadı, Media3'ün kendi
 * `PlaybackException.ERROR_CODE_*` sabitlerinden okunuyor — yani sürüm değişince
 * test de birlikte değişir.
 */
class PlaybackErrorClassifierTest {

    @Test
    fun `permission denied is a technical failure, never a policy refusal`() {
        val outcome = PlaybackErrorClassifier.classify(
            PlaybackException.ERROR_CODE_PERMISSION_DENIED,
            httpStatus = null,
            errorCodeName = "ERROR_CODE_PERMISSION_DENIED",
        )

        val unavailable = assertIs<PlaybackOutcome.Unavailable>(outcome)
        // Logda ayırt edilebilsin: metin Media3 kısıtı olduğunu söyler.
        assertEquals(true, unavailable.detail.contains("kapısı DEĞİL"))
    }

    @Test
    fun `parental control restricted on the device is not our gate either`() {
        // Adı "ebeveyn" diye geçiyor ama cihazın kendi kısıtı — bizim kapımız değil.
        // Refused'a eşlenirse "izin yok" ekranı yanlış sebeple çıkar.
        val outcome = PlaybackErrorClassifier.classify(
            PlaybackException.ERROR_CODE_PARENTAL_CONTROL_RESTRICTED,
            httpStatus = null,
            errorCodeName = "ERROR_CODE_PARENTAL_CONTROL_RESTRICTED",
        )
        assertIs<PlaybackOutcome.Unavailable>(outcome)
    }

    @Test
    fun `connection failures and timeouts are network outcomes`() {
        listOf(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_TIMEOUT,
        ).forEach { code ->
            assertEquals(
                PlaybackOutcome.NetworkUnavailable,
                PlaybackErrorClassifier.classify(code, null, "code-$code"),
                "errorCode=$code ağ sonucu olmalı",
            )
        }
    }

    @Test
    fun `bad http status is technical and names expired signature`() {
        val outcome = PlaybackErrorClassifier.classify(
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            httpStatus = 403,
            errorCodeName = "ERROR_CODE_IO_BAD_HTTP_STATUS",
        )
        val unavailable = assertIs<PlaybackOutcome.Unavailable>(outcome)
        assertEquals(true, unavailable.detail.contains("403"))
    }

    @Test
    fun `malformed manifest and unsupported codec are technical`() {
        assertIs<PlaybackOutcome.Unavailable>(
            PlaybackErrorClassifier.classify(
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
                null,
                "m",
            ),
        )
        assertIs<PlaybackOutcome.Unavailable>(
            PlaybackErrorClassifier.classify(
                PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                null,
                "c",
            ),
        )
    }

    @Test
    fun `content denied from the gate is the only source of a refusal`() {
        val denied = ContentDenied(VideoId("jNQXAC9IVRw"), DenyReason.CHANNEL_NOT_ALLOWED)

        val outcome = PlaybackErrorClassifier.classifyThrowable(denied)

        assertEquals(
            PlaybackOutcome.Refused(DenyReason.CHANNEL_NOT_ALLOWED),
            outcome,
        )
    }

    @Test
    fun `extractor network failure maps to network unavailable`() {
        val failure = RuntimeException("streams() patladı", UnknownHostException("youtube.com"))

        assertEquals(
            PlaybackOutcome.NetworkUnavailable,
            PlaybackErrorClassifier.classifyThrowable(failure),
        )
    }

    @Test
    fun `extractor failure without network cause is technical`() {
        val outcome = PlaybackErrorClassifier.classifyThrowable(
            IllegalStateException("jNQXAC9IVRw: ses akışı yok"),
        )

        val unavailable = assertIs<PlaybackOutcome.Unavailable>(outcome)
        assertEquals(true, unavailable.detail.contains("ses akışı yok"))
    }

    @Test
    fun `exception detail hides urls and raw video ids`() {
        val outcome = PlaybackErrorClassifier.classifyThrowable(
            IllegalStateException(
                "jNQXAC9IVRw: https://rr1.googlevideo.com/videoplayback?sig=SECRET düştü",
            ),
        )

        val unavailable = assertIs<PlaybackOutcome.Unavailable>(outcome)
        assertEquals(false, unavailable.detail.contains("jNQXAC9IVRw"), unavailable.detail)
        assertEquals(false, unavailable.detail.contains("https://"), unavailable.detail)
        assertEquals(false, unavailable.detail.contains("sig="), unavailable.detail)
        assertEquals(false, unavailable.detail.contains("SECRET"), unavailable.detail)
        assertEquals(true, unavailable.detail.contains("düştü"), unavailable.detail)
    }

    @Test
    fun `refusal is unreachable from any media3 error code`() {
        // Tüm bilinen kodlar + tanınmayanlar: hiçbiri Refused değil.
        val codes = listOf(
            -4, -102, -105, -106, -107, -108, -109, -110,
            1000, 1001, 1002, 1003, 1004,
            2000, 2001, 2002, 2003, 2004, 2005, 2006, 2007, 2008,
            3001, 3002, 3003, 3004,
            4001, 4002, 4003, 4004, 4005, 4006,
            5001, 5002, 5003, 5004,
            6000, 6001, 6002, 6003, 6004, 6005, 6006, 6007, 6008,
            7000, 7001, 424242,
        )
        codes.forEach { code ->
            listOf(null, 403, 410, 500).forEach { status ->
                val outcome = PlaybackErrorClassifier.classify(code, status, "x")
                assertEquals(
                    false,
                    outcome is PlaybackOutcome.Refused,
                    "errorCode=$code http=$status Refused üretti — yasak",
                )
            }
        }
    }


    /**
     * YouTube'un "oturum doğrulaması" cevabı teknik arızadan ayrı sonuçtur (saha raporu:
     * Murat Özdemir kanalı — `ContentNotAvailableException: Got error LOGIN_REQUIRED:
     * "Please sign in"`). Ayrı kart metni bu ayrımdan doğar.
     */
    @Test
    fun `sign-in required from the extractor maps to sign-in outcome`() {
        val outcome = PlaybackErrorClassifier.classifyThrowable(
            dev.eytb.gate.SignInRequiredException("Got error LOGIN_REQUIRED: \"Please sign in\""),
        )

        val signIn = assertIs<PlaybackOutcome.SignInRequired>(outcome)
        assertEquals(true, signIn.detail.contains("LOGIN_REQUIRED"))
    }

    @Test
    fun `sign-in required is not confused with gate refusal or network`() {
        val outcome = PlaybackErrorClassifier.classifyThrowable(
            dev.eytb.gate.SignInRequiredException("LOGIN_REQUIRED", IllegalStateException("x")),
        )
        val signIn = assertIs<PlaybackOutcome.SignInRequired>(outcome)
        assertEquals(false, signIn.detail.contains("https://"))
    }
}
