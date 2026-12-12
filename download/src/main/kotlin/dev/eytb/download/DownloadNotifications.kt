package dev.eytb.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * İndirme bildirimi — ilerlemenin görünür olduğu tek yer (ticket 09: "İndirme arka planda
 * sürer ve bildirimde görünür").
 *
 * Kararlar (araştırma §3.3):
 * - **Düşük önem** (`IMPORTANCE_LOW`): ses çıkarmaz, titreşmez — indirme bir olay değil.
 * - **`setOngoing(true)` + `setOnlyAlertOnce(true)`**: her yüzde güncellemesi kullanıcıyı
 *   rahatsız etmez.
 * - **İptal aksiyonu `PendingIntent.getService`** ile: ayrı, dışa açık bir
 *   `BroadcastReceiver` yüzeyi yok. Dışa açılan her yüzey ADR-0001'in kapatmak zorunda
 *   olduğu bir yoldur.
 * - `POST_NOTIFICATIONS` (API 33+) verilmezse FGS çalışır ama bildirim görünmez; izin
 *   isteği `:app`'in işi (`MainActivity` zaten istiyor).
 */
internal class DownloadNotifications(private val context: Context) {

    private val manager: NotificationManager? =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "İndirmeler",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Video indirme durumu"
            setShowBadge(false)
        }
        manager?.createNotificationChannel(channel)
    }

    /**
     * İndirme/mux ilerlemesi. `progress = null` → belirsiz çubuk (toplam boyut henüz
     * bilinmiyor: `Content-Range` gelmedi).
     */
    fun progress(title: String, state: DownloadState, progress: DownloadProgress?): Notification {
        val builder = baseBuilder(stateText(state))
            .setContentTitle(title)

        val fraction = progress?.fraction
        if (fraction != null) {
            builder.setProgress(100, (fraction * 100).toInt(), false)
            builder.setSubText("%${(fraction * 100).toInt()} · ${humanBytes(progress.bytesDone)} / ${humanBytes(progress.bytesTotal)}")
        } else {
            builder.setProgress(100, 0, true)
        }

        if (state == DownloadState.MUXING) {
            builder.setContentText("birleştiriliyor…")
        }

        return builder.build()
    }

    /** Bitiş: iptal aksiyonu kalkar, dokunma kaydı açar (eylem yalnızca `:app`'te bağlanabilir). */
    fun terminal(record: DownloadRecord): Notification {
        val text = when (record.state) {
            DownloadState.READY -> "indirildi · ${humanBytes(record.bytes)}"
            DownloadState.PAIRED -> "indirildi (ayrı dosyalar) · ${humanBytes(record.bytes)}"
            DownloadState.FAILED -> "indirilemedi: ${record.error ?: "bilinmeyen hata"}"
            else -> stateText(record.state)
        }
        return baseBuilder(text)
            .setContentTitle(record.title.ifBlank { record.videoId.value })
            .setProgress(0, 0, false)
            .setOngoing(false)
            .build()
    }

    private fun baseBuilder(text: String): Notification.Builder {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }

        return builder
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(
                        context,
                        android.R.drawable.stat_sys_download,
                    ),
                    "İptal",
                    PendingIntent.getService(
                        context,
                        REQUEST_CANCEL,
                        Intent(context, DownloadService::class.java).setAction(DownloadService.ACTION_CANCEL),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                ).build(),
            )
    }

    /** Kayıt üretilemeyen (kimliği bile çözülememiş) başarısızlık: yalnızca bildirim. */
    fun error(title: String, message: String): Notification = baseBuilder(message)
        .setContentTitle(title)
        .setProgress(0, 0, false)
        .setOngoing(false)
        .build()

    private fun stateText(state: DownloadState): String = when (state) {
        DownloadState.QUEUED -> "sırada"
        DownloadState.DOWNLOADING -> "indiriliyor"
        DownloadState.MUXING -> "birleştiriliyor"
        DownloadState.READY, DownloadState.PAIRED -> "indirildi"
        DownloadState.FAILED -> "başarısız"
    }

    private fun humanBytes(bytes: Long): String = when {
        bytes < 0 -> "?"
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> "${bytes / (1024 * 1024)} MB"
    }

    companion object {
        const val CHANNEL_ID = "eytb_indirmeler"
        const val NOTIFICATION_ID = 0x0D1
        private const val REQUEST_CANCEL = 0x0D2
    }
}
