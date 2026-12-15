package dev.eytb.download

import android.util.Log
import dev.eytb.gate.ByteRange
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * [RangeHttp]'nin gerçek uygulaması: `HttpURLConnection`.
 *
 * Neden OkHttp değil: **sıfır yeni bağımlılık**. `:data-extractor` de aynı gerekçeyle
 * `HttpsFetcher`'ı elle yazdı; burada da HTTP istemcisi bir arayüzün arkasında ve tek
 * gereksinim `Range` başlığı.
 *
 * Dört tuzak, hepsi burada ele alınıyor:
 *
 * 1. **`Accept-Encoding: identity`** zorunlu. Platform gzip'i şeffafça açıyor ama
 *    `Content-Range` yine sıkıştırılmış boyutları anlatır → bayt aralıkları kayar. Aralıklı
 *    indirmede gzip **asla** kabul edilmez.
 * 2. **`Range` her istekte yazılır** (indirici aralıksız istek atmaz).
 * 3. **4xx/5xx gövdesi `errorStream`'de**; ayrıca 206 dışındaki yanıtlarda gövdeyi
 *    okumuyoruz — indirici durum koduna göre karar veriyor.
 * 4. **`instanceFollowRedirects`**: googlevideo 302 ile başka bir host'a yönlendirebiliyor.
 *    `Range` başlığı yönlendirmede korunur (HttpURLConnection aynı isteği yeniden kurar).
 */
class HttpUrlRangeHttp(
    private val userAgent: String = DEFAULT_USER_AGENT,
    private val connectTimeoutMs: Int = 20_000,
    private val readTimeoutMs: Int = 30_000,
    /** Bağlantı fabrikası — testte sahte `HttpURLConnection` enjekte edilir. */
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) : RangeHttp {

    /**
     * Uçuştaki bağlantı: iptal **bunu** keser ([RangeHttp.disconnect]).
     *
     * Tek taşıyıcı, tek iş parçacığı (indirici) olduğu için "listeye" gerek yok; ama
     * yazma başka bir iş parçacığından gelebildiği için `@Volatile`.
     */
    @Volatile
    private var inflight: HttpURLConnection? = null

    override fun disconnect() {
        val connection = inflight ?: return
        inflight = null
        Log.i(TAG, "iptal: uçuştaki bağlantı kesiliyor")
        runCatching { connection.disconnect() }
    }

    override fun get(url: String, range: ByteRange): RangeHttpResponse {
        val connection = open(URL(url)).apply {
            requestMethod = "GET"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            useCaches = false
            // Tuzak 1: gzip aralıkla uyuşmaz.
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("User-Agent", userAgent)
            // Açık uçlu aralık (`bytes=0-`): DVR parça indirmesinde parçanın boyutu önceden
            // **bilinmiyor**, sunucu `Content-Range` ile söylüyor. `Long.MAX_VALUE` sonu
            // "dosyanın sonuna kadar" demek, `bytes=0-9223…807` gibi bir istek değil.
            setRequestProperty(
                "Range",
                if (range.endInclusive == Long.MAX_VALUE) {
                    "bytes=${range.start}-"
                } else {
                    range.toHttpRangeHeader()
                },
            )
        }

        inflight = connection

        return try {
            val status = connection.responseCode
            // Tuzak 3: 4xx/5xx gövdesi `errorStream`'de. **Null ise boş akış** — `inputStream`
            // 4xx'te `FileNotFoundException(url)` fırlatır: imzalı googlevideo adresi istisna
            // mesajına (log, bildirim, kayıt) sızar ve indiricinin 403 tazeleme yolu (durum
            // kodu) `NETWORK` hatasına dönüşüp bypass edilirdi.
            val stream: InputStream = when {
                status in 200..299 -> connection.inputStream
                else -> connection.errorStream ?: ByteArrayInputStream(ByteArray(0))
            }

            RangeHttpResponse(
                status = status,
                contentRange = ContentRange.parse(connection.getHeaderField("Content-Range")),
                contentLength = connection.getHeaderFieldLong("Content-Length", -1L),
                body = stream,
                // Tuzak 1'in ikinci yarısı: `identity` istedik ama sunucu yine de sıkıştırdıysa
                // indirici bunu görüp reddeder (offsetler kaymış olur).
                contentEncoding = connection.getHeaderField("Content-Encoding"),
                onClose = {
                    inflight = null
                    runCatching { connection.disconnect() }
                },
            )
        } catch (e: IOException) {
            inflight = null
            runCatching { connection.disconnect() }
            // İstisna mesajı imzalı adres taşıyabilir (bazı uygulamalar URL'i gömer): taşımaz.
            throw IOException(DownloadErrors.describe(e), e)
        }
    }

    companion object {
        /** googlevideo normal bir tarayıcı UA'sı bekliyor; boş UA 403 alıyor. */
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/124.0.0.0 Mobile Safari/537.36"

        private const val TAG = "EytbRangeHttp"

        /** Teşhis için: bağlantı kurulamadığında hangi sınıf/neden — **adres olmadan**. */
        fun describe(e: IOException): String = DownloadErrors.describe(e)
    }
}
