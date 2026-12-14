package dev.eytb.download

import dev.eytb.gate.ByteRange
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile

/**
 * DVR kaydını **parça parça** indirir: `sq=0 … sq=N`, sırayla, tek `.part` dosyasına ekleyerek.
 *
 * ## Neden ayrı sınıf
 *
 * [RangeDownloader] tek bir dosyayı `Range` başlığıyla indiriyor ve **konumu dosya boyu**
 * olarak biliyor. DVR'da böyle bir dosya yok: kaynak numaralı parçalardan oluşuyor, her
 * parça kendi HTTP kaynağı ([SegmentPlan]). Bayt aralıklarını parça sınırlarına uydurmaya
 * çalışmak (aralıkları "yeniden yorumlamak") sessizce bozuk dosya üretme riski demekti;
 * bu yüzden ikinci, dar bir indirici var.
 *
 * ## Devam ettirme (resume)
 *
 * Konum **parça numarasıdır**, dosya boyu değil: parçaların boyutu önceden bilinmiyor.
 * Her parça tamamlandığında `next` numarası ve o ana kadarki bayt sayısı küçük bir yan
 * dosyaya (`<part>.segs`) yazılıyor. Kopan bir indirme yeniden başladığında `.part`
 * yan dosyadaki ofsete **kırpılıyor** ve sıradaki parçadan devam ediliyor — yani yarım
 * kalan parça tekrar iniyor, dosyada çöp bırakmıyor.
 *
 * ## Neden baştan indirmek yok
 *
 * İki saatlik bir DVR kaydı yüzlerce MB. Ağ koptuğunda baştan başlamak, ticket'ın
 * "yarın çevrimdışı izleyeceğim" senaryosunu fiilen imkânsız kılardı.
 */
class SegmentDownloader(
    private val http: RangeHttp,
    private val freeBytes: () -> Long = { Long.MAX_VALUE },
    private val reserveBytes: Long = DownloadBudget.MIN_FREE_BYTES,
    private val log: (String) -> Unit = {},
) {

    /**
     * @param plan hangi parçalar, hangi adresten.
     * @param part hedef `.part` dosyası (yoksa oluşturulur).
     * @param shouldContinue her parça öncesi sorulur; `false` → `CANCELLED`, `.part` korunur.
     * @param onProgress `(diskteki bayt, tahmini toplam|−1)`.
     */
    fun download(
        plan: SegmentPlan,
        part: File,
        shouldContinue: () -> Boolean = { true },
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): TrackDownload {
        part.parentFile?.let { if (!it.isDirectory) check(it.mkdirs() || it.isDirectory) }

        val state = sidecar(part)
        var next = plan.first
        var offset = 0L

        val resumed = readState(state)
        if (resumed != null && part.isFile) {
            next = resumed.first
            offset = minOf(resumed.second, part.length())
            // Yarım inen parçayı at: ofset son **tamamlanmış** parçanın sonu.
            runCatching { RandomAccessFile(part, "rw").use { it.setLength(offset) } }
            log("DVR devam: parça $next, ${offset} B diskte")
        } else {
            if (part.isFile && !part.delete()) {
                return TrackDownload.Stopped(DownloadFailure.IO, 0, -1, "sıfırlanamadı: $part")
            }
            if (!part.createNewFile()) {
                return TrackDownload.Stopped(DownloadFailure.IO, 0, -1, "dosya oluşturulamadı: $part")
            }
        }

        if (next > plan.last) {
            // Önceki deneme son parçayı da bitirmiş: yapacak iş yok.
            state.delete()
            return TrackDownload.Done(offset, offset, 0)
        }

        val total = if (plan.estimatedBytes > 0) plan.estimatedBytes else -1L
        var requests = 0

        for (number in next..plan.last) {
            if (!shouldContinue()) {
                return TrackDownload.Stopped(DownloadFailure.CANCELLED, offset, total, "iptal edildi")
            }
            if (freeBytes() < reserveBytes) {
                return TrackDownload.Stopped(
                    DownloadFailure.NO_SPACE, offset, total,
                    "boş alan ${freeBytes()} B < $reserveBytes B",
                )
            }

            val piece = try {
                fetch(plan.urlOf(number))
            } catch (e: IOException) {
                return TrackDownload.Stopped(
                    DownloadFailure.NETWORK, offset, total, "${e.javaClass.simpleName}: ${e.message}",
                )
            }
            requests++

            when (piece.status) {
                206, 200 -> {
                    // 206'da gelen aralık baştan başlamalı: parça **tek** kaynak, ofset yok.
                    val first = piece.contentRange?.first
                    if (first != null && first != 0L) {
                        return TrackDownload.Stopped(
                            DownloadFailure.HTTP_PERMANENT, offset, total,
                            "parça $number beklenmeyen ofsetten geldi: $first",
                        )
                    }

                    val written = try {
                        append(piece, part)
                    } catch (e: IOException) {
                        return TrackDownload.Stopped(
                            DownloadFailure.IO, offset, total, "${e.javaClass.simpleName}: ${e.message}",
                        )
                    }

                    // Kısa gövde: parça eksik. Ofseti **son tamamlanmış parçaya** geri al ve
                    // geçici hata bildir — aynı parça yeniden iner, dosyada çöp kalmaz.
                    val expected = piece.contentRange?.total?.takeIf { it > 0 } ?: piece.contentLength
                    if (expected > 0 && written != expected) {
                        truncate(part, offset)
                        return TrackDownload.Stopped(
                            DownloadFailure.HTTP_TRANSIENT, offset, total,
                            "parça $number eksik indi: $written / $expected B",
                        )
                    }

                    offset += written
                    writeState(state, number + 1, offset)
                    onProgress(offset, total)
                }

                403, 410, 401 -> {
                    // URL ömrü bitti (googlevideo `expire`). Yeniden deneme **yeni plan** ister:
                    // parça numaraları sabit olduğu için taze URL ile kaldığı yerden sürer.
                    truncate(part, offset)
                    return TrackDownload.Stopped(
                        DownloadFailure.HTTP_PERMANENT, offset, total,
                        "parça $number: HTTP ${piece.status} — adresin ömrü bitti, yeniden dene",
                    )
                }

                in 500..599, 429 -> {
                    truncate(part, offset)
                    return TrackDownload.Stopped(
                        DownloadFailure.HTTP_TRANSIENT, offset, total,
                        "parça $number: HTTP ${piece.status}",
                    )
                }

                else -> {
                    truncate(part, offset)
                    return TrackDownload.Stopped(
                        DownloadFailure.HTTP_PERMANENT, offset, total,
                        "parça $number: HTTP ${piece.status}",
                    )
                }
            }
        }

        state.delete()
        log("DVR tamam: ${plan.count} parça, $offset B, $requests istek")
        return TrackDownload.Done(offset, offset, requests)
    }

    /**
     * Tek parçayı **açık uçlu** aralıkla ister (`bytes=0-`).
     *
     * `Range` başlığı yine gidiyor: aralıklı taşıyıcı sözleşmesini ([RangeHttp]) parça
     * indirmek için ikinci bir HTTP yoluna bölmek, `HttpUrlRangeHttp`'nin dört tuzağını
     * (identity, yönlendirme, hata gövdesi) ikinci kez çözmek olurdu.
     */
    private fun fetch(url: String): RangeHttpResponse =
        http.get(url, ByteRange(0, Long.MAX_VALUE))

    /** Yanıt gövdesini `.part`'ın sonuna ekler; kaç bayt yazdığını döner. */
    private fun append(piece: RangeHttpResponse, part: File): Long {
        var written = 0L
        piece.use { res ->
            res.body.use { input ->
                FileOutputStream(part, true).use { out ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        out.write(buffer, 0, read)
                        written += read
                    }
                }
            }
        }
        return written
    }

    private fun truncate(part: File, length: Long) {
        runCatching { RandomAccessFile(part, "rw").use { it.setLength(length) } }
    }

    /** Devam bilgisi: `<part>.segs` içinde `next offset`. Bozuksa `null` (baştan). */
    private fun sidecar(part: File): File = File(part.parentFile, part.name + SIDECAR_SUFFIX)

    private fun readState(state: File): Pair<Int, Long>? {
        if (!state.isFile) return null
        val text = runCatching { state.readText() }.getOrNull()?.trim() ?: return null
        val parts = text.split(' ')
        if (parts.size != 2) return null
        val next = parts[0].toIntOrNull() ?: return null
        val offset = parts[1].toLongOrNull() ?: return null
        return next to offset
    }

    private fun writeState(state: File, next: Int, offset: Long) {
        runCatching { state.writeText("$next $offset") }
    }

    companion object {
        /** Devam dosyasının soneki; `.part` ile aynı dizinde durur (staging). */
        const val SIDECAR_SUFFIX = ".segs"

        private const val COPY_BUFFER_BYTES = 64 * 1024
    }
}
