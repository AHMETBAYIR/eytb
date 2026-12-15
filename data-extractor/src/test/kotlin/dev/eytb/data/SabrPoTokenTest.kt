package dev.eytb.data

import dev.eytb.gate.SabrStreams
import java.util.Base64
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * `SabrStreams.poToken` (base64url dizgi) → `SabrStreamReader` → `SabrAbrRequest.poToken`
 * (ham bayt) → `StreamerContext` alan 2 zinciri.
 */
class SabrPoTokenTest {

    private class CapturingFetcher : HttpFetcher {
        var body: ByteArray? = null
        var url: String? = null

        override fun execute(
            method: String,
            url: String,
            headers: Map<String, List<String>>,
            body: ByteArray?,
        ): HttpResult {
            this.url = url
            this.body = body
            return HttpResult(
                code = 200,
                headers = mapOf("Content-Type" to listOf("application/vnd.yt-ump")),
                body = SabrUmp.encode(emptyList()),
                url = url,
            )
        }
    }

    @Test
    fun `base64url po token request StreamerContext field 2 bytes olarak kodlanir`() {
        val tokenBytes = ByteArray(128) { index -> ((index * 7 + 3) and 0xff).toByte() }
        // URL-safe + dolgulu dizgi (WebPoMinter'in döndürdüğü biçim).
        val padded = Base64.getUrlEncoder().encodeToString(tokenBytes)
        val unpadded = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes)
        val configIndex = Base64.getUrlEncoder().withoutPadding().encodeToString(byteArrayOf(1, 2, 3))

        for (token in listOf(padded, unpadded)) {
            val fetcher = CapturingFetcher()
            val streams = SabrStreams(
                url = "https://rr7---sn-test.googlevideo.com/videoplayback?sabr=1&n=solved",
                ustreamerConfigB64 = configIndex,
                clientVersion = "2.20261215.00.00",
                videoItag = 243,
                audioItag = 251,
                videoMime = "video/webm",
                audioMime = "audio/webm",
                videoHeight = 360,
                videoCodec = "vp09.00.21.08.01.05.01.06.00",
                audioCodec = "opus",
                poToken = token,
            )
            val reader = SabrStreamReader(SabrClient(fetcher, "TestAgent/1.0"), streams, itag = 243)
            reader.open()
            // Boş UMP yanıtı "empty media response" verir; istek yine de yakalanır.
            runCatching { reader.read(ByteArray(8), 0, 8) }

            val sent = fetcher.body ?: error("istek gövdesi yok")
            val fields = SabrProto.fields(sent)
            val context = SabrProto.fields(fields.single { it.number == 19 }.asBytes())
            val potField = context.singleOrNull { it.number == 2 }
            assertArrayEquals(tokenBytes, potField?.asBytes(), "poToken base64url çözülüp alan 2'ye gitmeli")
            assertEquals(243, fields.single { it.number == 17 }.let { FormatId.decode(it.asBytes()).itag })
            assertEquals(251, fields.single { it.number == 16 }.let { FormatId.decode(it.asBytes()).itag })
        }
    }
}
