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

    /**
     * **Uçuştaki bağlantıyı keser.**
     *
     * İptal, `shouldContinue()` bayrağını çevirmekle biter sanılır; bitmez. Bayrak ancak
     * *parçalar arasında* okunur: 32 KB'lık bir `read()` soket zaman aşımına (30 s) kadar
     * bloklanabilir, yani "iptal"e basıldıktan sonra baytlar inmeye devam eder ve kullanıcı
     * iptalin çalışmadığını görür. `disconnect()` baytı **şimdi** durdurur — LibreTube
     * `DownloadService.kt:506-535` ve yt-dlp'nin iptal yolu da bağlantıyı kapatıyor
     * (`DownloadRunnable.java:171-183`).
     *
     * Varsayılan gövde boş: sahte taşıyıcılar (JVM testleri) bunu uygulamak zorunda değil.
     */
    fun disconnect() = Unit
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
    /** `Content-Encoding`; aralıklı indirmede `identity` dışındaki her değer reddedilir. */
    val contentEncoding: String? = null,
    private val onClose: () -> Unit = {},
) : AutoCloseable {

    override fun close() {
        runCatching { body.close() }
        runCatching { onClose() }
    }
}

/** İndirmenin neden durduğu. Hiçbiri "sessizce yut" değil. */
enum class DownloadFailure {
    /** Ağ koptu / okuma hatası. **Geçici**: `.part` korunur, devam edilebilir. */
    NETWORK,

    /**
     * Sunucu **geçici** bir durum döndürdü: `5xx` ya da `429` (hız sınırı). `.part` korunur.
     *
     * Sınıflandırma yt-dlp'den (`downloader/http.py:191-197`): orada `elif err.status < 500
     * or err.status >= 600: raise` → yani 5xx/429 **yeniden denenebilir**, diğer 4xx
     * **kalıcı**. Aynı ayrım bizde "yarım dosya saklanır mı" sorusunu belirliyor:
     * kalıcı bir hatanın üzerine yeniden indirmek, yarım dosyayı sürdürmek demek değil.
     */
    HTTP_TRANSIENT,

    /** Sunucu **kalıcı** bir ret verdi (404, 403 sonrası tazeleme tükendi, 451…). `.part` silinir. */
    HTTP_PERMANENT,

    /** İnen baytlar tanınan bir konteyner değil (ne MP4 `ftyp` ne WebM `EBML`). */
    CONTAINER,

    /** Disk dolu. Yarım dosya **korunur**: yer açıldıktan sonra kaldığı yerden sürer. */
    NO_SPACE,

    /** Yerel yazma hatası. */
    IO,

    /** `shouldContinue()` false döndü: kullanıcı iptali ya da iptal (revocation). */
    CANCELLED,
    ;

    /**
     * `.part` korunmalı mı? Geçici hatalarda ve **yer yok**ta: her ikisinde de yarım dosya
     * sürdürülebilir bir indirmedir.
     *
     * `NO_SPACE` burada `true` (parite planı P4): eskiden siliniyordu, yani "disk doldu"
     * diyen bir hata indirilen 300 MB'ı da atıyordu. Yer açmak kullanıcının işi; açtıktan
     * sonra "Yeniden dene" kaldığı yerden devam eder. Aynı gerekçe:
     * `DownloadRetryPolicy` `NO_SPACE`i **yeniden denemez** (yer açılmadan düzelmez),
     * ama silmez de.
     */
    val keepsPartial: Boolean
        get() = this == NETWORK || this == HTTP_TRANSIENT || this == CANCELLED || this == NO_SPACE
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
     * Bir parçanın **toplam** boyutunu öğrenir — ilk bayttan önce, ucuz yolla.
     *
     * Tek bir `bytes=0-0` isteği gider (gövde 1 bayt) ve `Content-Range: bytes 0-0/N`
     * başlığından `N` okunur. Sunucu `Range`i yok sayıp `200` dönerse `Content-Length`
     * zaten toplam boyuttur; ikisi de yoksa `null` — çağıran "ölçemedim" diye davranır
     * (`DownloadPreflight` fail-closed).
     *
     * Neden burada: aralık ayrıştırma ve taşıyıcı sözleşmesi ([RangeHttp]) bu sınıfta;
     * ikinci bir HTTP yolu açmak, "ikinci doğruluk kaynağı" demek olurdu.
     *
     * @return ölçüm; bilinmiyorsa [TrackProbe.Unknown], istek düştüyse [TrackProbe.Failed].
     */
    fun probeTotal(track: TrackRequest): TrackProbe {
        val response = try {
            http.get(track.url, ByteRange(0, 0))
        } catch (e: IOException) {
            log("boyut sorgusu düştü (${track.kind}): ${DownloadErrors.describe(e)}")
            return TrackProbe.Failed(DownloadFailure.NETWORK, DownloadErrors.describe(e))
        }

        response.use { res ->
            return when (res.status) {
                206 -> res.contentRange?.total?.takeIf { it > 0L }
                    ?.let { TrackProbe.Known(it) }
                    ?: TrackProbe.Unknown

                200 -> res.contentLength.takeIf { it > 0L }
                    ?.let { TrackProbe.Known(it) }
                    ?: TrackProbe.Unknown

                // 5xx/429 geçici, diğerleri kalıcı — indiricinin sınıflandırmasıyla aynı.
                in 500..599, 429 -> {
                    log("boyut sorgusu HTTP ${res.status} (${track.kind}) — geçici")
                    TrackProbe.Failed(DownloadFailure.HTTP_TRANSIENT, "HTTP ${res.status}")
                }

                else -> {
                    log("boyut sorgusu HTTP ${res.status} (${track.kind})")
                    TrackProbe.Failed(DownloadFailure.HTTP_PERMANENT, "HTTP ${res.status}")
                }
            }
        }
    }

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
        /** 403/410'da yeni URL üretir; `null` dönerse yenileme yok ve indirme **burada** biter. */
        refreshUrl: (() -> String?)? = null,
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
            if (!shouldContinue()) return cancelled(part, total)

            val have = part.length()

            // 1) Diskteki dosya sunucunun dosyasından **uzun**: başka kaynağın (seçenek/itag
            //    değişimi) kalıntısı. Tamamlanma kontrolünden **önce** sorulur — sonra olsaydı
            //    `have >= total` eski baytları "bitti" sayıp aynen işlerdi (P0).
            if (total > 0 && have > total + RESUME_TOLERANCE_BYTES) {
                if (!reset(part)) {
                    return TrackDownload.Stopped(DownloadFailure.IO, 0, total, "sıfırlanamadı")
                }
                continue
            }

            // 2) Tamamlandı mı? Boş alan kontrolünden **once**: son parçadan sonra rezervin
            //    altına düşmüş olabilir — baytlar tamamsa "yer yok" denmez (kararı ön kontrol verir).
            if (total > 0 && have >= total) break

            if (freeBytes() < reserveBytes) {
                return TrackDownload.Stopped(
                    DownloadFailure.NO_SPACE, part.length(), total,
                    "boş alan ${freeBytes()} B < ${reserveBytes} B",
                )
            }

            val range = RangePlan.next(have, track.initRange, track.indexRange, total, chunkBytes)
                ?: break

            val response = try {
                http.get(url, range)
            } catch (e: IOException) {
                return TrackDownload.Stopped(DownloadFailure.NETWORK, have, total, DownloadErrors.describe(e))
            }

            response.use { res ->
                requests++

                // Sıkıştırılmış gövdede `Content-Range` yine sıkıştırılmış boyutları anlatır,
                // yani bayt aralıkları kayar. yt-dlp aynı tuzağı not ediyor
                // (`downloader/http.py:206-211`: "Content-encoding is present, Content-length
                // is not reliable anymore"). Taşıyıcı `identity` istiyor; yine de gelirse ret.
                val encoding = res.contentEncoding
                if (encoding != null && !encoding.equals("identity", ignoreCase = true)) {
                    return TrackDownload.Stopped(
                        DownloadFailure.HTTP_PERMANENT, have, total,
                        "Content-Encoding: $encoding — aralıklı indirmede sıkıştırma kabul edilmez",
                    )
                }

                when (res.status) {
                    206 -> {
                        val contentRange = res.contentRange
                        if (contentRange != null) {
                            if (contentRange.first != have) {
                                // Sunucu istenen aralığı başka bir yerden gönderiyor:
                                // devam ettirme mümkün değil. yt-dlp bu durumda dosyayı siler
                                // ve **bir kez** baştan indirir (`http.py:141-153`), hata
                                // vermez; bir sunucu tuhaflığı indirmeyi kalıcı olarak
                                // öldürmemeli. İkinci kez olursa artık gerçek bir hatadır.
                                log(
                                    "aralık uyuşmadı (istendi $have, geldi ${contentRange.first}) — " +
                                        if (restarted) "tekrar: vazgeçiliyor" else "baştan indiriliyor",
                                )
                                if (restarted) {
                                    return TrackDownload.Stopped(
                                        DownloadFailure.HTTP_PERMANENT, have, total,
                                        "beklenmeyen ofset: istendi $have, geldi ${contentRange.first}",
                                    )
                                }
                                restarted = true
                                total = -1
                                if (!reset(part)) {
                                    return TrackDownload.Stopped(DownloadFailure.IO, 0, total, "sıfırlanamadı")
                                }
                                continue
                            }
                            if (contentRange.total > 0) total = contentRange.total
                        }
                    }

                    200 -> {
                        // Sunucu Range'i yok saydı (ya da hiç desteklemiyor). Gövde baştan
                        // geliyor: konumu sıfırlayıp tek seferde yazıyoruz.
                        if (restarted) {
                            return TrackDownload.Stopped(
                                DownloadFailure.HTTP_PERMANENT, have, total,
                                "sunucu Range'i yok sayıyor (200) — aralıklı indirme mümkün değil",
                            )
                        }
                        restarted = true
                        total = res.contentLength.takeIf { it > 0 } ?: -1
                        if (!reset(part)) {
                            return TrackDownload.Stopped(DownloadFailure.IO, 0, total, "sıfırlanamadı")
                        }
                    }

                    403, 410, 401 -> {
                        // URL ömrü bitti (googlevideo `expire`). Yeni URL ile konum korunur.
                        val refresh = refreshUrl
                        if (refresh == null || refreshes >= MAX_REFRESHES) {
                            return TrackDownload.Stopped(
                                DownloadFailure.HTTP_PERMANENT, have, total,
                                "HTTP ${res.status}: URL tazelenemedi (deneme $refreshes)",
                            )
                        }
                        refreshes++
                        val fresh = refresh()
                        if (fresh == null) {
                            // Tazeleyici adres üretemedi (kapı reddetti / extractor yok): **aynı
                            // adresle** tekrar denemek ölü adrese 3 istek daha demek. Burada biter.
                            return TrackDownload.Stopped(
                                DownloadFailure.HTTP_PERMANENT, have, total,
                                "HTTP ${res.status}: adres tazelenemedi (yeniden çözme reddedildi)",
                            )
                        }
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

                        // yt-dlp'nin ±100 bayt toleransı (`http.py:158-190`): YouTube
                        // dosya sonundan birkaç bayt ekleyip çıkarabiliyor, bu yüzden tam
                        // eşitlik aramak "zaten indirilmiş" dosyayı yeniden indirtiyor.
                        if (total > 0 && kotlin.math.abs(total - have) <= RESUME_TOLERANCE_BYTES) {
                            if (have > total) truncate(part, total)
                            break
                        }
                        if (have == 0L) {
                            // Sıfırdan istenen aralık bile karşılanmıyor: kaynak boş/erişilmez.
                            return TrackDownload.Stopped(
                                DownloadFailure.HTTP_PERMANENT, have, total,
                                "HTTP 416: kaynak boş ya da erişilmez",
                            )
                        }

                        // Toleransın dışında: diskteki dosya bu kaynaktan kalıntı (kalite
                        // değişimi — **uzun** ise eskiden "bitti" sayılıp aynen işleniyordu).
                        // Baştan.
                        if (!reset(part)) {
                            return TrackDownload.Stopped(DownloadFailure.IO, 0, total, "sıfırlanamadı")
                        }
                        continue
                    }

                    // yt-dlp sınıflandırması (`http.py:191-197`): 5xx ve 429 geçici,
                    // diğer 4xx kalıcı. Geçicide `.part` saklanır, sonra devam edilir.
                    in 500..599, 429 -> return TrackDownload.Stopped(
                        DownloadFailure.HTTP_TRANSIENT, have, total, "HTTP ${res.status}",
                    )

                    else -> return TrackDownload.Stopped(
                        DownloadFailure.HTTP_PERMANENT, have, total, "HTTP ${res.status}",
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
                    is CopyResult.Cancelled -> return cancelled(part, total, "yazarken iptal")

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
            // Kısa indirme **geçici** sayılır: kopan bir bağlantının tipik izi. `.part`
            // korunur, bir sonraki deneme kaldığı yerden sürer.
            return TrackDownload.Stopped(
                DownloadFailure.HTTP_TRANSIENT, bytes, total, "kısa indirme: $bytes / $total",
            )
        }
        // ±100 bayt payı: yt-dlp'nin 416 toleransının (`http.py:158-190`) devamı — dosya
        // toplamdan birkaç bayt uzun kalmışsa kırpılır, "fazla bayt" diye hata verilmez.
        if (total > 0 && bytes > total && bytes - total <= RESUME_TOLERANCE_BYTES) {
            truncate(part, total)
        }

        val broken = verifyContainer(part, track, total)
        if (broken != null) {
            return TrackDownload.Stopped(DownloadFailure.CONTAINER, bytes, total, broken)
        }

        return TrackDownload.Done(bytes, if (total > 0) total else bytes, requests)
    }

    /**
     * Son adı almadan önceki tek kapı: inen baytlar **tanınan** bir konteyner mi?
     *
     * ADR-0010'dan sonra iki konteyner de geçerli — mux yok, oynatıcı dosyayı kendi
     * ayrıştırıcısıyla açıyor:
     * - **MP4**: `ftyp` markası, `moov`, `sidx` (hepsi `initRange`/`indexRange` içinde, ek
     *   istek yok),
     * - **WebM/EBML**: başlık kimliği `0x1A45DFA3` yeterli; webm'de `sidx` yoktur, o yüzden
     *   index **içeriği** doğrulanmaz (yalnız aralıkların tutarlılığı).
     *
     * Ölçüldü (ticket 43, cihaz): bu kontrol MP4 varsayımıyla yazıldığı için gerçek bir
     * webm indirmesi `CONTAINER: ftyp yok — MP4 değil` diye reddediliyordu; yani mux
     * kaldırılmış olsa da hattın bir yerinde hâlâ "MP4 olmalı" varsayımı vardı.
     *
     * @return `null` = sağlam; değilse insan okur bir açıklama.
     */
    private fun verifyContainer(part: File, track: TrackRequest, total: Long): String? {
        if (part.length() < 16) return "dosya çok küçük: ${part.length()} B"

        val init = readSection(part, 0, track.initRange.length.toInt()) ?: return "init aralığı okunamadı"

        if (EbmlSniff.isEbml(init)) {
            // WebM: başlık yeter. `sidx`/`moov` yok; aralık tutarlılığı yine soruluyor.
            if (total > 0 && !RangePlan.isPlausible(track.initRange, track.indexRange, total)) {
                return "aralıklar dosyayla uyuşmuyor (init ${track.initRange}, " +
                    "index ${track.indexRange}, toplam $total)"
            }
            return null
        }

        val brand = Mp4Sniff.brand(init)
            ?: return "tanınmayan konteyner: ne ftyp (MP4) ne EBML (webm)"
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

    /**
     * İptal yolu — **tek yer**: uçuştaki bağlantı kesilir, sonra durum döner.
     *
     * Bağlantı kesilmezse `copyTo` içindeki bloklanmış `read()` iptalden sonra da bayt
     * bekler; kesilince `IOException` düşer ve `CopyResult.Cancelled` yoluna değil, hata
     * yoluna girer — o yüzden burada dönmeden **önce** kesiyoruz.
     */
    private fun cancelled(part: File, total: Long, detail: String = "iptal edildi"): TrackDownload {
        runCatching { http.disconnect() }
        return TrackDownload.Stopped(DownloadFailure.CANCELLED, part.length(), total, detail)
    }

    /** `.part`'ı sıfırla: devam ettirme mümkün değilse baştan başlamak için. */
    private fun reset(part: File): Boolean = part.delete() && part.createNewFile()

    /** Dosyayı `length` bayta kısalt (416 sonrası fazla baytlar). */
    private fun truncate(part: File, length: Long) {
        runCatching { RandomAccessFile(part, "rw").use { it.setLength(length) } }
    }

    private fun readSection(file: File, offset: Long, length: Int): ByteArray? {
        if (length <= 0) return null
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
            val mapped = DownloadErrors.fromWrite(e)
            return CopyResult.Failed(mapped.failure, "açılamadı: ${mapped.detail}")
        }

        out.use { stream ->
            while (true) {
                if (!shouldContinue()) return CopyResult.Cancelled
                val read = try {
                    body.read(buffer)
                } catch (e: IOException) {
                    // İptal uçuştaki bağlantıyı kesti (`disconnect`): bu bir ağ hatası değil,
                    // **iptal** — `NETWORK` sayılırsa satır FAILED olur, kuyruğa dönmezdi.
                    if (!shouldContinue()) return CopyResult.Cancelled
                    // Ağ koptu: yazılan baytlar diskte kalır, devam edilebilir.
                    return CopyResult.Failed(DownloadFailure.NETWORK, DownloadErrors.describe(e))
                }
                if (read < 0) break
                if (read == 0) continue

                try {
                    stream.write(buffer, 0, read)
                } catch (e: IOException) {
                    // Sınıfı **errno** söyler, tahmin değil (bkz. [DownloadErrors]):
                    // `ENOSPC`/`EDQUOT` → `NO_SPACE` (`.part` korunur, yer açılınca sürer),
                    // `EACCES` → izin reddi. Eski `freeBytes() < reserveBytes` tahmini,
                    // yer varken düşen bir izin hatasını "yer yok" diye raporluyor ve
                    // diskin dolduğu durumu da yanlış sınıflayabiliyordu.
                    val mapped = DownloadErrors.fromWrite(e)
                    return CopyResult.Failed(
                        mapped.failure,
                        "${e.javaClass.simpleName}: ${mapped.detail}",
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

        /**
         * 416'daki ±100 bayt toleransı — yt-dlp'den aynen (`downloader/http.py:158-190`):
         * "in issue #175 it was revealed that YouTube sometimes adds or removes a few bytes
         * from the end of the file, changing the file size slightly and causing problems".
         * Tam eşitlik arayan bir indirici, aslında bitmiş bir dosyayı baştan indirir.
         */
        const val RESUME_TOLERANCE_BYTES = 100L
    }
}
