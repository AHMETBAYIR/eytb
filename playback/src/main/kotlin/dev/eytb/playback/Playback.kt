package dev.eytb.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors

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
    /** Servisi durdurup kapatır (oynatıcı ekranından çıkış). */
    const val ACTION_STOP: String = "dev.eytb.STOP"

    const val ACTION_PREPARE = "dev.eytb.playback.action.PREPARE_VIDEO"

    /**
     * Servis, oynatma **sürerken** verdiği durdurma kararını bu komutla yayınlar.
     *
     * Neden ayrı bir komut: [ACTION_PREPARE]'in yanıtı yalnızca bir `streams()`
     * çağrısına bağlı. Bütçe bitince ya da kanal listeden çıkınca bekleyen bir istek
     * yoktur — oynatma zaten sürüyordur. Gövde aynı [PlaybackOutcomes] kodlamasını
     * kullanır, dolayısıyla arayüzde "izin yok" metni iki yerden de aynı çıkar.
     */
    const val ACTION_ENFORCEMENT_STOPPED = "dev.eytb.playback.action.ENFORCEMENT_STOPPED"

    /** `String` — hazırlanacak videonun kimliği. URL **değil**. */
    const val EXTRA_VIDEO_ID = "dev.eytb.playback.extra.VIDEO_ID"
    /** `Long` — başlangıç konumu (ms); negatifse servis [WatchStore]'dan okur. */
    const val EXTRA_START_POSITION_MS = "dev.eytb.playback.extra.START_POSITION_MS"

    /**
     * `String` — **kalite seçeneği kimliği** (`video-137`). URL değil, kimlik.
     *
     * Neden gövdede kimlik var da adres yok: kimlik bir *tercih*tir. Servis onu
     * `ContentSource.streams(video, option)`'a geri verir ve kapı o çağrıda **yeniden**
     * karar verir (ADR-0001). Tanınmayan kimlik hata değil: kaynak kendi seçimine döner.
     *
     * Yoksa davranış eskisi gibi: kaynağın kendi seçimi (kodek tercihi + çözünürlük sınırı).
     */
    const val EXTRA_VIDEO_OPTION_ID = "dev.eytb.playback.extra.VIDEO_OPTION_ID"

    /** Bu değer "bellekteki devam konumunu kullan" demektir. */
    const val START_FROM_RESUME: Long = -1L

    /**
     * **Kuyruk** hazırlama komutu (ticket 21).
     *
     * Gövdede **yalnız video kimlikleri** var (`ArrayList<String>`), başlangıç indeksiyle
     * birlikte. URL, `MediaItem` ya da izin listesi **geçmez**: her kimlik sırası geldiğinde
     * servis onu yeniden `ContentSource.streams()` ile çözer, yani kapıdan geçirir
     * (ADR-0001). Bu yüzden kuyruk "önceden onaylanmış" sayılmaz.
     */
    /**
     * Sessiz kısımları atla. ExoPlayer'ın yerleşik `skipSilenceEnabled` özelliği kullanılır
     * (Flow `player/audio/AudioFeaturesManager.kt:23,114` — kendi ses işleme hattını yazmıyoruz).
     */
    const val ACTION_SET_SKIP_SILENCE = "dev.eytb.playback.action.SET_SKIP_SILENCE"

    const val EXTRA_SKIP_SILENCE = "dev.eytb.playback.extra.SKIP_SILENCE"

    const val ACTION_PREPARE_QUEUE = "dev.eytb.playback.action.PREPARE_QUEUE"

    /** `ArrayList<String>` — sıralı video kimlikleri. */
    const val EXTRA_QUEUE_IDS = "dev.eytb.playback.extra.QUEUE_IDS"

    /** `Int` — kuyrukta hangi öğeden başlanacak. */
    const val EXTRA_QUEUE_START_INDEX = "dev.eytb.playback.extra.QUEUE_START_INDEX"

    /**
     * **Video izini kapatır/açar** — arka planda **yalnız ses** (ticket 84, ADR-0013).
     *
     * Altyazı anahtarıyla aynı mekanizma (`setTrackTypeDisabled`): kaynak yeniden
     * hazırlanmaz; seçici video izini seçmez, kapatılınca aynı videonun görüntüsü geri gelir.
     */
    fun setVideoTrackDisabled(controller: MediaController, disabled: Boolean) {
        controller.trackSelectionParameters =
            controller.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, disabled)
                .build()
    }

    /** Sessiz atlama (bkz. [ACTION_SET_SKIP_SILENCE]). Denetleyici elde varsa buradan çağrılır. */
    fun setSkipSilence(controller: MediaController, enabled: Boolean) {
        runCatching {
            val args = Bundle().apply { putBoolean(EXTRA_SKIP_SILENCE, enabled) }
            controller.sendCustomCommand(SessionCommand(ACTION_SET_SKIP_SILENCE, Bundle.EMPTY), args)
        }
    }

    /**
     * Servise bağlanır. Media3'ün `ListenableFuture`'ı burada biter: `:app` yalnızca
     * bir `MediaController` ve iki geri çağırma görür.
     */
    fun connect(
        context: Context,
        onReady: (MediaController) -> Unit,
        onError: (Exception) -> Unit,
        onEnforced: (PlaybackOutcome) -> Unit = {},
    ): Connection {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context.applicationContext, token)
            .setListener(EnforcementListener(onEnforced))
            .buildAsync()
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
        return Connection(MediaControllerFuture(future))
    }

    /**
     * Oynatma sürerken gelen durdurma kararı — *aynı* üç sonuç ailesi içinde.
     *
     * `Refused` = politika reddetti; `Unavailable` = karar verilemedi/teknik. Ağ hatası
     * bu yoldan **hiç** gelmez: burada ağ yok, yalnızca kapının cevabı var.
     */
    private class EnforcementListener(
        private val onEnforced: (PlaybackOutcome) -> Unit,
    ) : MediaController.Listener {

        override fun onCustomCommand(
            controller: MediaController,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == ACTION_ENFORCEMENT_STOPPED) {
                onEnforced(PlaybackOutcomes.decodeBundle(args))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    /** Bağlantı tutamacı: ekran kapanırken bırakılır, **oynatma durdurulmaz**. */
    class Connection internal constructor(
        private val controller: ControllerFuture,
    ) {
        /**
         * Oynatmayı **durdurur** ve servisi kapatır.
         *
         * Ürün kararı: oynatıcı ekranından çıkılınca ses devam etmez — arka planda çalan ses
         * yok. Bu yüzden `onDispose` artık `release` değil, bu metot.
         *
         * Gövde [StopSequence] (sözleşme orada, kanıt `StopSequenceTest`): ana thread
         * **asla beklemez** — denetleyici henüz bağlanmadıysa dizi bağlanınca koşar, bağlantı
         * hatalı biterse yalnız bırakılır. Oynatıcıyı durduran servisin hunisidir
         * ([StopFunnel]), istemci değil.
         */
        fun stopAndRelease(context: Context) {
            StopSequence(controller, mainExecutor).run()
        }

        /** Sessiz atlamayı açar/kapatır (oynatma kesilmez). Bağlanmamışsa sessizce hiçbir şey yapmaz. */
        fun setSkipSilence(enabled: Boolean) {
            if (!controller.isDone) return
            runCatching { controller.completedOrNull()?.setSkipSilence(enabled) }
        }

        fun release(context: Context) {
            controller.release()
        }
    }

    /** Komut bittikten sonraki bırakma aynı (ana) looper'a geri döner. */
    private val mainExecutor: java.util.concurrent.Executor =
        java.util.concurrent.Executor { r -> android.os.Handler(android.os.Looper.getMainLooper()).post(r) }

    /** `ListenableFuture<MediaController>` için üretim adaptörü ([ControllerFuture]). */
    private class MediaControllerFuture(
        private val future: ListenableFuture<MediaController>,
    ) : ControllerFuture {
        override val isDone: Boolean
            get() = future.isDone

        // Sözleşmeye göre yalnız `isDone` iken çağrılır; `get()` o zaman beklemez.
        override fun completedOrNull(): ControllerLink? =
            runCatching { future.get() }.getOrNull()?.let(::MediaControllerLink)

        override fun whenComplete(listener: () -> Unit) {
            // Future ana looper'da tamamlanır (Media3 `buildAsync`); dinleyici de orada koşar —
            // `connect`'teki `onReady` dinleyicisiyle aynı yürütücü.
            future.addListener({ listener() }, MoreExecutors.directExecutor())
        }

        override fun release() {
            MediaController.releaseFuture(future)
        }
    }

    /** `MediaController` için üretim adaptörü ([ControllerLink]). */
    private class MediaControllerLink(private val controller: MediaController) : ControllerLink {
        override fun sendStop() =
            controller.sendCustomCommand(SessionCommand(ACTION_STOP, Bundle.EMPTY), Bundle.EMPTY)

        override fun setSkipSilence(enabled: Boolean) = Playback.setSkipSilence(controller, enabled)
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
        /**
         * Kalite seçeneği kimliği (`VideoOption.id`). `null` = kaynağın kendi seçimi.
         * Kalite değişiminde [QualitySwitch.startPositionMs] ile birlikte kullanılır.
         */
        option: String? = null,
        onOutcome: (PlaybackOutcome) -> Unit,
    ) {
        val args = Bundle().apply {
            putString(EXTRA_VIDEO_ID, videoId)
            putLong(EXTRA_START_POSITION_MS, startPositionMs)
            // Boş kimlik **yazılmaz**: "seçim yok" ile "boş kimlik" ayrı şeyler değil,
            // ama servisteki `getString` ikisini de `null`a indirger; yazmamak niyeti açık tutar.
            option?.takeIf { it.isNotBlank() }?.let { putString(EXTRA_VIDEO_OPTION_ID, it) }
        }

        val future = controller.sendCustomCommand(
            SessionCommand(ACTION_PREPARE, Bundle.EMPTY),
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

    /**
     * "Bu listeyi kuyruk olarak başlat" der — **yalnız kimliklerle**.
     *
     * Tek video hazırlamaktan tek farkı: servis biten öğeden sonra sıradakine kendi geçer
     * ve geçerken onu **yeniden** kapıdan geçirir. Atlanan öğe varsa not
     * [PlaybackRuntime.lastSkip] ve dinleyicileri üzerinden arayüze düşer.
     */
    fun prepareQueue(
        controller: MediaController,
        ids: List<String>,
        startIndex: Int,
        onOutcome: (PlaybackOutcome) -> Unit,
    ) {
        val args = Bundle().apply {
            putStringArrayList(EXTRA_QUEUE_IDS, ArrayList(ids))
            putInt(EXTRA_QUEUE_START_INDEX, startIndex)
        }

        val future = controller.sendCustomCommand(
            SessionCommand(ACTION_PREPARE_QUEUE, Bundle.EMPTY),
            args,
        )

        future.addListener(
            { onOutcome(runCatching { PlaybackOutcomes.decode(future.get()) }.getOrElse {
                PlaybackErrorClassifier.classifyThrowable(it)
            }) },
            MoreExecutors.directExecutor(),
        )
    }
}
