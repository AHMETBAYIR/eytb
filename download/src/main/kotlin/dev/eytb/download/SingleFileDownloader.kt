/*
 * eytb — GPL-3.0.
 */
package dev.eytb.download

import dev.eytb.gate.ByteRange
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * **Tek dosyalık (muxed) progressive** indirme (ADR-0028) — yedek videoların itag 18 akışı
 * gibi bayt aralığı bildirmeyen tam dosyalar.
 *
 * [RangeDownloader]'dan ayrı ince bir yol: MP4 `ftyp/moov/sidx` aralık doğrulaması ve
 * `RangePlan` yok. Dosya `Range: bytes=<have>-` ile kaldığı yerden akıtılır:
 * - `206` + `Content-Range` başlangıcı `have` ise `.part`'a **eklenir**,
 * - `200` (sunucu aralığı yok saydı) ise dosya baştan yazılır,
 * - hata sınıfları [DownloadFailure] sözlüğüyle aynıdır; 403/404/410'da [refreshUrl]
 *   en fazla 2 kez tazeler.
 */
internal class SingleFileDownloader(
    private val http: RangeHttp,
    private val freeBytes: () -> Long,
    private val log: (String) -> Unit = {},
) {
    /** `Range: bytes=0-0` ile toplam boyutu öğrenir. */
    fun probe(url: String): TrackProbe {
        val response = try {
            http.get(url, ByteRange(0, 0))
        } catch (e: IOException) {
            return TrackProbe.Failed(DownloadFailure.NETWORK, DownloadErrors.describe(e))
        }
        response.use { res ->
            return when (res.status) {
                206 -> res.contentRange?.total?.takeIf { it > 0L }?.let { TrackProbe.Known(it) }
                    ?: TrackProbe.Unknown
                200 -> res.contentLength.takeIf { it > 0L }?.let { TrackProbe.Known(it) }
                    ?: TrackProbe.Unknown
                in 500..599, 429 -> TrackProbe.Failed(DownloadFailure.HTTP_TRANSIENT, "HTTP ${res.status}")
                else -> TrackProbe.Failed(DownloadFailure.HTTP_PERMANENT, "HTTP ${res.status}")
            }
        }
    }

    fun download(
        url: String,
        part: File,
        shouldContinue: () -> Boolean,
        onProgress: (Long, Long) -> Unit,
        refreshUrl: () -> String? = { null },
    ): TrackDownload {
        var currentUrl = url
        var refreshes = 0
        while (true) {
            val have = if (part.isFile) part.length() else 0L
            val requestRange = if (have > 0) ByteRange(have, Long.MAX_VALUE) else ByteRange(0, Long.MAX_VALUE)
            if (!shouldContinue()) return TrackDownload.Stopped(DownloadFailure.CANCELLED, have, -1, "iptal edildi")
            val response = try {
                http.get(currentUrl, requestRange)
            } catch (e: IOException) {
                return TrackDownload.Stopped(DownloadFailure.NETWORK, have, -1, DownloadErrors.describe(e))
            }
            var retryWith: String? = null
            response.use { res ->
                when (res.status) {
                    200 -> {
                        val total = res.contentLength.takeIf { it > 0L } ?: -1L
                        return writeBody(res, part, append = false, already = 0L, total = total, shouldContinue = shouldContinue, onProgress = onProgress)
                    }
                    206 -> {
                        val cr = res.contentRange
                        val total = cr?.total ?: -1L
                        val append = have > 0 && cr?.first == have
                        return writeBody(res, part, append = append, already = if (append) have else 0L, total = total, shouldContinue = shouldContinue, onProgress = onProgress)
                    }
                    403, 404, 410 -> {
                        val fresh = if (refreshes < 2 && shouldContinue()) refreshUrl() else null
                        if (!fresh.isNullOrBlank() && fresh != currentUrl) retryWith = fresh
                        else return TrackDownload.Stopped(DownloadFailure.HTTP_PERMANENT, have, -1, "HTTP ${res.status}")
                    }
                    in 500..599, 429 -> return TrackDownload.Stopped(DownloadFailure.HTTP_TRANSIENT, have, -1, "HTTP ${res.status}")
                    else -> return TrackDownload.Stopped(DownloadFailure.HTTP_PERMANENT, have, -1, "HTTP ${res.status}")
                }
            }
            val next = retryWith ?: return TrackDownload.Stopped(DownloadFailure.HTTP_PERMANENT, have, -1, "HTTP reddi")
            log("tek dosya 403/404/410: adres tazeleniyor (${refreshes + 1}/2)")
            currentUrl = next
            refreshes += 1
        }
    }

    private fun writeBody(
        res: RangeHttpResponse,
        part: File,
        append: Boolean,
        already: Long,
        total: Long,
        shouldContinue: () -> Boolean,
        onProgress: (Long, Long) -> Unit,
    ): TrackDownload {
        part.parentFile?.mkdirs()
        var written = already
        try {
            FileOutputStream(part, append).use { out ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    if (!shouldContinue()) {
                        out.flush()
                        return TrackDownload.Stopped(DownloadFailure.CANCELLED, written, total, "iptal edildi")
                    }
                    val read = res.body.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    if (freeBytes() < read) {
                        out.flush()
                        return TrackDownload.Stopped(DownloadFailure.NO_SPACE, written, total, "yer yok")
                    }
                    out.write(buffer, 0, read)
                    written += read
                    onProgress(written, total)
                }
                out.flush()
            }
        } catch (e: IOException) {
            return TrackDownload.Stopped(DownloadFailure.IO, written, total, DownloadErrors.describe(e))
        }
        if (total > 0 && written < total) {
            return TrackDownload.Stopped(DownloadFailure.NETWORK, written, total, "bağlantı erken kapandı ($written/$total)")
        }
        return TrackDownload.Done(written, if (total > 0) total else written, 1)
    }
}
