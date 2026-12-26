package dev.eytb.canary

import dev.eytb.data.HttpFetcher
import dev.eytb.data.HttpResult
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * `java.net.http` tabanlı taşıyıcı — **yalnızca JVM** (canary ve testler).
 *
 * Android'de `java.net.http` yok; orada `:app` OkHttp tabanlı bir uygulama enjekte eder.
 * Bu yüzden bu sınıf `:data-extractor`'da değil, burada yaşıyor.
 */
class JvmHttpFetcher : HttpFetcher {

    val requests = AtomicInteger()

    private val client: HttpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(20))
        .build()

    override fun execute(
        method: String,
        url: String,
        headers: Map<String, List<String>>,
        body: ByteArray?,
    ): HttpResult {
        requests.incrementAndGet()

        val builder = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
        headers.forEach { (name, values) -> values.forEach { builder.header(name, it) } }

        when (method.uppercase(Locale.ROOT)) {
            "POST" -> builder.POST(HttpRequest.BodyPublishers.ofByteArray(body ?: ByteArray(0)))
            "HEAD" -> builder.method("HEAD", HttpRequest.BodyPublishers.noBody())
            else -> builder.GET()
        }

        // **Bir kez yeniden dene** (2026-12-18, ADR-0040 ile aynı gerekçe): JVM canary
        // cihaz ağında zaman zaman tek istek 30 sn takılıyor; uygulama HttpsFetcher'ı
        // zaman aşımında taze bağlantıyla tekrar deniyor, canary de aynı davransın.
        val request = builder.build()
        var response: HttpResponse<ByteArray>? = null
        var attempt = 0
        while (response == null) {
            attempt++
            try {
                response = client.send(request, HttpResponse.BodyHandlers.ofByteArray())
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException(e)
            } catch (e: HttpTimeoutException) {
                if (attempt >= 2) throw e
            }
        }

        return HttpResult(
            code = response.statusCode(),
            headers = response.headers().map(),
            body = response.body(),
            url = response.uri().toString(),
        )
    }
}
