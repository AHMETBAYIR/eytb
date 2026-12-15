package dev.eytb.download

import dev.eytb.gate.ByteRange
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * Taşıyıcı sözleşmesi: **imzalı adres hiçbir istisna mesajına girmez** (ADR: URL loga,
 * bildirime, hata satırına sızmaz) ve `4xx` yanıt **durum kodu** olarak döner — indirimcinin
 * 403 tazeleme yolu `FileNotFoundException` ile bypass edilmez.
 */
class HttpUrlRangeHttpTest {

    private val signed = "https://rr3---sn-xyz.googlevideo.com/videoplayback?c=WEB&sig=SECRET&expire=1"

    /** `HttpURLConnection` taklidi: `errorStream` null + `inputStream` URL'li istisna (gerçek davranış). */
    private class FakeConnection(
        url: URL,
        private val status: Int? = null,
        private val failure: IOException? = null,
        private val errorBody: InputStream? = null,
    ) : HttpURLConnection(url) {
        var disconnected = 0

        override fun connect() = Unit
        override fun disconnect() {
            disconnected++
        }

        override fun usingProxy(): Boolean = false
        override fun getResponseCode(): Int = status ?: throw failure!!
        override fun getErrorStream(): InputStream? = errorBody
        override fun getInputStream(): InputStream = throw FileNotFoundException(url.toString())
        override fun getHeaderField(name: String?): String? = null
    }

    private fun http(connection: FakeConnection) = HttpUrlRangeHttp(open = { connection })

    @Test
    fun `403 ve hata govdesi yoksa durum kodu doner adresi istisnaya tasimaz`() {
        val connection = FakeConnection(URL(signed), status = 403)

        val response = http(connection).get(signed, ByteRange(0, 0))

        assertEquals(403, response.status, "403 tazeleme yolu için durum kodu şart")
        assertEquals(-1, response.body.read(), "hata gövdesi yok: boş akış")
        response.close()
        assertTrue(connection.disconnected >= 1, "bağlantı kapanmalı")
    }

    @Test
    fun `410 ve hata govdesi yoksa durum kodu doner`() {
        val connection = FakeConnection(URL(signed), status = 410)

        val response = http(connection).get(signed, ByteRange(0, 0))

        assertEquals(410, response.status)
        response.close()
    }

    @Test
    fun `hata govdesi varsa okunur`() {
        val connection = FakeConnection(
            URL(signed),
            status = 404,
            errorBody = ByteArrayInputStream("Not Found".toByteArray()),
        )

        val response = http(connection).get(signed, ByteRange(0, 0))

        assertEquals(404, response.status)
        assertEquals("Not Found", response.body.readBytes().decodeToString())
        response.close()
    }

    @Test
    fun `yanit kodu okunurken dusen hata imzali adresi mesaja tasimaz`() {
        val connection = FakeConnection(URL(signed), failure = SocketTimeoutException("timeout: $signed"))

        val error = assertThrows(IOException::class.java) { http(connection).get(signed, ByteRange(0, 0)) }

        assertFalse(error.message.orEmpty().contains("SECRET"), error.message)
        assertFalse(error.message.orEmpty().contains("http"), error.message)
        assertTrue(connection.disconnected >= 1, "hata yolunda bağlantı kapanmalı")
    }

    @Test
    fun `hata siniflamasi mesajdaki adresi cikarir`() {
        // `FileNotFoundException(url)` Android'in `getInputStream()` istisnası: mesaj **tüm**
        // imzalı adresi taşır. Sınıflama onu `detail`'e (kayıt satırı, bildirim) taşımasın.
        val mapped = DownloadErrors.fromWrite(FileNotFoundException(signed))

        assertEquals(DownloadFailure.IO, mapped.failure)
        assertFalse(mapped.detail.contains("SECRET"), mapped.detail)
        assertFalse(mapped.detail.contains("http"), mapped.detail)
    }

    @Test
    fun `istisna tanimi imzali adres tasimaz`() {
        val described = DownloadErrors.describe(IOException("failed: $signed"))

        assertFalse(described.contains("SECRET"), described)
        assertFalse(described.contains("http"), described)
        assertTrue(described.startsWith("IOException"), described)
    }
}
