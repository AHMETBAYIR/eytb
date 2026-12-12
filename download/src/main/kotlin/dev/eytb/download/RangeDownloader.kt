package dev.eytb.download

import dev.eytb.gate.ByteRange
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * HTTP taşıyıcısından bağımsızlık — [RangeDownloader]'ın tek ağ bağımlılığı.
 *
 * Ayrı bir arayüz olmasının sebebi test: JVM'de sahte bir uygulama 206/200/403/416
 * yanıtlarını, kısa gövdeleri ve kopan bağlantıları üretebiliyor; cihaz olmadan
 * "kaldığı yerden devam" iddiası kanıtlanabiliyor. (Araştırma §"Test seam'leri".)
 */
fun interface RangeHttp {
    /** `range` **her zaman** dolu: indirici aralıksız istek atmaz. */
    fun get(url: String, range: ByteRange): RangeHttpResponse
}

/**
 * Tek bir HTTP yanıtı. Gövde **akış** olarak verilir: 200 MB'lık bir videoyu belleğe
 * almak `OutOfMemoryError` demektir, ve `RangeDownloader` yazarken ilerleme/iptal
 * kontrolü yapabilmelidir.
 */
class RangeHttpResponse(
    val status: Int,
    /** `Content-Range` başlığının ayrıştırılmış hâli; yoksa `null`. */
    val contentRange: ContentRange?,
    /** `Content-Length` (bu yanıtın gövdesi için); bilinmiyorsa `-1`. */
    val contentLength: Long,
    val body: InputStream,
    private val onClose: () -> Unit = {},
) : AutoCloseable {

    override fun close() {
        runCatching { body.close() }
        runCatching { onClose() }
    }
}

/** İndirmenin neden durduğu. Hiçbiri "sessizce yut" değil. */
enum class DownloadFailure {
    /** Ağ koptu / okuma hatası. `.part` korunur, devam edilebilir. */
    NETWORK,

    /** Sunucu beklenmeyen bir HTTP durumu döndürdü. */
    HTTP,

    /** İnen baytlar MP4 değil (ftyp/moov/sidx yok) — mux'a gönderilmez. */
    CONTAINER,

    /** Disk dolu. `.part` silinir (araştırma §4.2). */
    NO_SPACE,

    /** Yerel yazma hatası. */
    IO,

    /** `shouldContinue()` false döndü: kullanıcı iptali ya da iptal (revocation). */
    CANCELLED,
}

sealed interface TrackDownload {

    data class Done(val bytes: Long, val total: Long, val requests: Int) : TrackDownload

    data class Stopped(
        val failure: DownloadFailure,
        val bytes: Long,
        val total: Long,
        val detail: String,
    ) : TrackDownload
}

/**
 * Tek bir parçayı (ses **veya** video) bayt aralıklarıyla indirir — **el yazımı**, ~250 satır.
 *
 * ## Neden Media3 `DownloadManager` değil
 *
 * Araştırma §2: mux zorunlu olduğu anda `DownloadManager`'ın değeri "geçici bir staging
 * alanı"na düşüyor, buna karşılık ikinci bir doğruluk kaynağı (`DownloadIndex` SQLite),
 * ikinci bir depolama biçimi (`SimpleCache` span'leri), `CacheDataSource` üzerinden mux
 * dolambaçı ve `DownloadService` tip çatışması getiriyor. Burada ihtiyaç duyulan şey
 * küçük: URL + bayt aralığı + Range başlığı + yarım dosya.
 *
 * ## Devam ettirme (resume)
 *
 * Konum **dosya boyutunun kendisidir** — ayrı bir ilerleme dosyası yok, dolayısıyla
 * "ilerleme kaydı ile dosya uyuşmuyor" diye bir hata sınıfı da yok. `part.length()` kadar
 * bayt diskte varsa sıradaki istek `Range: bytes=<o>-(...)` olur.
 *
 * ## 403/410 ve URL ömrü
 *
 * googlevideo URL'leri `expire` taşır (ölçülen TTL 6 saat, ticket-07 §5.3). Altı saat
 * duraklamış bir indirme 403 alır. `refreshUrl` verilmişse URL **yeniden çözülür**
 * (extractor → kapı) ve konum korunarak devam edilir; verilmemişse indirme başarısız olur.
 * Bu yol `:app` tarafında henüz bağlanmadı (bkz. `DownloadPipeline` başlığı).
 */
class RangeDownloader(
    private val http: RangeHttp,
    private val chunkBytes: Int = RangePlan.CHUNK_BYTES,
    /** Her parça öncesi boş alan kontrolü. Mux tepe tüketimi için [DownloadBudget]. */
    private val freeBytes: () -> Long = { Long.MAX_VALUE },
    private val reserveBytes: Long = DownloadBudget.MIN_FREE_BYTES,
    private val log: (String) -> Unit = {},
) {

    /**
     * `part`'a, `track`'ın aralıklarıyla indirir. Dosya varsa **kaldığı yerden devam eder**.
     *
     * @param shouldContinue her parça öncesi sorulur; `false` → [TrackDownload.Stopped]
     *   `CANCELLED` ve `.part` **korunur** (yeniden denemede devam edilebilsin).
     * @param onProgress `(diskteki bayt, toplam|−1)`.
     * @param refreshUrl 403/410'da yeni URL üretir; `null` ise yenileme yok.
     */
    fun download(
        track: TrackRequest,
        part: File,
        shouldContinue: () -> Boolean = { true },
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        refreshUrl: (() -> String)? = null,
    ): TrackDownload {
        part.parentFile?.let { if (!it.isDirectory) check(it.mkdirs() || it.isDirectory) }
        if (!part.exists() && !part.createNewFile()) {
            return TrackDownload.Stopped(DownloadFailure.IO, 0, -1, "dosya oluşturulamadı: $part")
        }

        var url = track.url
        var total = -1L
        var requests = 0
        var refreshes = 0
        var restarted = false

        while (true) {
            if (!shouldContinue()) {
                return TrackDownload.Stopped(
                    DownloadFailure.CANCELLED, part.length(), total, "iptal edildi",
                )
            }

            if (freeBytes() < reserveBytes) {
                return TrackDownload.Stopped(
                    DownloadFailure.NO_SPACE, part.length(), total,
                    "boş alan ${freeBytes()} B < ${reserveBytes} B",
                )
            }

            val have = part.length()
            if (total > 0 && have >= total) break

            // Diskteki dosya sunucunun dosyasından uzun: bozuk/eski kalıntı. Baştan.
            if (total > 0 && have > total) {
                if (!part.delete() && !part.createNewFile()) {
                    return TrackDownload.Stopped(DownloadFailure.IO, 0, total, "sıfırlanamadı")
                }
                continue
            }

            val range = RangePlan.next(have, track.initRange, track.indexRange, total, chunkBytes)
                ?: break

            val response = try {
                http.get(url, range)
            } catch (e: IOException) {
                return TrackDownload.Stopped(DownloadFailure.NETWORK, have, total, "${e.javaClass.simpleName}: ${e.message}")
            }

            response.use { res ->
                requests++

                when (res.status) {
                    206 -> {
                        val contentRange = res.contentRange
                        if (contentRange != null) {
                            if (contentRange.first != have) {
                                return TrackDownload.Stopped(
                                    DownloadFailure.HTTP, have, total,
                                    "beklenmeyen ofset: istendi $have, geldi ${contentRange.first}",
                                )
                            }
                            if (contentRange.total > 0) total = contentRange.total
                        }
                    }

                    200 -> {
                        // Sunucu Range'i yok saydı (ya da hiç desteklemiyor). Gövde baştan
                        // geliyor: konumu sıfırlayıp tek seferde yazıyoruz.
                        if (restarted) {
                            return TrackDownload.Stopped(
                                DownloadFailure.HTTP, have, total,
                                "sunucu Range'i yok sayıyor (200) — aralıklı indirme mümkün değil",
                            )
                        }
                        restarted = true
                        if (res.contentLength > 0) total = res.contentLength
                        if (!part.delete() && !part.createNewFile()) {
                            return TrackDownload.Stopped(DownloadFailure.IO, 0, total, "sıfırlanamadı")
                        }
                    }

                    403, 410, 401 -> {
                        // URL ömrü bitti (googlevideo `expire`). Yeni URL ile konum korunur.
                        val refresh = refreshUrl
                        if (refresh == null || refreshes >= MAX_REFRESHES) {
                            return TrackDownload.Stopped(
                                DownloadFailure.HTTP, have, total,
                                "HTTP ${res.status}: URL tazelenemedi (deneme $refreshes)",
                            )
                        }
                        refreshes++
                        val fresh = refresh()
                        log("URL tazelendi (HTTP ${res.status}, $refreshes. deneme): ${track.kind}")
                        url = fresh
                        continue
                    }

                    416 -> {
                        // İstenen aralık dosyanın dışında. `Content-Range: bytes */N`
                        // toplamı yine söyler: diskteki dosya ZATEN tam olabilir (bu,
                        // tamamlanmış bir indirmenin bir kez daha denenmesidir).
                        val known = res.contentRange?.total ?: -1
                        if (known > 0) total = known
                        if (total > 0 && have >= total) break
                        // Değilse konum bozuk (başka bir kaynağın kalıntısı): baştan.
                        if (!part.delete() && !part.createNewFile()) {
                            return TrackDownload.Stopped(DownloadFailure.IO, 0, total, "sıfırlanamadı")
                        }
                        continue
                    }

                    else -> return TrackDownload.Stopped(
                        DownloadFailure.HTTP, have, total, "HTTP ${res.status}",
                    )
                }

                val copied = copyTo(
                    body = res.body,
                    part = part,
                    append = have != 0L && res.status == 206,
                    shouldContinue = shouldContinue,
                    onProgress = { written -> onProgress(written, total) },
                )

                when (copied) {
                    is CopyResult.Cancelled -> return TrackDownload.Stopped(
                        DownloadFailure.CANCELLED, part.length(), total, "yazarken iptal",
                    )

                    is CopyResult.Failed -> return TrackDownload.Stopped(
                        copied.failure, part.length(), total, copied.detail,
                    )

                    is CopyResult.Done -> Unit
                }

                if (res.status == 200) break
            }
        }

        val bytes = part.length()
        if (total > 0 && bytes < total) {
            return TrackDownload.Stopped(
                DownloadFailure.NETWORK, bytes, total, "kısa indirme: $bytes / $total",
            )
        }

        val broken = verifyContainer(part, track, total)
        if (broken != null) {
            return TrackDownload.Stopped(DownloadFailure.CONTAINER, bytes, total, broken)
        }

        return TrackDownload.Done(bytes, if (total > 0) total else bytes, requests)
    }

    /**
     * Mux'a girmeden önceki tek kapı: inen baytlar gerçekten fragmented MP4 mü?
     *
     * Kontrol edilenler (hepsi `initRange`/`indexRange` içinde, ek istek yok):
     * - `ftyp` kutusu ve markası (ölçüm: `dash`),
     * - `moov` başlatma segmentinin varlığı,
     * - `indexRange` ile inen baytların `sidx` kutusuyla başlaması.
     *
     * @return `null` = sağlam; değilse insan okur bir açıklama.
     */
    private fun verifyContainer(part: File, track: TrackRequest, total: Long): String? {
        if (part.length() < 16) return "dosya çok küçük: ${part.length()} B"

        val init = readSection(part, 0, track.initRange.length.toInt()) ?: return "init aralığı okunamadı"
        val brand = Mp4Sniff.brand(init) ?: return "ftyp yok — MP4 değil"
        if (!Mp4Sniff.hasMoov(init)) return "moov yok — başlatma segmenti eksik"

        if (total <= 0) return null
        if (!RangePlan.isPlausible(track.initRange, track.indexRange, total)) {
            return "aralıklar dosyayla uyuşmuyor (init ${track.initRange}, index ${track.indexRange}, toplam $total)"
        }

        val index = readSection(part, track.indexRange.start, track.indexRange.length.toInt())
            ?: return "index aralığı okunamadı"
        if (!Mp4Sniff.startsWithSidx(index)) {
            return "index aralığı sidx ile başlamıyor (marka $brand)"
        }
        return null
    }

    private fun readSection(file: File, offset: Long, length: Int): ByteArray? {
        if (length <= 0) return null
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                if (raf.length() < offset + length) return null
                raf.seek(offset)
                ByteArray(length).also { raf.readFully(it) }
            }
        }.getOrNull()
    }

    private sealed interface CopyResult {
        data object Done : CopyResult
        data object Cancelled : CopyResult
        data class Failed(val failure: DownloadFailure, val detail: String) : CopyResult
    }

    /**
     * Gövdeyi diske yazar. İptal her 32 KB'da bir kontrol edilir: 200 MB'lık bir indirmede
     * "iptal" düğmesine basıp 20 saniye beklemek kabul edilemez.
     */
    private fun copyTo(
        body: InputStream,
        part: File,
        append: Boolean,
        shouldContinue: () -> Boolean,
        onProgress: (Long) -> Unit,
    ): CopyResult {
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        var totalWritten = part.length()

        val out = try {
            FileOutputStream(part, append)
        } catch (e: IOException) {
            return CopyResult.Failed(DownloadFailure.IO, "açılamadı: ${e.message}")
        }

        out.use { stream ->
            while (true) {
                if (!shouldContinue()) return CopyResult.Cancelled
                val read = try {
                    body.read(buffer)
                } catch (e: IOException) {
                    // Ağ koptu: yazılan baytlar diskte kalır, devam edilebilir.
                    return CopyResult.Failed(DownloadFailure.NETWORK, "${e.javaClass.simpleName}: ${e.message}")
                }
                if (read < 0) break
                if (read == 0) continue

                try {
                    stream.write(buffer, 0, read)
                } catch (e: IOException) {
                    val full = freeBytes() < reserveBytes
                    return CopyResult.Failed(
                        if (full) DownloadFailure.NO_SPACE else DownloadFailure.IO,
                        "${e.javaClass.simpleName}: ${e.message}",
                    )
                }

                totalWritten += read
                onProgress(totalWritten)
            }
            runCatching { stream.flush() }
        }

        return CopyResult.Done
    }

    /** Tek bir parçanın indirme isteği — `:gate` DTO'sundan türetilir, kopyalanmaz. */
    data class TrackRequest(
        val url: String,
        val initRange: ByteRange,
        val indexRange: ByteRange,
        val kind: TrackKind,
    )

    private companion object {
        const val COPY_BUFFER_BYTES = 32 * 1024

        /**
         * 3: URL 6 saat sonra ölür; bir indirme sırasında üç tazeleme, "iş gerçekten
         * takıldı" demek için makul bir eşik. Sınırsız tazeleme sonsuz döngü riski.
         */
        const val MAX_REFRESHES = 3
    }
}
