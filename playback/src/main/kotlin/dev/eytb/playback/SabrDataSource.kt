package dev.eytb.playback

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import dev.eytb.data.HttpFetcher
import dev.eytb.data.HttpResult
import dev.eytb.data.SabrClient
import dev.eytb.data.SabrStreamReader
import dev.eytb.gate.SabrStreams
import java.net.HttpURLConnection
import java.net.URL

/**
 * **SABR akışı için Media3 [DataSource]** — tek itag'in WebM bayt akışını UMP POST'larıyla
 * üretir. Saf istek/birleştirme mantığı `:data-extractor/SabrStreamReader`'dadır; burada
 * yalnız Media3 sözleşmesi (aç/kapat/bayt oku) ve HTTP taşıyıcısı vardır.
 *
 * `open` uzunluk olarak `-1` (bilinmiyor) döner: SABR akışı canlı bir oturumdan gelir,
 * dosya boyutu baştan bilinmez. `read` tükenince bir sonraki UMP isteğini yapar; akış sonu
 * (`-1`) ya da attestation hatası (`IOException`) yukarı iletilir.
 */
@UnstableApi
internal class SabrDataSource(
    private val client: SabrClient,
    private val streams: SabrStreams,
    private val itag: Int,
    private val uri: Uri,
) : DataSource {

    private var reader: SabrStreamReader? = null
    private var startTimeMs: Long = 0L
    private var skipBytes: Long = 0L

    override fun addTransferListener(transferListener: TransferListener) {
        // SABR tek bir HTTP akışı değil, istek başına UMP yanıtı: bayt sayaç bildirimi yok.
    }

    /**
     * Açılış **zaman tabanlı seek** destekler (2026-12-17): sahte seek konumundan hedef
     * zamanı çözer ve okuyucuyu `playerTimeMs = hedef` ile açar; sunucu medyayı o andan
     * verir. Bayt atlama (eski yol) yalnız sahte olmayan konumlarda yedek kalır.
     */
    override fun open(dataSpec: DataSpec): Long {
        val seekTime = SabrSeekPosition.timeMs(dataSpec.position)
        startTimeMs = seekTime?.coerceAtLeast(0L) ?: 0L
        skipBytes = if (seekTime != null) 0L else dataSpec.position.coerceAtLeast(0L)
        Log.i("EytbSabr", "open itag=$itag position=${dataSpec.position} seekMs=$startTimeMs skip=$skipBytes")
        reader?.close()
        reader = null
        return C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val activeReader =
            reader
                ?: SabrStreamReader(
                    client,
                    streams,
                    itag,
                    onDebug = { Log.i("EytbSabr", it) },
                ).also {
                    it.open(position = skipBytes, startTimeMs = startTimeMs)
                    skipBytes = 0L
                    reader = it
                }
        return activeReader.read(buffer, offset, length)
    }

    override fun getUri(): Uri? = uri

    override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()

    override fun close() {
        reader?.close()
        reader = null
    }

    class Factory(
        private val client: SabrClient,
        private val streams: SabrStreams,
        private val itag: Int,
        private val uri: Uri,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = SabrDataSource(client, streams, itag, uri)
    }
}

/**
 * SABR POST'ları için düz `HttpURLConnection` taşıyıcısı — Android'de OkHttp yok, TLS
 * taklidi yok (ADR-0002). Hatalar `SabrClient` tarafından `sabr.transport_error`'a çevrilir;
 * adres loglanmaz.
 */
internal class SabrHttpFetcher(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 20_000,
) : HttpFetcher {

    override fun execute(
        method: String,
        url: String,
        headers: Map<String, List<String>>,
        body: ByteArray?,
    ): HttpResult {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            for ((name, values) in headers) {
                for (value in values) connection.addRequestProperty(name, value)
            }
            if (body != null && body.isNotEmpty() && method != "GET") {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
            val responseHeaders = linkedMapOf<String, List<String>>()
            for ((key, value) in connection.headerFields) {
                if (key != null && value != null) responseHeaders[key] = value
            }
            return HttpResult(code = code, headers = responseHeaders, body = bytes, url = url)
        } finally {
            connection.disconnect()
        }
    }
}
