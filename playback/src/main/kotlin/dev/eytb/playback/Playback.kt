package dev.eytb.playback

import android.content.ComponentName
import android.content.Context
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.ListenableFuture

/**
 * `:app`'in oynatıcıya bakan **tek** yüzeyi.
 *
 * `:app` bir `MediaController` tutar (izin verilen sınır) ama ne bir `MediaSource`
 * ne bir `ExoPlayer` görür: kaynağı servis, kendi içinde kapıdan geçirerek kurar.
 * Bu, ADR-0001'in "tek yol" kuralının mimari karşılığı — denetleyiciye URL
 * enjekte edecek bir kapı yok.
 */
object Playback {

    /**
     * Kaynağı çözmeyi isteyen özel komut. Bir `SessionCommand`'dir, `Player` komutu
     * değil: böylece "hangi video" sorusu taşınabilir ve yanıt ([PlaybackOutcome])
     * `SessionResult` gövdesinde geri dönebilir.
     */
    const val ACTION_PREPARE = "dev.eytb.playback.action.PREPARE_VIDEO"

    /** `String` — hazırlanacak videonun kimliği. URL **değil**. */
    const val EXTRA_VIDEO_ID = "dev.eytb.playback.extra.VIDEO_ID"

    /** `Long` — başlangıç konumu (ms); negatifse servis [ResumeStore]'dan okur. */
    const val EXTRA_START_POSITION_MS = "dev.eytb.playback.extra.START_POSITION_MS"

    /** Bu değer "bellekteki devam konumunu kullan" demektir. */
    const val START_FROM_RESUME: Long = -1L

    /**
     * Servise bağlanır. Media3'ün `ListenableFuture`'ı burada biter: `:app` yalnızca
     * bir `MediaController` ve iki geri çağırma görür.
     */
    fun connect(
        context: Context,
        onReady: (MediaController) -> Unit,
        onError: (Exception) -> Unit,
    ): Connection {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context.applicationContext, token).buildAsync()
        future.addListener(
            {
                try {
                    onReady(future.get())
                } catch (e: Exception) {
                    onError(e)
                }
            },
            MoreExecutors.directExecutor(),
        )
        return Connection(future)
    }

    /** Bağlantı tutamacı: ekran kapanırken bırakılır, **oynatma durdurulmaz**. */
    class Connection internal constructor(
        private val controller: ListenableFuture<MediaController>,
    ) {
        /**
         * Yalnızca denetleyici bırakılır; oynatıcı serviste yaşamaya devam eder.
         * `MediaController.release()` çağırmak arka plan oynatmasını öldürmemeli —
         * Media3'te öldürmez, servis oynatmayı sürdürür (ticket-07 §2.1).
         */
        fun release(context: Context) {
            MediaController.releaseFuture(controller)
        }
    }

    /**
     * "Şu videoyu hazırla" der. Sonuç asenkron gelir: çözümleme (ölçülen 1.6–1.9 s,
     * 6 HTTP çağrısı, ticket-07 §1.1) **ana thread'de yapılamaz**, o yüzden servis
     * işi IO'ya atar ve `SessionResult`'ı sonra tamamlar.
     */
    fun prepare(
        controller: MediaController,
        videoId: String,
        startPositionMs: Long,
        onOutcome: (PlaybackOutcome) -> Unit,
    ) {
        val args = android.os.Bundle().apply {
            putString(EXTRA_VIDEO_ID, videoId)
            putLong(EXTRA_START_POSITION_MS, startPositionMs)
        }

        val future = controller.sendCustomCommand(
            SessionCommand(ACTION_PREPARE, android.os.Bundle.EMPTY),
            args,
        )

        future.addListener(
            {
                val outcome = try {
                    PlaybackOutcomes.decode(future.get())
                } catch (e: Exception) {
                    // Oturum/taşıma hatası: teknik. Asla `Refused` değil.
                    PlaybackErrorClassifier.classifyThrowable(e)
                }
                onOutcome(outcome)
            },
            MoreExecutors.directExecutor(),
        )
    }
}
