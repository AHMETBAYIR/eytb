package dev.eytb

import dev.eytb.data.HttpFetcher
import dev.eytb.data.HttpResult
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * Ticket 79 — sunucu `Date` başlığından saat gözlemi (app bağlantısı).
 *
 * Yeni ağ isteği yok: sarmalayıcı yalnız zaten yapılan yanıtın başlığını okur.
 */
class ServerTimeTest {

    private class FakeFetcher(
        private val result: HttpResult,
    ) : HttpFetcher {
        var calls = 0
            private set

        override fun execute(
            method: String,
            url: String,
            headers: Map<String, List<String>>,
            body: ByteArray?,
        ): HttpResult {
            calls++
            return result
        }
    }

    private fun httpResult(code: Int, headers: Map<String, List<String>>) =
        HttpResult(code = code, headers = headers, body = ByteArray(0), url = "https://example.test/")

    @Test
    fun `sunucu date basligi ayristirilir`() {
        val parsed = parseServerDate(mapOf("Date" to listOf("Mon, 14 Dec 2026 20:30:00 GMT")))
        assertEquals(Instant.parse("2026-12-14T20:30:00Z"), parsed)

        // Başlık adı büyük/küçük harf duyarsız; bozuk/eksik başlık null.
        assertEquals(
            Instant.parse("2026-12-14T20:30:00Z"),
            parseServerDate(mapOf("date" to listOf("Mon, 14 Dec 2026 20:30:00 GMT"))),
        )
        assertNull(parseServerDate(emptyMap()))
        assertNull(parseServerDate(mapOf("Date" to listOf("bozuk"))))
    }

    @Test
    fun `basarili yanit saati besler ve ek istek yok`() {
        val fake = FakeFetcher(httpResult(200, mapOf("Date" to listOf("Mon, 14 Dec 2026 20:30:00 GMT"))))
        val seen = mutableListOf<Instant>()
        val fetcher = ServerTimeFetcher(fake, onServerTime = { seen += it })

        val result = fetcher.execute("GET", "https://example.test/", emptyMap(), null)

        assertEquals(200, result.code)
        assertEquals(1, fake.calls, "ek ağ isteği yok")
        assertEquals(listOf(Instant.parse("2026-12-14T20:30:00Z")), seen)
    }

    @Test
    fun `hata yaniti da date tasiyorsa saati besler`() {
        val fake = FakeFetcher(httpResult(503, mapOf("Date" to listOf("Mon, 14 Dec 2026 20:31:00 GMT"))))
        val seen = mutableListOf<Instant>()
        val fetcher = ServerTimeFetcher(fake) { seen += it }

        val result = fetcher.execute("GET", "https://example.test/", emptyMap(), null)

        assertEquals(503, result.code)
        assertEquals(listOf(Instant.parse("2026-12-14T20:31:00Z")), seen)
    }

    @Test
    fun `date yoksa veya callback patlarsa yanit bozulmaz`() {
        val noDate = FakeFetcher(httpResult(200, emptyMap()))
        val seen = mutableListOf<Instant>()
        val first = ServerTimeFetcher(noDate) { seen += it }.execute("GET", "https://example.test/", emptyMap(), null)
        assertEquals(200, first.code)
        assertEquals(emptyList<Instant>(), seen)

        val withDate = FakeFetcher(httpResult(200, mapOf("Date" to listOf("Mon, 14 Dec 2026 20:30:00 GMT"))))
        val second = ServerTimeFetcher(withDate) { error("saat yazılamadı") }
            .execute("GET", "https://example.test/", emptyMap(), null)
        assertEquals(200, second.code)
    }
}
