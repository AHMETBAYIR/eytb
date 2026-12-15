package dev.eytb.download

import dev.eytb.policy.LogRef
import dev.eytb.policy.VideoId
import java.util.concurrent.atomic.AtomicBoolean

/**
 * İndirme servisinin **Android'siz kalbi**: başlatma/iptal kararları, kuyruk, ön plan
 * geçişleri, bildirim yolu. [DownloadService] yalnız bir kabuktur — Android'e bakan her
 * şey ([Ports]) arayüzün arkasında, yani "her başlatmada `startForeground`" ve "iptal
 * edilmiş iş kuyruğa dokunmaz" iddiaları cihaz olmadan, sayarak kanıtlanıyor.
 *
 * ## Üç değişmez (denetim P0/P1)
 *
 * 1. **Her `ACTION_START` ön plana geçer** — erken dönüşlerden (boş kimlik, bağımlılık yok,
 *    zaten indirilmiş, sıraya alma) **önce**. Servis `startForegroundService` ile başlatılır;
 *    `startForeground` gelmezse sistem `ForegroundServiceDidNotStartInTimeException` fırlatır.
 * 2. **Kuyruğu yalnız süren işin bitişi ilerletir.** Zaten indirilmiş bir video ya da
 *    çözülemeyen istek kuyruğa ve süren işe dokunmaz; eskiden `advanceQueue()` süren işi
 *    düşürüp `stopSelf()` diyordu.
 * 3. **İptal bayrağı işe aittir** (paylaşılan değil): A iptal edilip B başlatılırsa A'nın
 *    bayrağı B'nin başlangıcıyla sıfırlanmaz; A kuyruğa döner, B tamamlanır.
 */
class DownloadCoordinator(
    private val ports: Ports,
    private val queue: DownloadQueue = DownloadQueue(),
    private val deps: () -> DownloadRuntime.Deps? = { DownloadRuntime.depsOrNull() },
    /** Kapıdan çözümleme (extractor → `GatedContentSource.streams`). */
    private val plan: (DownloadRuntime.Deps, VideoId, String?) -> DownloadSpec = { d, v, o ->
        DownloadRuntime.planWith(d, v, o)
    },
    /** 403/410'da taze adres; `null` = tazeleme yok. */
    private val refresh: (DownloadRuntime.Deps, VideoId, String?, TrackKind) -> String? = { d, v, o, k ->
        runCatching {
            val fresh = DownloadRuntime.planWith(d, v, o)
            // SINGLE (muxed) yolunda taze adres `fresh.video.url`'dir (spec `progressiveUrl`'i
            // `video` track'ine koyar) — `else` dalı AUDIO içindi, video+sessiz doğru.
            if (k == TrackKind.AUDIO) fresh.audio.url else fresh.video.url
        }.getOrNull()
    },
    /** İşin kendisi: işçi thread'inde çağrılır. */
    private val download: (
        deps: DownloadRuntime.Deps,
        spec: DownloadSpec,
        stop: () -> Stop,
        onProgress: (DownloadProgress) -> Unit,
    ) -> DownloadRecord = { d, spec, stop, onProgress ->
        DownloadPipeline(
            http = d.http,
            library = d.library,
            freeBytes = d.freeBytes,
            maxBytes = d.maxBytes,
            refreshUrl = { kind -> refresh(d, spec.videoId, spec.optionId, kind) },
        ).run(spec = spec, stop = stop, onProgress = onProgress)
    },
    /** Kanal allowlist'ten çıktı mı? (indirme sürerken sorulur) */
    private val revoked: (DownloadRuntime.Deps, DownloadSpec) -> Boolean = { d, spec ->
        d.gate.channelRevoked(spec.channelId)
    },
    private val log: (String) -> Unit = {},
    /** Saat — bildirim gaz kelebeği için; testte sahte. */
    private val now: () -> Long = System::currentTimeMillis,
) {

    /** Servisin Android'e bakan yüzeyi; üretimde [DownloadService] dolduruyor. */
    interface Ports {
        /** `startForeground(NOTIFICATION_ID, n, DATA_SYNC)` — ön plana geçişin **tek** yolu. */
        fun enterForeground(notification: Any?)

        /** `stopForeground(DETACH)`. */
        fun exitForeground()

        /** `stopSelf()`. */
        fun stopService()

        /** İşçiyi çalıştırır (`worker.submit`); tanıtıcı [cancelTask]/[isRunning] için. */
        fun launch(task: () -> Unit): Any

        fun cancelTask(task: Any?)

        fun isRunning(task: Any?): Boolean

        /** Ana ileti dizinine postalar (`Handler.post`). */
        fun onMain(block: () -> Unit)

        fun progressNotification(title: String, state: DownloadState, progress: DownloadProgress?): Any?

        fun terminalNotification(record: DownloadRecord): Any?

        fun errorNotification(videoId: String, reason: String): Any?

        fun notify(id: Int, notification: Any?)

        fun cancelNotification(id: Int)
    }

    /** Süren iş ve **kendi** iptal bayrağı. */
    private class Running(val job: DownloadJob, val cancelled: AtomicBoolean = AtomicBoolean(false)) {
        var task: Any? = null
    }

    private var running: Running? = null
    private val foreground = ForegroundTransitions()

    /** Sıradaki işin **yakalanmış** bağımlılığı: profil değişse bile iş isteyene yazılır. */
    private val pendingDeps = HashMap<String, DownloadRuntime.Deps>()

    /** Sıradaki işin "sırada" bildiriminin kimliği — iş başlayınca kaldırılır. */
    private val queuedNotifications = HashMap<String, Int>()

    /** Süren işin son ilerlemesi: yeni bir istek geldiğinde ön plan bildirimini ezmesin. */
    @Volatile
    private var latestTitle: String = ""

    @Volatile
    private var latestProgress: DownloadProgress? = null

    /** Bildirim gaz kelebeği: 32 KB başına bir Binder IPC değil. */
    private val throttle = ProgressThrottle(now)

    fun onStartCommand(action: String?, videoId: String?, optionId: String? = null) {
        when (action) {
            ACTION_CANCEL -> {
                log("iptal istendi")
                // Bayrak **bu işin**: başka bir istek gelip sıfırlayamaz (bkz. sınıf notu 3).
                running?.cancelled?.set(true)
                queue.cancel()
                runCatching { deps()?.http?.disconnect() }
                deps()?.progress?.clearAll()
                queuedNotifications.values.forEach { ports.cancelNotification(it) }
                queuedNotifications.clear()
                pendingDeps.clear()
                foreground.reset()
                if (running == null) {
                    ports.exitForeground()
                    ports.stopService()
                }
            }

            ACTION_START -> {
                // 1) ÖN PLANA GEÇİŞ — her başlatmada, erken dönüşlerden **önce** (değişmez 1).
                enterForegroundNow(videoId)
                val id = videoId
                if (id.isNullOrBlank()) {
                    log("video kimliği yok — iş yok")
                    settle()
                    return
                }
                val option = optionId?.takeIf { it.isNotBlank() }
                enqueue(VideoId(id), option)
            }

            else -> {
                log("bilinmeyen eylem: $action")
                ports.stopService()
            }
        }
    }

    /** FGS zaman bütçesi doldu (API 35+): bayrak kalkar, işçi iptal edilir, servis durur. */
    fun onTimeout() {
        running?.cancelled?.set(true)
        ports.cancelTask(running?.task)
        ports.stopService()
    }

    fun onDestroy() {
        running?.cancelled?.set(true)
        ports.cancelTask(running?.task)
        queue.clear()
        pendingDeps.clear()
        queuedNotifications.clear()
    }

    private fun isIdle(): Boolean = running == null && queue.active() == null && queue.size() == 0

    /**
     * Erken dönüş (iş **açılmadı**): kuyrukta ve süren işte dokunulmaz; boşta değilse
     * servis aynen sürer. Eskiden bu yol `advanceQueue()`'ya düşüp süren işi bitiriyordu.
     */
    private fun settle() {
        if (isIdle()) {
            ports.exitForeground()
            ports.stopService()
        }
    }

    /**
     * `startForeground` **her** `ACTION_START`'ta bir kez. Süren iş varsa onun son bildirimi
     * gösterilir (sıraya giren istek, süren indirmenin bildirimini ezmesin). `QUEUED` geçişi
     * burada tüketilir: işin ilk `postProgress(QUEUED)` yalnız `notify` eder.
     */
    private fun enterForegroundNow(video: String?) {
        val active = running
        val latest = latestProgress
        val notification = if (active != null && latest != null) {
            ports.progressNotification(
                latestTitle.ifBlank { active.job.video.value },
                latest.state,
                latest,
            )
        } else {
            ports.progressNotification(video.orEmpty(), DownloadState.QUEUED, null)
        }
        foreground.shouldEnter(DownloadState.QUEUED)
        ports.enterForeground(notification)
    }

    private fun enqueue(video: VideoId, optionId: String?) {
        val d = deps()
        if (d == null) {
            failFast(video, "indirme altyapısı kurulmadı (DownloadRuntime yok)", null)
            return
        }

        val existing = d.library.get(video)
        if (existing?.state?.isTerminal == true) {
            log("${LogRef.of(video.value)} zaten indirilmiş, yeniden indirilmiyor")
            // Kuyruğa ve süren işe dokunulmaz (değişmez 2). Boştaysa haber verilip kapanılır.
            if (isIdle()) {
                ports.onMain { runCatching { ports.notify(NOTIFICATION_ID, ports.terminalNotification(existing)) } }
                settle()
            }
            return
        }

        val request = DownloadJob(video, optionId)
        when (val decision = queue.submit(request)) {
            SubmitResult.Started -> {
                log("indirme başladı: ${LogRef.of(video.value)}")
                start(d, request)
            }

            is SubmitResult.Queued -> {
                log("sıraya alındı (${decision.position}): ${LogRef.of(video.value)}")
                if (existing != null && existing.state != DownloadState.QUEUED) {
                    runCatching {
                        d.library.putTerminal(
                            existing.copy(state = DownloadState.QUEUED, error = null, completedAt = 0),
                        )
                    }
                }
                d.progress.update(video, DownloadProgress(DownloadState.QUEUED, 0, -1))
                notifyQueued(video, decision.position)
            }

            SubmitResult.AlreadyRunning, SubmitResult.AlreadyWaiting -> log(
                "${LogRef.of(video.value)} isteği yinelenmiş — yeni hat açılmadı",
            )
        }
    }

    private fun start(d: DownloadRuntime.Deps, request: DownloadJob) {
        pendingDeps[request.video.value] = d
        queuedNotifications.remove(request.video.value)?.let { ports.cancelNotification(it) }
        latestTitle = ""
        latestProgress = null
        postProgress(request.video.value, DownloadProgress(DownloadState.QUEUED, 0, -1))
        // Bayrak iş başlamadan **önce** kurulur: işçi `stop()`'u ilk bayttan sorar.
        val run = Running(request)
        running = run
        run.task = ports.launch { runOne(d, request.video, request.optionId, run) }
    }

    /**
     * Süren iş bitti: sıradaki **varsa o başlar**, yoksa servis kapanır.
     *
     * Yalnız **hâlâ süren** iş için çağrılır ([complete]); iptal edilmiş bir işin geç
     * tamamlanması kuyruğa dokunmaz — `finished()` başka bir işi (B) düşürüp `stopSelf()`
     * derdi.
     */
    private fun advanceQueue() {
        val next = queue.finished()
        if (next == null) {
            foreground.reset()
            pendingDeps.clear()
            ports.exitForeground()
            ports.stopService()
            return
        }

        val d = pendingDeps.remove(next.video.value) ?: deps()
        if (d == null) {
            log("sıradaki iş için bağımlılık yok — sıra durduruldu")
            queue.clear()
            queuedNotifications.clear()
            ports.exitForeground()
            ports.stopService()
            return
        }

        log("sıradaki indirme başlıyor: ${LogRef.of(next.video.value)}")
        enterForegroundNow(next.video.value)
        start(d, next)
    }

    private fun runOne(d: DownloadRuntime.Deps, video: VideoId, optionId: String?, run: Running) {
        val spec = try {
            plan(d, video, optionId)
        } catch (e: Exception) {
            // Kapı reddetti (allowlist dışı) ya da çözümleme düştü: tek bayt inmez.
            log("çözümleme reddedildi: ${DownloadErrors.describe(e)}")
            val reason = DownloadErrors.describe(e)
            complete(run, failFast(video, reason, d), reason)
            return
        }

        val record = try {
            download(
                d,
                spec,
                {
                    when {
                        run.cancelled.get() -> Stop.CANCEL
                        // Kanal indirme sürerken allowlist'ten çıkarıldıysa dosya `READY` olmaz.
                        revoked(d, spec) -> Stop.REVOKE
                        else -> Stop.CONTINUE
                    }
                },
                { progress ->
                    d.progress.update(video, progress)
                    postProgress(spec.title, progress)
                },
            )
        } catch (e: Exception) {
            // İşçi istisnayla ölürse kuyruk sonsuza kadar takılırdı ve servis hiç kapanmazdı.
            log("indirme istisna verdi: ${DownloadErrors.describe(e)}")
            val reason = DownloadErrors.describe(e)
            failFast(video, reason, d)
        }

        // Kayıt bitti: canlı ilerleme düşer, satır defterdeki durumdan okunur.
        d.progress.clear(video)
        log("indirme bitti: ${LogRef.of(video.value)} ${record?.state} ${record?.bytes} B")
        complete(run, record, null)
    }

    /**
     * İş bitti. Kuyruğu yalnız **hâlâ süren** iş ilerletir; iptal edilmiş iş (kuyruk
     * `cancel` ile boşaltılmış) dokunmaz.
     */
    private fun complete(run: Running, record: DownloadRecord?, reason: String?) {
        val video = run.job.video
        val stillActive = queue.active()?.video == video
        ports.onMain {
            if (running === run) running = null
            val notification = record?.let { ports.terminalNotification(it) }
                ?: ports.errorNotification(video.value, reason.orEmpty())
            runCatching { ports.notify(NOTIFICATION_ID, notification) }
            if (stillActive) {
                advanceQueue()
            } else if (isIdle()) {
                ports.exitForeground()
                ports.stopService()
            } else {
                log("${LogRef.of(video.value)} iptal edilmişti: kuyruk dokunulmadı")
            }
        }
    }

    /**
     * Kayıt yazılabilirse `FAILED` satırı; yoksa yalnız bildirim. Kuyruğa **dokunmaz**.
     *
     * @return yazılan kayıt; kalıcı satır yoksa `null` (kayıtsız videoya `channelId`
     *   uydurmak "sahibi bilinmeyen indirme" üretirdi — ADR-0001).
     */
    private fun failFast(video: VideoId, reason: String, d: DownloadRuntime.Deps?): DownloadRecord? {
        d?.progress?.clear(video)
        val library = d?.library
        val existing = library?.get(video) ?: return null

        val failed = existing.copy(
            state = DownloadState.FAILED,
            error = reason,
            completedAt = now(),
        )
        runCatching { library.put(failed) }
        return failed
    }

    /**
     * Bildirim `notify` ile tazelenir; ön plana **yalnız durum geçişinde** geçilir
     * ([ForegroundTransitions]). Her 32 KB'da bir `notify` Binder IPC demek: gaz kelebeği
     * ([ProgressThrottle]) en fazla saniyede bir (ya da %1 adımında, 250 ms tabanla) geçirir.
     */
    private fun postProgress(title: String, progress: DownloadProgress) {
        latestTitle = title
        latestProgress = progress
        if (!throttle.shouldNotify(progress)) return
        ports.onMain {
            runCatching {
                val notification =
                    ports.progressNotification(title.ifBlank { "video" }, progress.state, progress)
                // QUEUED bir **ön plan durumu değildir**: `enterForegroundNow` işi başlatırken
                // zaten ön plana geçer. İptal `foreground.reset()` çağırır; ardından gelen
                // QUEUED raporu `startForeground`'u yeniden çağırınca (cihazda ölçüldü) hemen
                // sonra yazılan terminal bildirimini ezip 209'u "sırada + dönen halka + İptal"
                // olarak ONGOING bırakıyordu. QUEUED'da yalnız `notify` ile tazelenir.
                if (progress.state != DownloadState.QUEUED && foreground.shouldEnter(progress.state)) {
                    ports.enterForeground(notification)
                } else {
                    ports.notify(NOTIFICATION_ID, notification)
                }
            }
        }
    }

    /** Sıradaki istek ayrı bildirim kimliğiyle gösterilir: sürenin satırını ezmez. */
    private fun notifyQueued(video: VideoId, position: Int) {
        val id = NOTIFICATION_ID + position
        queuedNotifications[video.value] = id
        ports.onMain {
            runCatching {
                ports.notify(id, ports.progressNotification(video.value, DownloadState.QUEUED, null))
            }
        }
    }

    companion object {
        const val ACTION_START = "dev.eytb.download.action.START"
        const val ACTION_CANCEL = "dev.eytb.download.action.CANCEL"
        const val EXTRA_VIDEO_ID = "dev.eytb.download.extra.VIDEO_ID"
        const val EXTRA_OPTION_ID = "dev.eytb.download.extra.OPTION_ID"

        /** [DownloadNotifications.NOTIFICATION_ID] ile aynı — bildirimler orada kurulur. */
        private const val NOTIFICATION_ID = 0x0D1
    }
}

/**
 * İlerleme bildirimi gaz kelebeği — saf, saat enjekte.
 *
 * `RangeDownloader` her 32 KB'da bir `onProgress` çağırıyor: Wi-Fi'da saniyede yüzlerce
 * `NotificationManager.notify` (her biri ana ileti dizininde Binder IPC). Kural: ilk rapor
 * ve durum değişimi her zaman geçer; diğerleri en az [minIntervalMs] arayla, ya da tam yüzde
 * değiştiğinde en az [floorMs] arayla.
 */
class ProgressThrottle(
    private val now: () -> Long,
    private val minIntervalMs: Long = 1_000L,
    private val floorMs: Long = 250L,
) {
    private var lastState: DownloadState? = null
    private var lastPercent = -1
    private var lastAt = 0L

    @Synchronized
    fun shouldNotify(progress: DownloadProgress): Boolean {
        val percent = progress.fraction?.let { (it * 100).toInt() } ?: -1
        val at = now()
        val stateChanged = progress.state != lastState
        val elapsed = if (lastState == null) Long.MAX_VALUE else at - lastAt
        val pass = stateChanged || elapsed >= minIntervalMs || (percent != lastPercent && elapsed >= floorMs)
        if (pass) {
            lastState = progress.state
            lastPercent = percent
            lastAt = at
        }
        return pass
    }
}
