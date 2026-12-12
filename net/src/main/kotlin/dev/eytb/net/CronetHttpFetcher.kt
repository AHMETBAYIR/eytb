package dev.eytb.net

import dev.eytb.data.HttpFetcher
import dev.eytb.data.HttpResult
import org.chromium.net.CronetEngine
import org.chromium.net.CronetException
import org.chromium.net.UploadDataProviders
import org.chromium.net.UrlRequest
import org.chromium.net.UrlResponseInfo
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * [HttpFetcher]'ın Cronet arkasında uygulanması — yani **extractor** istekleri de
 * Chromium yığınından geçer.
 *
 * Cronet'in API'si asenkron (callback tabanlı), `HttpFetcher` ise bloklayan. Köprü
 * burada: `CountDownLatch` ile geri çağrımları bekliyoruz. Bu, extractor'ın kendi
 * iş parçacığı modeline dokunmadan çalışır çünkü extractor zaten çağrılarını kendi
 * arka plan iş parçacıklarında yapıyor.
 */
class CronetHttpFetcher(
    private val engine: () -> CronetEngine,
    private val executor: Executor = SHARED_EXECUTOR,
    private val timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS,
) : HttpFetcher {

    override fun execute(
        method: String,
        url: String,
        headers: Map<String, List<String>>,
        body: ByteArray?,
    ): HttpResult {
        val latch = CountDownLatch(1)
        val collected = ByteArrayOutputStream()
        val buffer = ByteBuffer.allocateDirect(READ_CHUNK_BYTES)

        var statusCode = 0
        var responseHeaders: Map<String, List<String>> = emptyMap()
        var finalUrl = url
        var failure: Throwable? = null

        val callback = object : UrlRequest.Callback() {
            override fun onRedirectReceived(
                request: UrlRequest,
                info: UrlResponseInfo,
                newLocationUrl: String,
            ) {
                // Yönlendirmeleri kendimiz çözüyoruz: extractor'ın indiricisi de öyle
                // yapıyor ve `Range` başlığı yeniden gönderilmeli.
                request.followRedirect()
            }

            override fun onResponseStarted(request: UrlRequest, info: UrlResponseInfo) {
                statusCode = info.httpStatusCode
                responseHeaders = info.allHeaders
                finalUrl = info.url
                request.read(buffer)
            }

            override fun onReadCompleted(
                request: UrlRequest,
                info: UrlResponseInfo,
                buffer: ByteBuffer,
            ) {
                buffer.flip()
                val chunk = ByteArray(buffer.remaining())
                buffer.get(chunk)
                collected.write(chunk)
                buffer.clear()
                request.read(buffer)
            }

            override fun onSucceeded(request: UrlRequest, info: UrlResponseInfo) {
                latch.countDown()
            }

            override fun onFailed(
                request: UrlRequest,
                info: UrlResponseInfo?,
                error: CronetException,
            ) {
                failure = error
                latch.countDown()
            }

            override fun onCanceled(request: UrlRequest, info: UrlResponseInfo?) {
                failure = CancellationException("cronet isteği iptal edildi: $url")
                latch.countDown()
            }
        }

        val builder = engine()
            .newUrlRequestBuilder(url, callback, executor)
            .setHttpMethod(method.uppercase(Locale.ROOT))

        headers.forEach { (name, values) -> values.forEach { builder.addHeader(name, it) } }

        if (body != null && body.isNotEmpty()) {
            builder.setUploadDataProvider(UploadDataProviders.create(body), executor)
        }

        builder.build().start()

        if (!latch.await(timeoutSeconds, TimeUnit.SECONDS)) {
            throw IOException("cronet zaman aşımı (${timeoutSeconds}s): $url")
        }

        failure?.let { throw IOException("cronet hatası: $url", it) }

        return HttpResult(
            code = statusCode,
            headers = responseHeaders,
            body = collected.toByteArray(),
            url = finalUrl,
        )
    }

    private companion object {
        const val READ_CHUNK_BYTES = 64 * 1024
        const val DEFAULT_TIMEOUT_SECONDS = 30L
        val SHARED_EXECUTOR: Executor = Executors.newCachedThreadPool()
    }
}
