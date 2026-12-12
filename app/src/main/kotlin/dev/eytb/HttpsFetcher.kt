package dev.eytb

import dev.eytb.data.HttpFetcher
import dev.eytb.data.HttpResult
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Extractor'ın ağ ihtiyacını `HttpsURLConnection` ile karşılar.
 *
 * Neden OkHttp değil: sıfır yeni bağımlılık. `:data-extractor` zaten hiçbir HTTP
 * istemcisine bağlı değil (`HttpFetcher` arayüzü tam bunun için var); Android'de
 * `java.net.http` **bulunmadığı** için (API 36'da bile) arayüzü doldurmak
 * uygulamanın işi.
 *
 * Dört tuzak, hepsi burada ele alınıyor:
 * 1. **Kısıtlı başlıklar** (`Host`, `Connection`, `Content-Length` …) yazılırsa
 *    `IllegalArgumentException`. Filtreleniyor.
 * 2. **`Accept-Encoding`**: elle yazılırsa platform gzip'i *açmaz* ve extractor'a
 *    sıkıştırılmış JSON gider. Bu yüzden elle yazılan değer atılıp platformun
 *    kendi eklemesine izin veriliyor (o zaman şeffafça açılıyor).
 * 3. **4xx/5xx** gövdesi `errorStream`'de gelir; `inputStream` okumak
 *    `FileNotFoundException` fırlatır.
 * 4. **Başlık haritası** `null` anahtar (durum satırı) içerir; `HttpFetcher`
 *    sözleşmesi `Map<String, List<String>>` olduğu için ayıklanmalı.
 */
internal class HttpsFetcher(
    private val connectTimeoutMs: Int = 20_000,
    private val readTimeoutMs: Int = 30_000,
) : HttpFetcher {

    override fun execute(
        method: String,
        url: String,
        headers: Map<String, List<String>>,
        body: ByteArray?,
    ): HttpResult {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            useCaches = false
        }

        try {
            headers.forEach { (name, values) ->
                if (name.isRestricted()) return@forEach
                // Accept-Encoding'i kendimiz yazmayalım: yazarsak gzip açılmaz.
                if (name.equals("Accept-Encoding", ignoreCase = true)) return@forEach
                values.forEach { connection.addRequestProperty(name, it) }
            }

            if (body != null && method != "GET" && method != "HEAD") {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            } else {
                // Bağlantıyı burada kuran taraf biz olalım ki hata erken çıksın.
                connection.connect()
            }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val payload = stream?.use { readFully(it) } ?: ByteArray(0)

            return HttpResult(
                code = code,
                headers = connection.headerFields
                    .filterKeys { it != null }
                    .mapValues { (_, value) -> value.orEmpty() },
                body = payload,
                url = connection.url.toString(),
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun readFully(stream: java.io.InputStream): ByteArray {
        val buffer = ByteArrayOutputStream(16 * 1024)
        val chunk = ByteArray(16 * 1024)
        while (true) {
            val read = stream.read(chunk)
            if (read < 0) break
            buffer.write(chunk, 0, read)
        }
        return buffer.toByteArray()
    }

    /** `HttpURLConnection` bu adları kendisi yönetir; elle yazmak bağlantıyı bozar. */
    private fun String.isRestricted(): Boolean = lowercase() in RESTRICTED_HEADERS

    private companion object {
        // Dikkat: `Content-Type` burada **yok** — POST gövdeleri için gerekli.
        val RESTRICTED_HEADERS = setOf(
            "connection",
            "content-length",
            "expect",
            "host",
            "transfer-encoding",
            "upgrade",
        )
    }
}
