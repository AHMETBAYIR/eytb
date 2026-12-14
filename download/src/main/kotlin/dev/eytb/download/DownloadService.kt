package dev.eytb.download

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.Log
import dev.eytb.policy.VideoId
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean

/**
 * İndirmenin tek sahibi: **foreground service**, `dataSync`.
 *
 * ## Neden `dataSync` (ve neden `mediaProcessing` değil)
 *
 * Araştırma §3.4: `dataSync` dokümanı açıkça "Local file processing" ve "Import or export
 * operations" diyor; mux ikisinin de kapsamında. `mediaProcessing` (API 35+) semantik olarak
 * daha doğru ve ayrı 6 saat bütçesi veriyor, ama çalışırken FGS tipi değiştirmek
 * (`dataSync` → `mediaProcessing`, ara `startForeground` çağrısı) cihazda **doğrulanmadı** ve
 * tek tip / tek bütçe / tip değiştirmeme daha az risk taşıyor. v1: tek servis, tek tip,
 * indirme **ve** mux aynı canlı serviste — arada boşluk yok, dolayısıyla arka planda ikinci
 * bir FGS başlatma yasağına (API 31+) yakalanma riski de yok.
 *
 * ## Süre bütçesi (`onTimeout`, targetSdk 36)
 *
 * `dataSync` için 24 saatlik pencerede **toplam 6 saat**, tip başına ayrı sayaç. Süre dolunca
 * sistem [onTimeout] çağırır ve servis birkaç saniye içinde `stopSelf()` etmezse
 * `RemoteServiceException: "A foreground service of type … did not stop within its timeout"`
 * fırlar. Burada: bayrak kaldırılır, durum kalıcılaştırılır (`QUEUED` — yeniden
 * başlatılabilir), `stopSelf`. Sayaç, kullanıcı uygulamayı öne getirdiğinde sıfırlanır; 20
 * dakikalık bir indirme 6 saatin yanına yaklaşmaz, bu yol yalnızca patolojik kuyruklar için.
 *
 * ## `RECEIVE_BOOT_COMPLETED` yok
 *
 * Android 15+: `dataSync` FGS'i boot alıcısından **başlatılamaz**. Bu yüzden indirmeler boot'ta
 * otomatik devam etmez; uygulama açıldığında [LocalLibrary.recover] süreç ölümünden kalan
 * satırları `FAILED` + "kesintiye uğradı" hâline getirir ("Yeniden dene" ile kaldığı yerden
 * sürer) ve `.part` dosyalarını ya korur ya süpürür. Geçici ağ hataları ise burada değil
 * `DownloadPipeline` içinde [DownloadRetryPolicy] ile 3 denemeye kadar emilir.
 *
 * ## Fail-closed başlangıç
 *
 * [DownloadRuntime] kurulmamışsa servis indirmeyi **başlatmaz**. Ve çözümleme her zaman
 * `GatedContentSource.streams` üzerinden yapılır: allowlist dışı bir video için
 * `ContentDenied` fırlar, satır `FAILED` olur, tek bayt inmez (ticket 09 son kriteri).
 */
class DownloadService : Service() {

    private val notifications by lazy { DownloadNotifications(this) }

    /** İşçi: indirme I/O'sı. Tek thread — aynı anda iki indirme yok. */
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "eytb-download").apply { isDaemon = true }
    }

    /** Durum postalaması ve bildirim güncellemesi için; `Transformer`'ın looper'ı ayrı. */
    private val main = Handler(Looper.getMainLooper())

    private var job: Future<*>? = null
    private val cancelRequested = AtomicBoolean(false)

    /**
     * İstek sırası ([DownloadQueue]): tek işçi, sıralı başlama.
     *
     * Eskiden ikinci istek **yok sayılıyordu** (`Log.i … yok sayıldı`): kullanıcı iki video
     * seçtiğinde ikincisi sessizce kaybolurdu. Şimdi sıraya giriyor ve birincisi bitince
     * başlıyor.
     */
    private val queue = DownloadQueue()

    /** `startForeground` sayacı: yalnız **durum geçişinde** ön plana geçilir. */
    private val foreground = ForegroundTransitions()

    /** Sıradaki işin **yakalanmış** bağımlılığı: profil değişse bile iş isteyene yazılır. */
    private val pendingDeps = HashMap<String, DownloadRuntime.Deps>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifications.ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                Log.i(TAG, "iptal istendi")
                cancelRequested.set(true)
                // Sıra da düşer: iptal, süren işi durdurur ve arkadan geleni **başlatmaz**.
                queue.cancel()
                // **Uçuştaki bağlantıyı şimdi kes.** Bayrak (`cancelRequested`) ancak parçalar
                // arasında okunur; bloklanmış bir soket okuması 30 s'ye kadar sürer, yani
                // "iptal ettim" diyen kullanıcı baytların inmeye devam ettiğini görürdü.
                runCatching { DownloadRuntime.depsOrNull()?.http?.disconnect() }
                // Canlı ilerleme satırı hemen düşsün: arayüz "İndiriliyor %42" yazmaya
                // devam ederse iptal **çalışmamış** gibi görünür. Defterdeki durum işçi
                // thread'inde yazılıyor; tahtadaki sayı yalnızca gösterim.
                DownloadRuntime.depsOrNull()?.progress?.clearAll()
                foreground.reset()
                // **Süren iş yoksa servis kapanır.** `ACTION_CANCEL` `startService` ile
                // gönderiliyor; iş yokken yaşayan bildirimsiz bir arka plan servisi
                // bırakmak, "iptal ettim ama servis duruyor" demek olurdu.
                if (job?.let { !it.isDone } != true) {
                    stopForegroundCompat()
                    stopSelf(startId)
                }
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val videoId = intent.getStringExtra(EXTRA_VIDEO_ID)
                if (videoId.isNullOrBlank()) {
                    Log.w(TAG, "video kimliği yok — servis duruyor")
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                // Popup'ta seçilen satır (ticket 33). Bir **kimlik**tir, adres değil:
                // `planWith` onu kapıdan yeniden çözer.
                val optionId = intent.getStringExtra(EXTRA_OPTION_ID)?.takeIf { it.isNotBlank() }
                // Ön plana geçiş **burada değil**, iş gerçekten başlarken ([start]): sıraya
                // giren ikinci istek, süren indirmenin bildirimini `QUEUED` ile ezmemeli.
                cancelRequested.set(false)
                enqueue(VideoId(videoId), optionId)
                return START_NOT_STICKY
            }

            else -> {
                Log.w(TAG, "bilinmeyen eylem: ${intent?.action}")
                stopSelf(startId)
                return START_NOT_STICKY
            }
        }
    }

    /**
     * API 35+ (`targetSdk 36`): FGS zaman bütçesi doldu.
     *
     * Birkaç saniye içinde `stopSelf()` şart, yoksa sistem `RemoteServiceException` fırlatıyor.
     * İlerleme kaybolsun istemiyoruz: bayrak kaldırılır, işçi iptal edilir, satır `QUEUED`
     * olarak kalır (`.part` dosyaları duruyor, yeniden başlatınca kaldığı yerden sürer).
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "FGS zaman aşımı (startId=$startId, type=$fgsType): indirme durduruluyor, kuyruğa alınıyor")
        cancelRequested.set(true)
        job?.cancel(true)
        stopSelf(startId)
    }

    override fun onDestroy() {
        cancelRequested.set(true)
        job?.cancel(true)
        queue.clear()
        pendingDeps.clear()
        foreground.reset()
        worker.shutdownNow()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ iş

    /**
     * `--download-archive` karşılığı (yt-dlp `YoutubeDL.py:1657` `in_download_archive`,
     * kimlik üretimi `utils/_utils.py:5276` `make_archive_id`): yt-dlp her videoyu
     * `"<extractor> <id>"` satırıyla bir metin dosyasına yazıp **indirmeden önce** sorar.
     * Bizim defterimiz (`.kitap.tsv`) aynı işi yapıyor ama daha fazlasını taşıyor:
     * `channel_id` (iptal için şart), durum ve dönüşüm kanıtı. Buradaki kontrol,
     * yt-dlp'nin arşiv kontrolüyle aynı yerde duruyor: **çözümlemeden (ağdan) önce**.
     */
    private fun enqueue(
        video: VideoId,
        optionId: String? = null,
    ) {
        // **Bağımlılık burada yakalanıyor** (ticket 27): indirme sürerken profil değişirse
        // `DownloadRuntime` yeni profilin kütüphanesini/kapısını gösterir. Yakalanan `Deps`
        // işin kimliğini sabitliyor: kayıt, indirmeyi **isteyen** profilin defterine yazılır.
        val deps = DownloadRuntime.depsOrNull()
        if (deps == null) {
            failFast(video, "indirme altyapısı kurulmadı (DownloadRuntime yok)")
            return
        }

        // Aynı anda tek iş: süren bir indirme **yeniden başlatılmaz**. İkinci istek artık
        // yok sayılmıyor, **sıraya giriyor** ([DownloadQueue.submit]); kaybolmuyor.
        val existing = deps.library.get(video)
        if (existing?.state?.isTerminal == true) {
            Log.i(TAG, "${video.value} zaten indirilmiş, yeniden indirilmiyor")
            postTerminal(existing)
            return
        }

        val request = DownloadJob(video, optionId)
        when (val decision = queue.submit(request)) {
            SubmitResult.Started -> {
                Log.i(TAG, "indirme başladı: ${video.value}")
                start(deps, request)
            }

            is SubmitResult.Queued -> {
                Log.i(TAG, "sıraya alındı (${decision.position}): ${video.value}")
                // Kalıcı satır **varsa** `QUEUED` yazılır. Yoksa satır yazılmıyor: `channelId`
                // ancak kapıdan çözüldükten sonra bilinir ve uydurma bir sahip yazmak
                // "sahibi bilinmeyen indirme" üretirdi (ADR-0001).
                if (existing != null && existing.state != DownloadState.QUEUED) {
                    runCatching {
                        deps.library.putTerminal(
                            existing.copy(state = DownloadState.QUEUED, error = null, completedAt = 0),
                        )
                    }
                }
                deps.progress.update(video, DownloadProgress(DownloadState.QUEUED, 0, -1))
                notifyQueued(video, decision.position)
            }

            SubmitResult.AlreadyRunning, SubmitResult.AlreadyWaiting -> Log.i(
                TAG,
                "${video.value} isteği yinelenmiş — yeni hat açılmadı",
            )
        }
    }

    /**
     * Sıradaki işi **başlatır**: ön plana geçiş ve işçi tek yerden kalkar.
     */
    private fun start(deps: DownloadRuntime.Deps, request: DownloadJob) {
        pendingDeps[request.video.value] = deps
        // Yeni iş = yeni geçiş: `reset` olmasaydı, aynı durumda başlayan ikinci indirme
        // ön plana hiç geçmez ve sistem servisi öldürürdü.
        foreground.reset()
        postProgress(request.video.value, DownloadProgress(DownloadState.QUEUED, 0, -1))
        job = worker.submit { runOne(deps, request.video, request.optionId) }
    }

    /**
     * İş bitti: sıradaki **varsa o başlar**, yoksa servis kapanır.
     *
     * Her terminal yol (başarı, hata, iptal, izin geri alınması) buradan geçer; aksi hâlde
     * bir yol sırayı unutur ve bekleyen indirme hiç başlamazdı.
     */
    private fun advanceQueue() {
        val next = queue.finished()
        if (next == null) {
            foreground.reset()
            pendingDeps.clear()
            stopForegroundCompat()
            stopSelf()
            return
        }

        val deps = pendingDeps.remove(next.video.value) ?: DownloadRuntime.depsOrNull()
        if (deps == null) {
            Log.w(TAG, "sıradaki iş için bağımlılık yok — sıra durduruldu")
            queue.clear()
            stopForegroundCompat()
            stopSelf()
            return
        }

        Log.i(TAG, "sıradaki indirme başlıyor: ${next.video.value}")
        cancelRequested.set(false)
        start(deps, next)
    }

    private fun runOne(
        deps: DownloadRuntime.Deps,
        video: VideoId,
        optionId: String? = null,
    ) {
        // 1) Çözümleme **kapıdan**: allowlist dışı video burada ret alır, tek bayt inmez.
        val spec = try {
            DownloadRuntime.planWith(deps, video, optionId)
        } catch (e: Exception) {
            Log.w(TAG, "çözümleme reddedildi: ${e.javaClass.simpleName}: ${e.message}")
            failFast(video, "${e.javaClass.simpleName}: ${e.message}", deps)
            return
        }

        // **Seçenek kimliği kapıdan yeniden çözüldü** (ticket 33): kanıt satırı. Kimlik
        // popup'tan geldi, `GatedContentSource.streams(video, optionId)` kararı yeniden verdi
        // ve demet buradan kuruldu — liste hiçbir zaman bir izin belgesi olmadı.
        Log.i(
            TAG,
            "seçenek ${optionId ?: "(yok)"} kapıdan çözüldü: izler=${spec.kinds} " +
                "kalite=${spec.quality} video=${spec.video.height}p/itag=${spec.video.itag} " +
                "ses=itag=${spec.audio.itag} iz sayısı=${spec.kinds.size}",
        )

        val library = deps.library

        val pipeline = DownloadPipeline(
            http = deps.http,
            library = library,
            freeBytes = deps.freeBytes,
            maxBytes = deps.maxBytes,
            log = { message -> Log.i(TAG, message) },
            refreshUrl = { kind ->
                // URL ömrü bittiğinde (403/410) yeniden çöz: extractor → kapı. Kapı reddederse
                // `ContentDenied` fırlar ve indirme başarısız olur — taze URL üretilmez.
                runCatching {
                    val fresh = DownloadRuntime.planWith(deps, video, optionId)
                    if (kind == TrackKind.VIDEO) fresh.video.url else fresh.audio.url
                }.onFailure { Log.w(TAG, "URL tazeleme reddedildi: ${it.message}") }.getOrNull()
            },
        )

        val record = pipeline.run(
            spec = spec,
            stop = {
                when {
                    cancelRequested.get() -> Stop.CANCEL
                    // Kanal indirme sürerken allowlist'ten çıkarıldıysa dosya `READY` olmaz.
                    // Yalnızca kanal üyeliği: bütçe/saat bitmesi indirmeyi değil **oynatmayı**
                    // reddeder (araştırma, Açık soru 6 önerisi).
                    deps.gate.channelRevoked(spec.channelId) -> Stop.REVOKE
                    else -> Stop.CONTINUE
                }
            },
            onProgress = { progress ->
                // Arayüz için tek yol (ticket 27): satır `%42` ve "kalan MB"yı buradan okuyor.
                deps.progress.update(video, progress)
                postProgress(spec.title, progress)
            },
        )

        // Kayıt bitti (başarı, hata ya da iptal): canlı ilerleme düşer, satır defterdeki
        // durumdan okunur. Silinmezse "İndirildi · %73" gibi çelişkili bir satır kalırdı.
        deps.progress.clear(video)

        Log.i(
            TAG,
            "indirme bitti: ${record.videoId.value} ${record.state} ${record.bytes} B " +
                "(izler: ${record.tracks.size}, seçenek ${record.optionId})",
        )
        postTerminal(record)
    }

    private fun failFast(
        video: VideoId,
        reason: String,
        // **Yakalanan** bağımlılık geçilebiliyor: iş sürerken profil değiştiyse hata satırı
        // indirmeyi **isteyen** profilin defterine yazılmalı, yenisine değil.
        deps: DownloadRuntime.Deps? = DownloadRuntime.depsOrNull(),
    ) {
        val library = deps?.library
        // Başarısız deneme de "bitti": tahtadaki ilerleme düşmezse satır "Hata · %42"
        // gibi iki şeyi birden söylerdi.
        deps?.progress?.clear(video)
        val existing = library?.get(video)

        val record = if (existing != null) {
            val failed = existing.copy(
                state = DownloadState.FAILED,
                error = reason,
                completedAt = System.currentTimeMillis(),
            )
            runCatching { library.put(failed) }
            failed
        } else {
            // Kalıcı satır yok: kaydı olmayan bir video için `channelId` uydurup diske yazmak,
            // "sahibi bilinmeyen indirme" üretmek olurdu (ADR-0001: `channelId` zorunlu).
            // Yalnızca bildirim gösterilir.
            null
        }

        postError(video, reason, record)
    }

    private fun postError(video: VideoId, reason: String, record: DownloadRecord?) {
        main.post {
            runCatching {
                val notification = record?.let { notifications.terminal(it) }
                    ?: notifications.error(video.value, reason)
                notificationManager().notify(DownloadNotifications.NOTIFICATION_ID, notification)
            }
            advanceQueue()
        }
    }

    /**
     * Bildirim `notify` ile tazelenir; ön plana **yalnız durum geçişinde** geçilir.
     *
     * Her ilerlemede `startForeground` çağırmak FGS tipini tekrar tekrar bildirir ve zaman
     * bütçesi muhasebesini tetikler; ilerleme çubuğu için doğru yol aynı kimlikle `notify`
     * (LibreTube `DownloadService.kt:405-418`). Karar [ForegroundTransitions]'ta.
     */
    private fun postProgress(title: String, progress: DownloadProgress) {
        main.post {
            runCatching {
                val notification =
                    notifications.progress(title.ifBlank { "video" }, progress.state, progress)
                if (foreground.shouldEnter(progress.state)) {
                    startForegroundCompat(notification)
                } else {
                    notificationManager().notify(DownloadNotifications.NOTIFICATION_ID, notification)
                }
            }
        }
    }

    /** Sıradaki istek ayrı bildirim kimliğiyle gösterilir: sürenin satırını ezmez. */
    private fun notifyQueued(video: VideoId, position: Int) {
        main.post {
            runCatching {
                notificationManager().notify(
                    DownloadNotifications.NOTIFICATION_ID + position,
                    notifications.progress(video.value, DownloadState.QUEUED, null),
                )
            }
        }
    }

    private fun notificationManager(): NotificationManager =
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun postTerminal(record: DownloadRecord) {
        main.post {
            runCatching {
                notificationManager().notify(
                    DownloadNotifications.NOTIFICATION_ID,
                    notifications.terminal(record),
                )
            }
            advanceQueue()
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_DETACH)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(false)
        }
    }

    private fun startForegroundCompat(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                DownloadNotifications.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(DownloadNotifications.NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val TAG = "EytbDownloadService"

        const val ACTION_START = "dev.eytb.download.action.START"
        const val ACTION_CANCEL = "dev.eytb.download.action.CANCEL"
        const val EXTRA_VIDEO_ID = "dev.eytb.download.extra.VIDEO_ID"

        /** Popup'ta seçilen indirme seçeneğinin **kimliği** (`video-137`, `audio-140`). */
        const val EXTRA_OPTION_ID = "dev.eytb.download.extra.OPTION_ID"

        /**
         * İndirmeyi başlatır. Statik yardımcı: `:app` servis tipini bilmek zorunda değil.
         *
         * API 26+: `startForegroundService`. Çağıran, ön plana geçişi engelleyen bir
         * durumdaysa (ör. arka plandan başlatma yaşağı) `ForegroundServiceStartNotAllowedException`
         * alır — yakalanmalı; eytb bunu yalnızca kullanıcı dokunuşundan başlatır.
         */
        fun start(context: Context, video: VideoId, optionId: String? = null) {
            val intent = Intent(context, DownloadService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_VIDEO_ID, video.value)
            if (optionId != null) intent.putExtra(EXTRA_OPTION_ID, optionId)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun cancel(context: Context) {
            context.startService(
                Intent(context, DownloadService::class.java).setAction(ACTION_CANCEL),
            )
        }
    }
}
