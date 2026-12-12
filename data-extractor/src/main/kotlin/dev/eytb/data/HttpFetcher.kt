package dev.eytb.data

/** Tek bir HTTP yanıtı. `:data-extractor` bilinçli olarak hiçbir HTTP istemcisine bağlı değil. */
class HttpResult(
    val code: Int,
    val headers: Map<String, List<String>>,
    val body: ByteArray,
    val url: String,
)

/**
 * HTTP taşıyıcısından bağımsızlık.
 *
 * Neden var: bu modül hem JVM testlerinde hem Android'de çalışır, ama Android'de
 * `java.net.http` **yoktur** (API 36'da bile). Bu yüzden extractor'ın `Downloader`'ı
 * burada somut bir istemciye bağlanmaz; çağıran taraf (Android'de OkHttp, JVM'de
 * `java.net.http`) enjekte eder.
 *
 * Bu arayüz `:app` tarafından implement edilir, dolayısıyla `:app` extractor'ı hiç görmez.
 */
interface HttpFetcher {
    fun execute(
        method: String,
        url: String,
        headers: Map<String, List<String>>,
        body: ByteArray?,
    ): HttpResult
}
