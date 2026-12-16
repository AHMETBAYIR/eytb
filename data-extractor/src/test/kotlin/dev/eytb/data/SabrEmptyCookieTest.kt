package dev.eytb.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * `NextRequestPolicy` alan 7 **boş** gelebilir (SABR reddi, 2026-12-16): `3a 00` çerez değil,
 * "çerez yok" demektir. Çerez sayılırsa okuyucu ilerleme sanır (`SabrStreamReaderTest`).
 */
class SabrEmptyCookieTest {

    @Test
    fun `bos playback cerezi cerez sayilmaz`() {
        val ump = SabrUmp.encode(
            listOf(
                UmpPart(SabrUmp.SNACKBAR_MESSAGE, byteArrayOf(0x08, 0x01)),
                UmpPart(SabrUmp.NEXT_REQUEST_POLICY, byteArrayOf(0x3a, 0x00)),
            ),
        )
        val fetcher = object : HttpFetcher {
            override fun execute(
                method: String,
                url: String,
                headers: Map<String, List<String>>,
                body: ByteArray?,
            ) = HttpResult(
                code = 200,
                headers = mapOf("Content-Type" to listOf("application/vnd.yt-ump")),
                body = ump,
                url = url,
            )
        }
        val response = SabrClient(fetcher, "TestAgent/1.0").send(
            "https://rr7---sn-test.googlevideo.com/videoplayback?sabr=1",
            SabrAbrRequest(
                ustreamerConfig = byteArrayOf(0x0a, 0x0b),
                clientVersion = "2.20261215.00.00",
                playerTimeMs = 0L,
                videoItags = listOf(243),
                audioItags = listOf(251),
            ),
        )
        assertEquals(200, response.httpCode)
        assertEquals(2, response.partCount)
        assertNull(response.nextCookie, "boş çerez `null` olmalı")
    }
}
