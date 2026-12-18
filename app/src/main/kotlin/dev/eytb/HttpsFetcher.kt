package dev.eytb

import dev.eytb.data.HttpFetcher
import dev.eytb.data.HttpResult
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Extractor'ın ağ ihtiyacını `HttpsURLConnection` ile karşılar.
 *
 * Neden OkHttp değil: sıfır yeni bağımlılık. `:data-extractor` zaten hiçbir HTTP
 * istemcisine bağlı değil (`HttpFetcher` arayüzü tam bunun için var); Android'de
 * `java.net.http` **bulunmadığı** için (API 36'da bile) arayüzü doldurmak
 * uygulamanın işi. Tarayıcı taklidi (TLS parmak izi) **yok** (ADR-0002): düz
 * `HttpURLConnection`, zaman aşımları ve keep-alive dışında hiçbir şey ayarlanmıyor.
 *
 * Yedi tuzak, hepsi burada ele alınıyor:
 * 1. **Kısıtlı başlıklar** (`Host`, `Connection`, `Content-Length` …) yazılırsa
 *    `IllegalArgumentException`. Filtreleniyor.
 * 2. **`Accept-Encoding`**: elle yazılırsa platform gzip'i *açmaz* ve extractor'a
 *    sıkıştırılmış JSON gider. Bu yüzden elle yazılan değer atılıp platformun
 *    kendi eklemesine izin veriliyor (o zaman şeffafça açılıyor).
 * 3. **4xx/5xx** gövdesi `errorStream`'de gelir; `inputStream` okumak
 *    `FileNotFoundException` fırlatır (mesajında **tam URL** olur).
 * 4. **Başlık haritası** `null` anahtar (durum satırı) içerir; `HttpFetcher`
 *    sözleşmesi `Map<String, List<String>>` olduğu için ayıklanmalı.
 * 5. **Keep-alive (kanıtlanmamış)**: `finally { connection.disconnect() }` başarılı yolda
 *    gereksiz ve riskli kabul edildi: Android belgeleri `disconnect()`'in havuzdaki
 *    soketi bırakabileceğini söyler ("may close the underlying socket"). Bu yüzden
 *    başarıda akış EOF'a kadar okunup `close()` edilir ve `disconnect()` **çağrılmaz**;
 *    bağlantı havuza döner. Hatalı yolda (4xx/5xx ya da istisna) `errorStream` okunup
 *    kapatıldıktan **sonra** `disconnect()` çağrılır. Ek el sıkışma maliyeti iddiası
 *    (video başına 6 istek × 100–250 ms) **kanıtlanmamıştır**: JVM (JDK 21) ölçümü 8
 *    ardışık POST'ta 1 bağlantı verdi, ama JDK havuzu akış EOF'a ulaşınca bağlantıyı
 *    havuza geri koyuyor ve eski kod (EOF'a kadar okuyup sonra `disconnect()`) da 1
 *    bağlantı verdi; ölçüm eski ve yeni kodu ayırt etmedi. Cihazda ölçüm yapılmayacak
 *    (bilinçli karar). Kod kalır: Android'de `disconnect()` soketi kapatır. Test JVM'de
 *    yalnız geriye dönük bekçidir.
 * 6. **Gövde tavanı**: sınırsız okuma dev bir yanıtta OOM verirdi. Tavan
 *    [MAX_BODY_BYTES]; `Content-Length` tanımlıysa okumadan reddedilir, parçalı
 *    gövdede okuma sırasında kesilir. OOM yerine [ResponseTooLargeException].
 * 8. **Takılan isteği 1,5 sn'de yarıştır (hedge) + bir kez yeniden dene** (2026-12-18):
 *    normal istek tek gider (aşırı istek/YouTube rate-limit yok). İstek 1,5 sn boyunca
 *    **ilerleme göstermezse** (başlık ya da gövde baytı gelmezse) taze bağlantıyla ikinci
 *    bir istek paralel başlatılır; ilk başarılı yanıt kazanır, diğeri arka planda
 *    10 sn sınırına kadar kendi kendine biter. Gövde yavaş ama akıyorsa (her bayt
 *    ilerleme) ikinci istek açılmaz. Okuma zaman aşımı 10 sn'dir (eski 30 sn cihazda
 *    "video 32 sn açılmadı" gibi görünüyordu); `SocketTimeoutException` alan istek
 *    (hedge gelmeden düşen kısa zaman aşımı dahil) bir kez daha denenir. Böylece takılan
 *    tek bir istek 30 sn yerine ~2 sn'de, en kötü ~11,5 sn'de biter (iki deneme de takılırsa).
 * 9. **İmzalı URL istisnada**: `HttpURLConnection` (`FileNotFoundException(url)`,
 *    `MalformedURLException("no protocol: …")`) fırlattığı istisnaya **tam URL'i**
 *    koyar; `googlevideo` URL'i `sig`, `pot`, `expire` taşır ve bu mesaj `Log.*`
 *   havuzlarına ve bildirime kadar gider. Bu yüzden her `IOException` **yeniden
 *    kurulur**: yöntem + host + (varsa) durum kodu + kısa neden. Ham URL mesaja
 *    ve `cause` zincirine girmez (`cause` bilinçli olarak `null`: zincir de loglanır).
 */
internal open class FetchException(message: String) : IOException(message)

/** Yanıt gövdesi [HttpsFetcher]'ın tavanını aştı — OOM yerine tip. */
internal class ResponseTooLargeException(val limitBytes: Int) :
    FetchException("yanıt gövdesi tavanı aşıldı ($limitBytes bayt)")

internal class HttpsFetcher(
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 10_000,
    /** Okunacak gövde tavanı (bayt). Aşılırsa [ResponseTooLargeException]. */
    private val maxBodyBytes: Int = MAX_BODY_BYTES,
    /**
     * İlerleme olmadan bu süre geçerse taze bağlantıyla ikinci istek paralel açılır.
     * Normal istek 1,5 sn altında biter; yalnız takılan istekler hedge edilir (ADR-0040).
     */
    private val hedgeDelayMs: Int = 1_500,
) : HttpFetcher {

    override fun execute(
        method: String,
        url: String,
        headers: Map<String, List<String>>,
        body: ByteArray?,
    ): HttpResult {
        val progressAtNs = AtomicLong(System.nanoTime())
        val onProgress = { progressAtNs.set(System.nanoTime()) }
        val completion = ExecutorCompletionService<HttpResult>(HTTP_POOL)
        completion.submit(Callable { executeOnce(method, url, headers, body, onProgress) })
        var hedged = false
        var inFlight = 1
        while (true) {
            val now = System.nanoTime()
            val idleMs = (now - progressAtNs.get()) / 1_000_000
            val future: Future<HttpResult>? =
                when {
                    hedged -> completion.take()
                    idleMs >= hedgeDelayMs -> {
                        // Takıldı: taze bağlantıyla ikinci istek aynı anda yarışsın.
                        hedged = true
                        inFlight++
                        completion.submit(
                            Callable { executeOnce(method, url, headers, body, onProgress) },
                        )
                        null
                    }
                    else -> completion.poll(
                        (hedgeDelayMs - idleMs).coerceAtLeast(1L),
                        TimeUnit.MILLISECONDS,
                    )
                }
            if (future == null) continue
            inFlight--
            try {
                return future.get()
            } catch (e: ExecutionException) {
                val cause = e.cause ?: e
                if (inFlight > 0) continue
                if (!hedged && cause is SocketTimeoutException) {
                    // Kısa okuma zaman aşımı hedge süresinden önce düştü: bir kez yeniden dene.
                    hedged = true
                    inFlight = 1
                    completion.submit(
                        Callable { executeOnce(method, url, headers, body, onProgress) },
                    )
                    continue
                }
                throw cause
            }
        }
    }

    private fun executeOnce(
        method: String,
        url: String,
        headers: Map<String, List<String>>,
        body: ByteArray?,
        onProgress: (() -> Unit)? = null,
    ): HttpResult {
        // Tuzak 7: bozuk URL'in ham metni (`no protocol: …sig=…`) mesaja girmesin.
        val target = try {
            URL(url)
        } catch (e: MalformedURLException) {
            throw FetchException("$method ?: geçersiz URL (${e.javaClass.simpleName})")
        }
        val connection = target.openConnection() as? HttpURLConnection
            ?: throw FetchException("$method ${target.host}: HTTP değil — '${target.protocol}' şeması desteklenmiyor")

        // 2xx olduğunda `true`: akış EOF'a kadar okunup kapatıldı, soket havuza döner.
        var reusable = false
        // Yalnız zaten okunan durum kodu; hata yolunda `responseCode` **yeniden** çağrılmaz
        // (bağlanma/okuma zaman aşımını bir kez daha öderdi).
        var status = -1
        try {
            connection.apply {
                requestMethod = method
                // Zaman aşımları tek kurulum yolunda, **her** istek için: bağlanma ve okuma.
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = true
                useCaches = false
            }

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
                // Bağlantıyı burada kuran taraf biz olalim ki hata erken çıksın.
                connection.connect()
            }

            status = connection.responseCode
            onProgress?.invoke()
            val success = status in 200..299
            val stream = if (success) connection.inputStream else connection.errorStream
            val declared = if (method == "HEAD") -1L else connection.contentLengthLong
            val payload = stream?.use { readFully(it, declared, onProgress) } ?: ByteArray(0)
            reusable = success

            return HttpResult(
                code = status,
                headers = connection.headerFields
                    .filterKeys { it != null }
                    .mapValues { (_, value) -> value.orEmpty() },
                body = payload,
                url = connection.url.toString(),
            )
        } catch (e: IOException) {
            throw sanitized(method, target, status, e)
        } finally {
            // Tuzak 5: başarıda `disconnect()` yok. Hatalı yolda akış zaten okunup kapandı;
            // şimdi soket kapanır (havuza girmesin).
            if (!reusable) runCatching { connection.disconnect() }
        }
    }

    /**
     * EOF'a kadar okur; [maxBodyBytes] aşılırsa [ResponseTooLargeException].
     * `Content-Length` tanımlıysa ve tavanı aşıyorsa okumadan reddedilir (bayt bayt
     * indirmeye gerek yok); parçalı gövdede tavan okuma sırasında uygulanır.
     */
    private fun readFully(
        stream: InputStream,
        declared: Long,
        onProgress: (() -> Unit)? = null,
    ): ByteArray {
        if (declared > maxBodyBytes) throw ResponseTooLargeException(maxBodyBytes)
        val buffer = ByteArrayOutputStream(INITIAL_BUFFER_BYTES)
        val chunk = ByteArray(CHUNK_BYTES)
        while (true) {
            val read = stream.read(chunk)
            if (read < 0) break
            onProgress?.invoke()
            if (buffer.size() + read > maxBodyBytes) throw ResponseTooLargeException(maxBodyBytes)
            buffer.write(chunk, 0, read)
        }
        return buffer.toByteArray()
    }

    /**
     * Tuzak 7: mesaj **kurulur**, kopyalanmaz — `yöntem host: [HTTP durum — ]Neden: redakte`.
     * Neden, istisna sınıfının adı ve ham mesajın redakte edilmiş halidir. `cause` yok:
     * `Log.w(tag, msg, t)` zinciri yazar, ham istisna oradan sızardı.
     *
     * Zaman aşımı / DNS / bağlantı reddi **aynı JDK tipiyle** yeniden fırlatılır
     * (`IOException` ailesi korunur; tipe bakan çağıranlar aynı görür). Diğerleri
     * [FetchException].
     */
    private fun sanitized(method: String, target: URL, status: Int, e: IOException): IOException {
        if (e is FetchException) return e
        val reason = "${e.javaClass.simpleName}: ${redact(e.message.orEmpty())}"
        val prefix = if (status > 0) "HTTP $status — " else ""
        val message = "$method ${target.host}: $prefix$reason"
        return when (e) {
            is SocketTimeoutException -> SocketTimeoutException(message)
            is UnknownHostException -> UnknownHostException(message)
            is ConnectException -> ConnectException(message)
            else -> FetchException(message)
        }
    }

    /**
     * `CrashRedactor`'ın iki ortak kuralı (URL önce, sonra şemasız `?sig=`/`&id=`) —
     * burada **yerel** kopya: ağ katmanı `:crash`ın kural kümesine derleme zamanında
     * bağlanmaz, kural değişimi ağ katmanını kırmaz. Kural aynı: şemadan boşluğa kadar
     * her şey `<url>`; imzalı URL'in parametreleri `=<redacted>`.
     */
    private fun redact(text: String): String {
        var out = URL_PATTERN.replace(text) { URL_MASK }
        out = QUERY_PARAM_PATTERN.replace(out) { "${it.groupValues[1]}${it.groupValues[2]}=<redacted>" }
        return out
    }

    /** `HttpURLConnection` bu adları kendisi yönetir; elle yazmak bağlantıyı bozar. */
    private fun String.isRestricted(): Boolean = lowercase() in RESTRICTED_HEADERS

    companion object {
        /** Gövde tavanı: 32 MiB (InnerTube JSON ≈ 1 MB, RSS ≈ 5 KB; DASH akışları buradan geçmez). */
        const val MAX_BODY_BYTES: Int = 32 * 1024 * 1024

        private const val INITIAL_BUFFER_BYTES = 16 * 1024
        private const val CHUNK_BYTES = 16 * 1024
        private const val URL_MASK = "<url>"

        /** Deneme/hedge işleri için daemon havuz (normalde her istek tek iş). */
        private val HTTP_POOL: ExecutorService = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "eytb-http").apply { isDaemon = true }
        }

        private val URL_PATTERN = Regex("""[A-Za-z][A-Za-z0-9+.\-]*://\S+""")

        /** `CrashRedactor.PARAM_NAMES` ile aynı liste; şemasız `/videoplayback?sig=…` için. */
        private val QUERY_PARAM_PATTERN = Regex(
            "([?&])(sig|expire|pot|id|v|video_id|videoid|itag|n|mn|mt|mv|mvi|pl|ei|ip|cpn|" +
                "ratebypass|sparams|range|requiressl|lsparams|redirect_counter|playlist_id|channel_id)=[^&\\s]*",
            RegexOption.IGNORE_CASE,
        )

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
