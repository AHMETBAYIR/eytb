package dev.eytb.download

import dev.eytb.policy.VideoId
import java.io.File

/** Pipeline'a verilen durdurma kararı. `Stop` kelimesi bilinçli: "iptal" bir karardır. */
enum class Stop {
    /** Devam. */
    CONTINUE,

    /** Kullanıcı iptali: `.part` **korunur**, satır `QUEUED`'a döner (yeniden başlatılabilir). */
    CANCEL,

    /**
     * İzin geri alındı (kanal allowlist'ten çıktı ya da bütçe/saat bitti): `.part`
     * **silinir**, satır `FAILED` olur. Bu dosya asla `READY` olmaz.
     */
    REVOKE,
}

/** Bildirim ve ekran için ilerleme. `total = -1` → oran bilinmiyor (belirsiz çubuk). */
data class DownloadProgress(
    val state: DownloadState,
    val bytesDone: Long,
    val bytesTotal: Long,
) {
    val fraction: Float?
        get() = if (bytesTotal > 0) (bytesDone.toDouble() / bytesTotal).toFloat().coerceIn(0f, 1f) else null
}

/**
 * İndirme hattı: iki izi indir → her birini atomik commit et → iz demeti kaydı.
 *
 * ## ADR-0010: mux yok
 *
 * Izler **ayrı dosyalara** yazılır (`<id>.video.webm`, `<id>.audio.webm`); tek dosyaya
 * birleştirme yok. Eski hat iki izi `Transformer`'a verip tek MP4 üretiyordu ve bu, MP4'e
 * mux'lanamayan her çifti (YouTube DVR'i: VP9/Opus webm) indirilemez yapıyordu. Mux'u
 * kaldırmak hem kodek kısıtını hem de "yarım mux" hata sınıfını ortadan kaldırdı; birleştirme
 * oynatma anında ve bedava (`MergingMediaSource`).
 *
 * ## Sıra ve iptal
 *
 * Tek iş parçacığı, tek video. Ses ve video **sırayla** iner: paralel indirme iki kat
 * bağlantı ve iki kat iptal yüzeyi demek, kazanç ise son iki dakikada ~%30; 300 MB'lık bir
 * indirmede fark yaratmıyor (araştırma §"eytb için öneri": "iki `.part` dosyası sırayla
 * (veya iki paralel akışla)").
 *
 * ## İki aşamalı akış (parite planı P4)
 *
 * 1. **Ön kontrol** ([DownloadPreflight]): ilk bayttan önce iki izin toplam boyutu `0-0`
 *    aralık sorgusuyla öğrenilir ve boş alan/üst sınır karşılaştırılır. Sığmıyorsa hiç
 *    bayt inmez — eskiden 300 MB indirilip sonra "yer yok" deniyordu.
 * 2. **İndirme** ([DownloadRetryPolicy]): geçici hatalar (`NETWORK`, `5xx/429`) 3 denemeye
 *    kadar, artan beklemeyle ve **aynı `.part`** üzerinden tekrarlanır; kalıcı hatalar ve
 *    durdurma kararları (`CANCEL`/`REVOKE`) asla tekrarlanmaz. Bittiğinde her iz tek tek
 *    `commit` edilir (`fsync` + atomik rename), kayıt `READY` + iz demeti olur.
 *
 * Mux sonrası ikinci yer kontrolü **kalktı**: ikinci bir kopya üretilmiyor, `.part` → son ad
 * bir rename. Yer hesabı tek yerde: ilk bayttan önce.
 *
 * ## `Stop` her parça başına sorulur
 *
 * Kanal indirme sırasında allowlist'ten çıkarılırsa dosya `READY` olmamalı; bu, ADR-0001'in
 * "yeni bir içerik yolu aynı kapıdan geçmek zorunda" kuralının indirme tarafındaki karşılığı
 * (araştırma §5.1/4). Kararı çağıran verir (servis: `LocalPlaybackGate` + iptal bayrağı);
 * burası yalnızca uygular.
 *
 * ## Android yok
 *
 * `Context` yok, `Log` yok: tamamı JVM testinde çalışır. Mux kaldırıldığı için `Context`'e
 * ihtiyaç duyan hiçbir aşama kalmadı — modül Android'siz test edilebiliyor.
 */
class DownloadPipeline(
    private val http: RangeHttp,
    private val library: LocalLibrary,
    private val freeBytes: () -> Long,
    private val chunkBytes: Int = RangePlan.CHUNK_BYTES,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val now: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {},
    /** URL ömrü bittiğinde (403/410) yeni adres üretir; `null` → tazeleme yok. */
    private val refreshUrl: (TrackKind) -> String? = { null },
    /**
     * Yeniden deneme beklemesi; testte no-op. Üretimde gerçek uyku — başka bir işçi yok.
     * Enjekte edilir çünkü 1+3 saniyelik bekleme testleri yavaşlatmamalı.
     */
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) {

    fun run(
        spec: DownloadSpec,
        attempt: Int = nextAttempt(spec.videoId),
        stop: () -> Stop = { Stop.CONTINUE },
        onProgress: (DownloadProgress) -> Unit = {},
    ): DownloadRecord {
        library.ensure()

        var record = DownloadRecord(
            videoId = spec.videoId,
            channelId = spec.channelId,
            title = spec.title,
            durationSeconds = spec.durationSeconds,
            quality = spec.quality,
            bytes = 0,
            state = DownloadState.QUEUED,
            tracks = emptyList(),
            optionId = spec.optionId,
            attempt = attempt,
            createdAt = existingCreatedAt(spec.videoId) ?: now(),
            completedAt = 0,
            error = null,
            conversion = null,
        )
        library.put(record)
        report(onProgress, record, DownloadProgress(DownloadState.QUEUED, 0, -1))

        // `.part` **kaynağa** bağlı: aynı videonun başka itagtı (kalite değişimi) eskiden
        // aynı `.part`'ı sürdürüyordu — 8 KB eski iz + kalanı yeni iz = bozuk dosya, READY.
        val videoPart = library.staging.part(spec.videoId.value, TrackKind.VIDEO, attempt, sourceKey(spec, TrackKind.VIDEO))
        val audioPart = library.staging.part(spec.videoId.value, TrackKind.AUDIO, attempt, sourceKey(spec, TrackKind.AUDIO))
        val singlePart = library.staging.part(spec.videoId.value, TrackKind.SINGLE, attempt, sourceKey(spec, TrackKind.SINGLE))

        val downloader = RangeDownloader(
            http = http,
            chunkBytes = chunkBytes,
            freeBytes = freeBytes,
            log = log,
        )
        // Tek dosyalık (muxed) yedek akış için ince indirici (ADR-0028) — bayt aralığı yok.
        val singleDownloader = SingleFileDownloader(http = http, freeBytes = freeBytes, log = log)

        // DVR (ticket 43): bayt aralığı yok, numaralı parçalar var. İki indirici **yan yana**
        // duruyor; hangisinin çalışacağını `spec` söylüyor (plan varsa parça yolu).
        val segmentDownloader = SegmentDownloader(http = http, freeBytes = freeBytes, log = log)

        val videoPlan = if (TrackKind.VIDEO in spec.kinds) spec.segmentsFor(TrackKind.VIDEO) else null
        val audioPlan = if (TrackKind.AUDIO in spec.kinds) spec.segmentsFor(TrackKind.AUDIO) else null
        // `requestFor` yalnız bayt aralıklı parçalarda çağrılır: DVR'da çağrılsaydı
        // "init aralığı yok" diye patlardı — kapı (ADR-0001) değil, tip sözleşmesi.
        // **İnmeyecek iz sorulmaz** (ticket 33): yalnız-ses demetinde video ne aralık ne
        // plan üretiyor; `requestFor(VIDEO)` çağrılsaydı indirilmeyecek bir parçayı
        // doğrulayıp sahte bir ret üretirdi.
        val videoRequest =
            if (videoPlan == null && TrackKind.VIDEO in spec.kinds) {
                spec.requestFor(TrackKind.VIDEO)
            } else {
                null
            }
        val audioRequest = if (audioPlan == null && TrackKind.AUDIO in spec.kinds) spec.requestFor(TrackKind.AUDIO) else null
        // Tek dosyalık (muxed) yol: bayt aralığı yok, tam dosya `singleDownloader`'dan iner.
        val singleUrl = if (spec.singleFile) spec.video.url else null

        // ---- 0) ön kontrol: ilk bayttan **önce** --------------------------------------
        // İki `0-0` aralık sorgusu (gövde 1 bayt): toplam boyut `Content-Range`'tan gelir.
        // Sığmıyorsa/ölçülemiyorsa tek bayt inmez; satır FAILED + Türkçe gerekçe olur ve
        // **önceki denemenin `.part`'ları silinmez** (yer açılınca kaldığı yerden sürsün).
        val videoProbe = when {
            singleUrl != null -> probeSingleWithRetry(singleDownloader, singleUrl, stop)
            videoRequest != null -> probeWithRetry(downloader, videoRequest, stop)
            else -> estimateProbe(videoPlan)
        }
        val audioProbe = audioRequest?.let { probeWithRetry(downloader, it, stop) }
            ?: estimateProbe(audioPlan)
        val freeNow = freeBytes()
        val usedNow = library.usedBytes()
        when (
            val verdict = DownloadPreflight.decide(
                videoProbe,
                audioProbe,
                freeNow,
                usedNow,
                maxBytes,
                // Yalnız-ses demetinde video probu **yok** (ölçülmedi → `Unknown`); onu
                // saymak "boyut öğrenilemedi" diye reddederdi (ticket 33).
                audioOnly = spec.audioOnly,
                singleOnly = spec.singleFile,
            )
        ) {
            is DownloadPreflight.Verdict.Refused -> {
                val failed = record.withState(DownloadState.FAILED, now()).copy(error = verdict.error)
                library.putTerminal(failed)
                log("ön kontrol: reddedildi — ${verdict.error}")
                report(onProgress, failed, DownloadProgress(DownloadState.FAILED, 0, -1))
                return failed
            }

            DownloadPreflight.Verdict.Proceed -> log(
                "ön kontrol: video=$videoProbe ses=$audioProbe " +
                    "gereken=${DownloadBudget.required(
                        videoProbe.bytesOrNull ?: -1L,
                        audioProbe.bytesOrNull ?: -1L,
                    )} B boş=$freeNow B kullanım=$usedNow B sınır=$maxBytes B",
            )
        }

        // ---- 1) iki parça -------------------------------------------------------------
        record = record.withState(DownloadState.DOWNLOADING, now())
        library.put(record)

        var videoTotal = videoProbe.bytesOrNull ?: -1L
        var audioTotal = audioProbe.bytesOrNull ?: -1L
        var videoDone = 0L
        var audioDone = 0L

        fun emit() = report(
            onProgress,
            record,
            DownloadProgress(
                state = record.state,
                bytesDone = videoDone + audioDone,
                bytesTotal = if (videoTotal > 0 && audioTotal > 0) videoTotal + audioTotal else -1,
            ),
        )

        for (kind in spec.kinds) {
            val part = when (kind) {
                TrackKind.VIDEO -> videoPart
                TrackKind.AUDIO -> audioPart
                TrackKind.SINGLE -> singlePart
            }
            val request = when (kind) {
                TrackKind.VIDEO -> videoRequest
                TrackKind.AUDIO -> audioRequest
                TrackKind.SINGLE -> null
            }
            val plan = when (kind) {
                TrackKind.VIDEO -> videoPlan
                TrackKind.AUDIO -> audioPlan
                TrackKind.SINGLE -> null
            }

            val progress: (Long, Long) -> Unit = { written, total ->
                if (kind == TrackKind.AUDIO) {
                    audioDone = written
                    if (total > 0) audioTotal = total
                } else {
                    videoDone = written
                    if (total > 0) videoTotal = total
                }
                emit()
            }

            val result = if (kind == TrackKind.SINGLE) {
                val url = checkNotNull(singleUrl) { "SINGLE: tek dosya adresi yok" }
                downloadWithRetry(kind = kind, part = part, stop = stop) {
                    singleDownloader.download(
                        url = url,
                        part = part,
                        shouldContinue = { stop() == Stop.CONTINUE },
                        onProgress = progress,
                        refreshUrl = { refreshUrl(kind) },
                    )
                }
            } else if (plan != null) {
                downloadWithRetry(kind = kind, part = part, stop = stop) {
                    segmentDownloader.download(
                        plan = plan,
                        part = part,
                        shouldContinue = { stop() == Stop.CONTINUE },
                        onProgress = progress,
                    )
                }
            } else {
                val ranged = checkNotNull(request) { "$kind: ne aralık ne parça planı var" }
                downloadWithRetry(kind = kind, part = part, stop = stop) {
                    downloader.download(
                        track = ranged,
                        part = part,
                        shouldContinue = { stop() == Stop.CONTINUE },
                        onProgress = progress,
                        refreshUrl = { refreshUrl(kind) },
                    )
                }
            }

            when (result) {
                is TrackDownload.Done -> {
                    if (kind != TrackKind.AUDIO) {
                        videoDone = result.bytes
                        videoTotal = result.total
                    } else {
                        audioDone = result.bytes
                        audioTotal = result.total
                    }
                    emit()
                }

                is TrackDownload.Stopped -> {
                    val stopNow = stop()
                    // `.part` yalnızca **geçici** hatalarda saklanır (`DownloadFailure.keepsPartial`):
                    // kopan bağlantı, 5xx/429, kullanıcı iptali. Kalıcı bir hata (404, tazelenemeyen
                    // 403, bozuk konteyner, yer yok) yarım dosyayı sürdürmez — yt-dlp de aynı
                    // ayrımı yapıyor (`downloader/http.py:191-197`).
                    val keepParts = result.failure.keepsPartial

                    log("${kind} indirilemedi: ${result.failure} — ${result.detail} (${result.bytes} B)")

                    // **İptal kararı kazanır** (`stop() == CANCEL`): bağlantı kesilirken bloklanmış
                    // okuma `IOException` verir ve sonuç `CANCELLED` değil `NETWORK` görünür.
                    // Eskiden `failure == CANCELLED` şartı aranıyor ve kullanıcı iptali FAILED
                    // oluyordu (kuyruğa dönmezdi).
                    if (stopNow == Stop.CANCEL) {
                        // Kullanıcı iptali: kayıt kuyruğa döner, `.part` korunur (devam edebilir).
                        val queued = record.withState(DownloadState.QUEUED, now()).copy(error = null)
                        library.putTerminal(queued)
                        report(onProgress, queued, DownloadProgress(DownloadState.QUEUED, videoDone + audioDone, -1))
                        return queued
                    }

                    if (stopNow == Stop.REVOKE) {
                        discard(videoPart, audioPart, singlePart)
                        val failed = record.copy(
                            state = DownloadState.FAILED,
                            error = "izin geri alındı: indirme durduruldu (${result.detail})",
                            completedAt = now(),
                        )
                        library.putTerminal(failed)
                        report(onProgress, failed, DownloadProgress(DownloadState.FAILED, videoDone + audioDone, -1))
                        return failed
                    }

                    if (!keepParts && !spec.segmented) discard(videoPart, audioPart, singlePart)
                    // DVR'da `.part` **her zaman** korunur: parça numaraları sabit, yani
                    // yeniden çözülen taze URL aynı dosyayı kaldığı yerden sürdürür.
                    // Silmek saatlerce indirilmiş bir kaydı çöpe atardı.
                    val failed = record.copy(
                        state = DownloadState.FAILED,
                        error = "${result.failure}: ${result.detail}",
                        completedAt = now(),
                    )
                    library.putTerminal(failed)
                    report(onProgress, failed, DownloadProgress(DownloadState.FAILED, videoDone + audioDone, -1))
                    return failed
                }
            }
        }

        // ---- 2) commit: her iz kendi son adına ----------------------------------------
        // Mux **yok** (ADR-0010). İki `.part` sırayla son adına taşınıyor; taşıma atomik ve
        // ikinci bir kopya üretmiyor, yani yer tepe tüketimi = indirilen baytlar.
        val parts = mapOf(TrackKind.VIDEO to videoPart, TrackKind.AUDIO to audioPart, TrackKind.SINGLE to singlePart)
        val tracks = ArrayList<DownloadTrack>(spec.kinds.size)
        for (kind in spec.kinds) {
            val part = parts.getValue(kind)
            val container = spec.containerFor(kind)
            val target = library.staging.trackFile(spec.videoId.value, kind, container)
            val bytes = runCatching { library.staging.commit(part, target) }
                .getOrElse { error ->
                    discard(videoPart, audioPart, singlePart)
                    // Bu turda **zaten taşınmış** izler geri alınır: kayıt `FAILED` + izsiz
                    // kalıyor, referanssız dosya kökte yetim kalırdı (`usedBytes` saymıyordu).
                    tracks.forEach { committed -> runCatching { File(library.root, committed.path).delete() } }
                    tracks.clear()
                    log("commit başarısız ($kind): ${DownloadErrors.describe(error)}")
                    return fail(library, record, onProgress, "iz kaydedilemedi: ${DownloadErrors.describe(error)}")
                }
            tracks += DownloadTrack(
                role = kind,
                container = container,
                path = target.name,
                bytes = bytes,
            )
        }

        // İz demeti bitti: `READY`. `bytes` **toplamıdır** — tek dosya varsayımı yok.
        val total = tracks.sumOf { it.bytes }
        val terminal = record.copy(
            state = DownloadState.READY,
            tracks = tracks,
            bytes = total,
            completedAt = now(),
            error = null,
        )
        log(
            "indirme tamam: ${tracks.joinToString(" + ") { "${it.path} ${it.bytes} B" }} " +
                "(toplam $total B, ${tracks.size} iz)",
        )

        library.putTerminal(terminal)
        report(onProgress, terminal, DownloadProgress(terminal.state, terminal.bytes, terminal.bytes))
        return terminal
    }

    /**
     * `.part` adının **kaynak anahtarı**: bayt aralıklı izde itag (kalite), DVR'da parça
     * aralığı. Başka kaynağın yarım dosyası hiçbir zaman sürdürülmez.
     */
    private fun sourceKey(spec: DownloadSpec, kind: TrackKind): String {
        val plan = spec.segmentsFor(kind)
        return if (plan != null) "s${plan.first}-${plan.last}" else "i${spec.trackOf(kind).itag}"
    }

    /**
     * DVR: toplam boyut sunucudan öğrenilemiyor (parçalar ayrı kaynak) —
     * `bitrate × süre` tahmini ön kontrole **giriyor**, atlanmıyor.
     */
    private fun estimateProbe(plan: SegmentPlan?): TrackProbe {
        val estimate = plan?.estimatedBytes ?: 0L
        return if (estimate > 0L) TrackProbe.Estimated(estimate) else TrackProbe.Unknown
    }

    /**
     * Boyut sorgusunu geçici hatalarda tekrarlar — aynı [DownloadRetryPolicy].
     *
     * `503` veren bir sunucuda kullanıcının "Yeniden dene"ye basmasını beklemek anlamsız:
     * henüz tek bayt inmemiş, kaybedecek bir şey yok. Tükenirse ölçüm [TrackProbe.Failed]
     * olarak döner ve ön kontrol onu **sınıfıyla** reddeder.
     */
    private fun probeWithRetry(
        downloader: RangeDownloader,
        request: RangeDownloader.TrackRequest,
        stop: () -> Stop,
    ): TrackProbe {
        var attempts = 0
        while (true) {
            attempts++
            val probe = downloader.probeTotal(request)
            val failure = (probe as? TrackProbe.Failed)?.failure ?: return probe
            if (stop() != Stop.CONTINUE) return probe
            when (val decision = DownloadRetryPolicy.decide(failure, attempts)) {
                DownloadRetryPolicy.Decision.GiveUp -> return probe
                is DownloadRetryPolicy.Decision.Retry -> {
                    log(
                        "boyut sorgusu ${request.kind}: geçici hata $failure — " +
                            "${decision.afterMs} ms sonra ${attempts + 1}. deneme",
                    )
                    if (!sleepUnlessStopped(decision.afterMs, stop)) return probe
                }
            }
        }
    }

    /** Tek dosyalık (muxed) akışın boyut sorgusu — geçici hatada aynı bekleme politikası. */
    private fun probeSingleWithRetry(
        downloader: SingleFileDownloader,
        url: String,
        stop: () -> Stop,
    ): TrackProbe {
        var attempts = 0
        while (true) {
            attempts++
            val probe = downloader.probe(url)
            val failure = (probe as? TrackProbe.Failed)?.failure ?: return probe
            if (stop() != Stop.CONTINUE) return probe
            when (val decision = DownloadRetryPolicy.decide(failure, attempts)) {
                DownloadRetryPolicy.Decision.GiveUp -> return probe
                is DownloadRetryPolicy.Decision.Retry -> {
                    log(
                        "boyut sorgusu: geçici hata $failure — " +
                            "${decision.afterMs} ms sonra ${attempts + 1}. deneme",
                    )
                    if (!sleepUnlessStopped(decision.afterMs, stop)) return probe
                }
            }
        }
    }

    /**
     * Bir izi **sınırlı** yeniden denemeyle indirir ([DownloadRetryPolicy]).
     *
     * Devam konumu dosya boyutu olduğu için "aynı `.part` ile tekrar çağır" upstream'in
     * "blok konumunu koruyan retry"ının birebir karşılığı: kopan bağlantıdan sonraki ilk
     * istek `Range: bytes=<diskteki>-(...)` olur.
     *
     * Durdurma kararı (`CANCEL`/`REVOKE`) her şeyden önce sorulur: yeniden denemek izni
     * geri alınmış bir indirmeyi sürdürmek, yani kapıyı atlamak olurdu (ADR-0001).
     */
    private fun downloadWithRetry(
        kind: TrackKind,
        part: File,
        stop: () -> Stop,
        attempt: () -> TrackDownload,
    ): TrackDownload {
        var attempts = 0
        while (true) {
            attempts++
            val result = attempt()
            if (result !is TrackDownload.Stopped) return result
            if (stop() != Stop.CONTINUE) return result

            if (DownloadRetryPolicy.isTransient(result.failure) &&
                attempts >= DownloadRetryPolicy.MAX_ATTEMPTS
            ) {
                log("$kind: ${attempts} deneme tükendi (${result.failure}) — vazgeçiliyor")
                return result
            }

            when (val decision = DownloadRetryPolicy.decide(result.failure, attempts)) {
                DownloadRetryPolicy.Decision.GiveUp -> return result
                is DownloadRetryPolicy.Decision.Retry -> {
                    log(
                        "$kind: geçici hata ${result.failure} (${result.detail}) — " +
                            "${decision.afterMs} ms sonra ${attempts + 1}. deneme, " +
                            "${part.length()} B diskte",
                    )
                    if (!sleepUnlessStopped(decision.afterMs, stop)) return result
                }
            }
        }
    }

    /**
     * Beklemeyi dilimleyerek uyur ve her dilimde durdurma kararını sorar.
     *
     * 3 saniyelik bir backoff, "iptal" düğmesini 3 saniye sağır bırakmamalı.
     *
     * @return `false` = bekleme sırasında durdurma kararı geldi.
     */
    private fun sleepUnlessStopped(ms: Long, stop: () -> Stop): Boolean {
        var left = ms
        while (left > 0L) {
            if (stop() != Stop.CONTINUE) return false
            val slice = minOf(BACKOFF_SLICE_MS, left)
            sleep(slice)
            left -= slice
        }
        return stop() == Stop.CONTINUE
    }

    private fun fail(
        library: LocalLibrary,
        record: DownloadRecord,
        onProgress: (DownloadProgress) -> Unit,
        reason: String,
    ): DownloadRecord {
        val failed = record.copy(state = DownloadState.FAILED, error = reason, completedAt = now())
        library.putTerminal(failed)
        report(onProgress, failed, DownloadProgress(DownloadState.FAILED, 0, -1))
        return failed
    }

    private fun discard(vararg files: File) {
        files.forEach {
            runCatching { if (it.isFile) it.delete() }
            // DVR devam dosyası (`<part>.segs`) `.part` ile birlikte gider: tek başına
            // kalırsa bir sonraki denemeyi yanlış ofsetten başlatırdı.
            runCatching {
                File(it.parentFile, it.name + SegmentDownloader.SIDECAR_SUFFIX)
                    .takeIf { sidecar -> sidecar.isFile }
                    ?.delete()
            }
        }
    }

    private fun report(
        onProgress: (DownloadProgress) -> Unit,
        record: DownloadRecord,
        progress: DownloadProgress,
    ) {
        runCatching { onProgress(progress.copy(state = record.state)) }
    }

    /**
     * Yeniden deneme **aynı** `.part`'ları kullanır: `attempt` önceki kayıttan devralınır,
     * böylece ağ hatasından sonra kaldığı yerden devam edilir (yeni bir deneme numarası
     * vermek, indirilmiş 200 MB'ı çöpe atmak olurdu).
     */
    private fun nextAttempt(videoId: VideoId): Int = library.get(videoId)?.attempt ?: 1

    private fun existingCreatedAt(videoId: VideoId): Long? =
        library.get(videoId)?.createdAt

    companion object {
        /** Backoff dilimi: iptal en fazla bu kadar bekler. */
        private const val BACKOFF_SLICE_MS: Long = 200L

        /**
         * Uygulama geneli indirme üst sınırı. Araştırma §4.2: 32 GB cihazda ~5 GB
         * (≈16 video @300 MB) + pay. Ebeveyn modunda 1–10 GB arası ayarlanabilir olacak;
         * v1'de sabit.
         */
        const val DEFAULT_MAX_BYTES: Long = 5L * 1024 * 1024 * 1024
    }
}
