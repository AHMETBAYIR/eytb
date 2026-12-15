package dev.eytb.download

import android.app.Notification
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

/**
 * İndirmenin tek sahibi: **foreground service**, `dataSync`. Karar mantığı Android'siz
 * kalbede: [DownloadCoordinator] (kuyruk, ön plan geçişleri, iptal bayrağı, bildirim yolu
 * orada ve JVM testinde sayarak kanıtlanıyor). Burada yalnız Android kabuğu var.
 *
 * ## Neden `dataSync` (ve neden `mediaProcessing` değil)
 *
 * Araştırma §3.4: `dataSync` dokümanı açıkça "Local file processing" ve "Import or export
 * operations" diyor. `mediaProcessing` (API 35+) semantik olarak daha doğru ve ayrı 6 saat
 * bütçesi veriyor, ama çalışırken FGS tipi değiştirmek cihazda **doğrulanmadı** ve tek tip /
 * tek bütçe daha az risk taşıyor. v1: tek servis, tek tip.
 *
 * ## `startForeground` her başlatmada
 *
 * Servis `startForegroundService()` ile başlatılır (API 26+): her `ACTION_START`'ta erken
 * dönüşlerden **önce** `startForeground()` çağrılmalı, yoksa sistem
 * `ForegroundServiceDidNotStartInTimeException` fırlatır. Karar [DownloadCoordinator]'da;
 * burada yalnız uygulanır ([Ports.enterForeground] → [startForegroundCompat]).
 *
 * ## Süre bütçesi (`onTimeout`, targetSdk 36)
 *
 * `dataSync` için 24 saatlik pencerede **toplam 6 saat**. Süre dolunca sistem [onTimeout]
 * çağırır: bayrak kaldırılır (satır `QUEUED` kalır, `.part` durur), `stopSelf()`.
 *
 * ## `RECEIVE_BOOT_COMPLETED` yok
 *
 * Android 15+: `dataSync` FGS'i boot alıcısından **başlatılamaz**. Uygulama açıldığında
 * [LocalLibrary.recover] süreç ölümünden kalan satırları `FAILED` + "kesintiye uğradı" hâline
 * getirir. Geçici ağ hataları `DownloadPipeline` içinde [DownloadRetryPolicy] ile emilir.
 *
 * ## Fail-closed başlangıç
 *
 * [DownloadRuntime] kurulmamışsa servis indirmeyi **başlatmaz**. Çözümleme her zaman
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

    private lateinit var coordinator: DownloadCoordinator

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifications.ensureChannel()
        coordinator = DownloadCoordinator(ports = ServicePorts(), log = { Log.i(TAG, it) })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        coordinator.onStartCommand(
            action = intent?.action,
            videoId = intent?.getStringExtra(EXTRA_VIDEO_ID),
            optionId = intent?.getStringExtra(EXTRA_OPTION_ID),
        )
        return START_NOT_STICKY
    }

    /**
     * API 35+ (`targetSdk 36`): FGS zaman bütçesi doldu.
     *
     * Birkaç saniye içinde `stopSelf()` şart, yoksa sistem `RemoteServiceException` fırlatıyor.
     * İlerleme kaybı yok: bayrak kaldırılır, işçi iptal edilir, satır `QUEUED` olarak kalır
     * (`.part` dosyaları duruyor, yeniden başlatınca kaldığı yerden sürer).
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "FGS zaman aşımı (startId=$startId, type=$fgsType): indirme durduruluyor, kuyruğa alınıyor")
        coordinator.onTimeout()
    }

    override fun onDestroy() {
        coordinator.onDestroy()
        worker.shutdownNow()
        super.onDestroy()
    }

    /** Android kabuğu: kalbin [DownloadCoordinator.Ports] sözleşmesini platforma çevirir. */
    private inner class ServicePorts : DownloadCoordinator.Ports {
        override fun enterForeground(notification: Any?) {
            startForegroundCompat(notification as Notification)
        }

        override fun exitForeground() = stopForegroundCompat()

        override fun stopService() {
            stopSelf()
        }

        override fun launch(task: () -> Unit): Any = worker.submit(task)

        override fun cancelTask(task: Any?) {
            (task as? Future<*>)?.cancel(true)
        }

        override fun isRunning(task: Any?): Boolean = (task as? Future<*>)?.let { !it.isDone } == true

        override fun onMain(block: () -> Unit) {
            main.post(block)
        }

        override fun progressNotification(title: String, state: DownloadState, progress: DownloadProgress?): Any =
            notifications.progress(title, state, progress)

        override fun terminalNotification(record: DownloadRecord): Any = notifications.terminal(record)

        override fun errorNotification(videoId: String, reason: String): Any =
            notifications.error(videoId, reason)

        override fun notify(id: Int, notification: Any?) {
            notificationManager().notify(id, notification as Notification)
        }

        override fun cancelNotification(id: Int) {
            notificationManager().cancel(id)
        }
    }

    private fun notificationManager() = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_DETACH)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(false)
        }
    }

    private fun startForegroundCompat(notification: Notification) {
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

        const val ACTION_START = DownloadCoordinator.ACTION_START
        const val ACTION_CANCEL = DownloadCoordinator.ACTION_CANCEL
        const val EXTRA_VIDEO_ID = DownloadCoordinator.EXTRA_VIDEO_ID

        /** Popup'ta seçilen indirme seçeneğinin **kimliği** (`video-137`, `audio-140`). */
        const val EXTRA_OPTION_ID = DownloadCoordinator.EXTRA_OPTION_ID

        /**
         * İndirmeyi başlatır. Statik yardımcı: `:app` servis tipini bilmek zorunda değil.
         *
         * API 26+: `startForegroundService`. Çağıran, ön plana geçişi engelleyen bir
         * durumdaysa (ör. arka plandan başlatma yasağı) `ForegroundServiceStartNotAllowedException`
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
