package dev.eytb.download

import dev.eytb.policy.VideoId
import java.io.File

/**
 * Mux isteği: iki dosya → bir dosya. `Transformer`'a Android tarafında bağlanır.
 *
 * Arayüz olmasının sebebi test: pipeline'ın "mux başarısız olursa çifti sakla" B planı,
 * cihaz olmadan, sahte bir muxer ile kanıtlanabiliyor.
 */
data class MuxRequest(
    val video: File,
    val audio: File,
    /**
     * Çıktı **`.tmp/` içinde** bir `.part`'tır. `Transformer` tamamlandığında dosyayı
     * kapatır/finalize eder; sonra [StagingArea.commit] onu son adına taşır.
     */
    val output: File,
    /** `EditedMediaItem.setDurationUs` için; `sidx` varken de muxer'ın `mvhd`'sini garanti eder. */
    val durationUs: Long,
    val onProgress: (Float?) -> Unit = {},
)

sealed interface MuxOutcome {

    /**
     * @param facts `ExportResult`'tan gelen insan okur kanıt: `video=2 audio=2` (2=transmux,
     *   1=transcode — Media3 `CONVERSION_PROCESS_*` sabitleri). Kayda yazılır.
     */
    data class Muxed(val elapsedMs: Long, val facts: String) : MuxOutcome

    data class Failed(val reason: String) : MuxOutcome
}

fun interface TrackMuxer {
    fun mux(request: MuxRequest): MuxOutcome
}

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
 * İndirme hattı: iki izi indir → mux → atomik commit → kayıt.
 *
 * ## Sıra ve iptal
 *
 * Tek iş parçacığı, tek video. Ses ve video **sırayla** iner: paralel indirme iki kat
 * bağlantı ve iki kat iptal yüzeyi demek, kazanç ise son iki dakikada ~%30; 300 MB'lık bir
 * indirmede fark yaratmıyor (araştırma §"eytb için öneri": "iki `.part` dosyası sırayla
 * (veya iki paralel akışla)").
 *
 * ## Üç aşamalı akış (parite planı P4)
 *
 * 1. **Ön kontrol** ([DownloadPreflight]): ilk bayttan önce iki izin toplam boyutu `0-0`
 *    aralık sorgusuyla öğrenilir ve boş alan/üst sınır karşılaştırılır. Sığmıyorsa hiç
 *    bayt inmez — eskiden 300 MB indirilip sonra "yer yok" deniyordu.
 * 2. **İndirme** ([DownloadRetryPolicy]): geçici hatalar (`NETWORK`, `5xx/429`) 3 denemeye
 *    kadar, artan beklemeyle ve **aynı `.part`** üzerinden tekrarlanır; kalıcı hatalar ve
 *    durdurma kararları (`CANCEL`/`REVOKE`) asla tekrarlanmaz.
 * 3. **Mux öncesi yeniden kontrol**: indirme sürerken disk dolmuş olabilir; mux tepe
 *    tüketimi (2×) bir kez daha sorulur.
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
 * `Context` yok, `Log` yok: tamamı JVM testinde çalışır. `Transformer` [TrackMuxer] olarak
 * enjekte edilir; `Context`'e ihtiyaç duyan tek yer orası.
 */
class DownloadPipeline(
    private val http: RangeHttp,
    private val muxer: TrackMuxer,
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
            muxPath = null,
            attempt = attempt,
            createdAt = existingCreatedAt(spec.videoId) ?: now(),
            completedAt = 0,
            error = null,
            conversion = null,
        )
        library.put(record)
        report(onProgress, record, DownloadProgress(DownloadState.QUEUED, 0, -1))

        val videoPart = library.staging.part(spec.videoId.value, TrackKind.VIDEO, attempt)
        val audioPart = library.staging.part(spec.videoId.value, TrackKind.AUDIO, attempt)

        val downloader = RangeDownloader(
            http = http,
            chunkBytes = chunkBytes,
            freeBytes = freeBytes,
            log = log,
        )

        // DVR (ticket 43): bayt aralığı yok, numaralı parçalar var. İki indirici **yan yana**
        // duruyor; hangisinin çalışacağını `spec` söylüyor (plan varsa parça yolu).
        val segmentDownloader = SegmentDownloader(http = http, freeBytes = freeBytes, log = log)

        val videoPlan = spec.segmentsFor(TrackKind.VIDEO)
        val audioPlan = spec.segmentsFor(TrackKind.AUDIO)
        // `requestFor` yalnız bayt aralıklı parçalarda çağrılır: DVR'da çağrılsaydı
        // "init aralığı yok" diye patlardı — kapı (ADR-0001) değil, tip sözleşmesi.
        val videoRequest = if (videoPlan == null) spec.requestFor(TrackKind.VIDEO) else null
        val audioRequest = if (audioPlan == null) spec.requestFor(TrackKind.AUDIO) else null

        // ---- 0) ön kontrol: ilk bayttan **önce** --------------------------------------
        // İki `0-0` aralık sorgusu (gövde 1 bayt): toplam boyut `Content-Range`'tan gelir.
        // Sığmıyorsa/ölçülemiyorsa tek bayt inmez; satır FAILED + Türkçe gerekçe olur ve
        // **önceki denemenin `.part`'ları silinmez** (yer açılınca kaldığı yerden sürsün).
        val videoProbe = videoRequest?.let { probeWithRetry(downloader, it, stop) }
            ?: estimateProbe(videoPlan)
        val audioProbe = audioRequest?.let { probeWithRetry(downloader, it, stop) }
            ?: estimateProbe(audioPlan)
        val freeNow = freeBytes()
        val usedNow = library.usedBytes()
        when (val verdict = DownloadPreflight.decide(videoProbe, audioProbe, freeNow, usedNow, maxBytes)) {
            is DownloadPreflight.Verdict.Refused -> {
                val failed = record.withState(DownloadState.FAILED, now()).copy(error = verdict.error)
                library.put(failed)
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

        for (kind in listOf(TrackKind.VIDEO, TrackKind.AUDIO)) {
            val part = if (kind == TrackKind.VIDEO) videoPart else audioPart
            val request = if (kind == TrackKind.VIDEO) videoRequest else audioRequest
            val plan = if (kind == TrackKind.VIDEO) videoPlan else audioPlan

            val progress: (Long, Long) -> Unit = { written, total ->
                if (kind == TrackKind.VIDEO) {
                    videoDone = written
                    if (total > 0) videoTotal = total
                } else {
                    audioDone = written
                    if (total > 0) audioTotal = total
                }
                emit()
            }

            val result = if (plan != null) {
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
                        refreshUrl = { refreshUrl(kind) ?: ranged.url },
                    )
                }
            }

            when (result) {
                is TrackDownload.Done -> {
                    if (kind == TrackKind.VIDEO) {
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

                    if (result.failure == DownloadFailure.CANCELLED && stopNow == Stop.CANCEL) {
                        // Kullanıcı iptali: kayıt kuyruğa döner, `.part` korunur (devam edebilir).
                        val queued = record.withState(DownloadState.QUEUED, now()).copy(error = null)
                        library.put(queued)
                        report(onProgress, queued, DownloadProgress(DownloadState.QUEUED, videoDone + audioDone, -1))
                        return queued
                    }

                    if (stopNow == Stop.REVOKE) {
                        discard(videoPart, audioPart)
                        val failed = record.copy(
                            state = DownloadState.FAILED,
                            error = "izin geri alındı: indirme durduruldu (${result.detail})",
                            completedAt = now(),
                        )
                        library.put(failed)
                        report(onProgress, failed, DownloadProgress(DownloadState.FAILED, videoDone + audioDone, -1))
                        return failed
                    }

                    if (!keepParts && !spec.segmented) discard(videoPart, audioPart)
                    // DVR'da `.part` **her zaman** korunur: parça numaraları sabit, yani
                    // yeniden çözülen taze URL aynı dosyayı kaldığı yerden sürdürür.
                    // Silmek saatlerce indirilmiş bir kaydı çöpe atardı.
                    val failed = record.copy(
                        state = DownloadState.FAILED,
                        error = "${result.failure}: ${result.detail}",
                        completedAt = now(),
                    )
                    library.put(failed)
                    report(onProgress, failed, DownloadProgress(DownloadState.FAILED, videoDone + audioDone, -1))
                    return failed
                }
            }
        }

        // ---- 2) yer kontrolü (mux tepe tüketimi 2×) ------------------------------------
        // Ön kontrol ilk bayttan önce sordu; bu ikinci soru **indirme sürerken** disk
        // dolmuş olabilir (başka bir uygulama, başka bir indirme). Reddedilirse `.part`'lar
        // **korunur**: yer açıldıktan sonra "Yeniden dene" iki tam dosyayı 416 doğrulamasıyla
        // geçip doğrudan mux'a gider — 600 MB'ı yeniden indirmez.
        val required = DownloadBudget.required(videoTotal, audioTotal)
        if (required == null || !library.hasRoomFor(required, freeBytes(), maxBytes)) {
            val failed = record.copy(
                state = DownloadState.FAILED,
                error = "yer yok: mux için gereken ~${required ?: -1} B, boş ${freeBytes()} B, " +
                    "kullanım ${library.usedBytes()} B / $maxBytes B — yer açıp yeniden dene",
                completedAt = now(),
            )
            library.put(failed)
            log("mux öncesi yer kontrolü: reddedildi — ${failed.error}")
            report(onProgress, failed, DownloadProgress(DownloadState.FAILED, videoDone + audioDone, -1))
            return failed
        }

        // ---- 3) mux -------------------------------------------------------------------
        record = record.withState(DownloadState.MUXING, now())
        library.put(record)
        emit()

        val muxPart = library.staging.muxPart(spec.videoId.value, attempt)
        if (muxPart.exists()) muxPart.delete()

        val outcome = runCatching {
            muxer.mux(
                MuxRequest(
                    video = videoPart,
                    audio = audioPart,
                    output = muxPart,
                    durationUs = spec.durationSeconds * 1_000_000L,
                    onProgress = { fraction ->
                        report(
                            onProgress,
                            record,
                            DownloadProgress(
                                state = DownloadState.MUXING,
                                bytesDone = (fraction ?: 0f).times(100).toLong(),
                                bytesTotal = if (fraction != null) 100 else -1,
                            ),
                        )
                    },
                ),
            )
        }.getOrElse { MuxOutcome.Failed("${it.javaClass.simpleName}: ${it.message}") }

        val terminal = when (outcome) {
            is MuxOutcome.Muxed -> {
                // Tek dosya yolu: `.part` → `<id>.mp4`, atomik.
                val finalFile = library.staging.final(spec.videoId.value)
                val bytes = runCatching { library.staging.commit(muxPart, finalFile) }
                    .getOrElse { error ->
                        discard(videoPart, audioPart, muxPart)
                        log("commit başarısız: ${error.message}")
                        return fail(library, record, onProgress, "mux çıktısı taşınamadı: ${error.message}")
                    }
                discard(videoPart, audioPart)
                log(
                    "mux tamam: ${finalFile.name} ${bytes} B, " +
                        "${outcome.elapsedMs} ms, ${outcome.facts}",
                )
                record.copy(
                    state = DownloadState.READY,
                    muxPath = MuxPath.MUXED,
                    bytes = bytes,
                    completedAt = now(),
                    error = null,
                    conversion = outcome.facts,
                )
            }

            is MuxOutcome.Failed -> {
                // B planı (araştırma §1.3): iki dosya ayrı saklanır, oynatıcı
                // `MergingMediaSource` ile birleştirir. Sıfır CPU, sıfır ikinci aşama.
                log("mux başarısız, çift olarak saklanıyor: ${outcome.reason}")
                if (muxPart.exists()) muxPart.delete()
                val bytes = runCatching {
                    library.staging.commit(videoPart, library.staging.pair(spec.videoId.value, TrackKind.VIDEO)) +
                        library.staging.commit(audioPart, library.staging.pair(spec.videoId.value, TrackKind.AUDIO))
                }.getOrElse { error ->
                    return fail(library, record, onProgress, "çift kaydedilemedi: ${error.message}")
                }
                record.copy(
                    state = DownloadState.PAIRED,
                    muxPath = MuxPath.PAIRED,
                    bytes = bytes,
                    completedAt = now(),
                    error = "mux başarısız (çift olarak saklandı): ${outcome.reason}",
                    conversion = "fallback: ${outcome.reason}",
                )
            }
        }

        library.put(terminal)
        report(onProgress, terminal, DownloadProgress(terminal.state, terminal.bytes, terminal.bytes))
        return terminal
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
        library.put(failed)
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
