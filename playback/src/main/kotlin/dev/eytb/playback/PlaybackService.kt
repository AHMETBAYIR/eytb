package dev.eytb.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dev.eytb.gate.VideoStreams
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import java.util.concurrent.Executors

/**
 * Arka plan oynatmanın tek sahibi: tek `ExoPlayer`, tek `MediaSession`.
 *
 * ## Kapı önce, oynatıcı sonra
 *
 * Kaynak **hiçbir zaman** denetleyiciden gelen bir `MediaItem` ile kurulmaz. `:app`
 * yalnızca bir *video kimliği* gönderir ([Playback.ACTION_PREPARE]); servis bu kimliği
 * **kapılı** içerik kaynağından ([PlaybackRuntime]) geçirir. `ContentDenied` burada,
 * oynatıcıya dokunulmadan [PlaybackOutcome.Refused]'a çevrilir. Bu yüzden
 * `Media3`'ün hata kodları hiçbir zaman "izin yok" anlamına gelmez — ret, oynatıcı
 * henüz yokken olur (ADR-0001; ticket-07 §5.4).
 *
 * ## Neden özel komut + asenkron çözümleme
 *
 * `streams()` ağ yapar ve ölçülen maliyeti 1.6–1.9 s / 6 HTTP çağrısıdır. Onu
 * `MediaSource.Factory.createMediaSource` içinde çağırmak ana thread'i kilitler
 * (ANR); bu yüzden çözümleme IO thread'inde yapılır, oynatıcıya dokunma ise ana
 * thread'e post edilir (`ExoPlayer` uygulama looper'ı dışından kullanılamaz).
 *
 * ## Uygulama *sırasında* da karar verilir
 *
 * Kapı bir kez, `streams()` çözülürken karar verirse iki sessiz açık kalır: kanal
 * allowlist'ten çıkarıldığında video sonuna kadar oynar, ve bütçe dolduğunda uzun bir
 * video durmaz. İkisi de aynı eksik parçaydı: **oynatma sürerken yeniden sormak**.
 *
 * Bu yüzden servis üç şeyi birlikte yürütür:
 *
 * 1. [WatchAccountant] — `onIsPlayingChanged` kenarları arasındaki **duvar saati**
 *    (`elapsedRealtime`) süresini milisaniye olarak ölçer, [BudgetRecorder] dakikaya
 *    çevirip tek deftere (`PolicyEngine.recordWatch`) yazar.
 * 2. [PlaybackEnforcer] — saniyede bir, aynı kanal için **taze motorla** yeniden karar.
 * 3. Durdurma — ret geldiğinde `pause()` + `playWhenReady = false`, gerekçe
 *    [PlaybackOutcome.Refused] olarak denetleyicilere yayınlanır
 *    ([Playback.ACTION_ENFORCEMENT_STOPPED]).
 *
 * Kontrol servisin **kendi** thread'inde (`eytb-enforcement`) döner, oynatıcı thread'inde
 * değil: politika/ağ işi oynatıcıyı bekletmemeli, ama oynatıcıya dokunmak yine main
 * thread'e post edilir (`ExoPlayer` başka thread'den kullanılamaz).
 *
 * ## `startForeground` çağrısı yok
 *
 * Ön plana geçişi ve bildirimi Media3 yapar
 * (`MediaNotificationManager.startForeground`, `FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK`
 * tipini kendisi geçirir). Manifest'te tip ve izinler bildirilmiş olmalı, yoksa hata
 * **ilk oynatmada** çıkar — `playback/src/main/AndroidManifest.xml` bu yüzden var.
 */
@UnstableApi
class PlaybackService : MediaSessionService() {

    private var player: ExoPlayer? = null
    private var session: MediaSession? = null
    private var streamSources: StreamSources? = null

    /** `ExoPlayer`'ın uygulama looper'ı; kaynağı kurmak ve `prepare()` için zorunlu. */
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Tek iş parçacığı: aynı anda iki extraction olmasın, sıraya girsin. */
    private val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "eytb-playback-io").apply { isDaemon = true }
    }

    /** Devam konumunu yazabilmek için "şu an hangi video" bilgisi. */
    private var currentVideoId: String? = null

    /**
     * Şu an oynayan videonun kanalı. Yeniden karar bu kanal için sorulur; bir kez
     * çözümlemede öğrenilir ve oynatma boyunca sabittir (video kanal değiştirmez).
     */
    @Volatile
    private var currentChannel: ChannelId? = null

    /** Süre muhasebesi: yalnızca `isPlaying` kenarlarını ve duvar saatini bilir. */
    private var accountant: WatchAccountant? = null

    /** Milisaniye → dakika → `PolicyEngine.recordWatch`. Tek deftere giden tek yol. */
    private var recorder: BudgetRecorder? = null

    /** Oynatma sürerken verilen yeniden karar. */
    private var enforcer: PlaybackEnforcer? = null

    /** Periyodik kontrolün thread'i. `null` = politika kurulmamış (fail-closed). */
    private var enforcementThread: HandlerThread? = null
    private var enforcementHandler: Handler? = null

    /** Oynatıcı thread'inden güncellenir, ticker okur. */
    @Volatile
    private var isPlayingNow = false

    /**
     * Aynı gerekçeyle ikinci kez durdurma *yayınlanmasın*: her saniye yeni bir "izin yok"
     * bildirimi göndermek, gerçek bir yeniden deneme gibi görünürdü. Yeni bir hazırlama
     * ([install]) bu mandalı sıfırlar.
     */
    @Volatile
    private var haltedFor: PlaybackOutcome? = null

    override fun onCreate() {
        super.onCreate()

        // DataSource: `DefaultDataSource` yerel/dosya yollarını da bilir, HTTP tabanı
        // googlevideo'nun beklediği bir UA ile konuşur. `allowCrossProtocolRedirects`
        // savunmacı: gözetimsiz bir https→https yönlendirmesi 3xx döngüsüne düşmesin.
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
            .setReadTimeoutMs(READ_TIMEOUT_MS)
            .setAllowCrossProtocolRedirects(true)
        streamSources = StreamSources(DefaultDataSource.Factory(this, httpFactory))

        val exoPlayer = ExoPlayer.Builder(this)
            // Ses odağı ve gürültülü ortam: uygulamanın işi, oturumun değil
            // (ticket-07 §2.1). handleAudioFocus=true → başka uygulama ses çalarsa
            // duraklar; becoming-noisy → kulaklık çıkınca duraklar.
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus= */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        exoPlayer.addListener(PlayerListener())
        player = exoPlayer

        session = MediaSession.Builder(this, exoPlayer)
            .setId(SESSION_ID)
            .setCallback(SessionCallback())
            .apply {
                // Bildirime dokununca uygulamanın kendi ekranı açılır. Bu satır
                // kozmetik değil: o ekran da aynı kapıdan geçmek zorunda.
                launchIntent()?.let { setSessionActivity(it) }
            }
            .build()

        // Bildirim: Media3'ün varsayılanı. Eylemler (oynat/duraklat/ileri/geri)
        // hazır gelir; biz yalnızca kanal adını veriyoruz.
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(NOTIFICATION_ID)
                .setChannelId(CHANNEL_ID)
                .setChannelName(R.string.eytb_playback_channel_name)
                .build(),
        )

        // Android 12+: arka plandan ön plan servisi başlatılamazsa çökme değil,
        // kullanıcıya görünen bir durum olmalı. Şimdilik loglanır (ekran ticket 08'de).
        setListener(
            object : MediaSessionService.Listener {
                override fun onForegroundServiceStartNotAllowedException() {
                    Log.e(TAG, "Ön plan servisi başlatılamadı (Android 12+ kısıtı)")
                }
            },
        )

        startEnforcement()
    }

    /**
     * Muhasebe + yeniden karar + kendi thread'i.
     *
     * Politika kurulmamışsa hiçbiri kurulmaz; [resolveStreams] bu durumda oynatmayı
     * reddeder — bütçesiz oynatmaya izin vermek fail-open olurdu.
     */
    private fun startEnforcement() {
        val engineProvider = PlaybackRuntime.policyOrNull()
        if (engineProvider == null) {
            Log.e(TAG, "politika kurulmamış (PlaybackRuntime.installPolicy) — oynatma reddedilecek")
            return
        }

        val budgetRecorder = BudgetRecorder { minutes -> engineProvider().recordWatch(minutes) }
        recorder = budgetRecorder
        accountant = WatchAccountant(
            // `elapsedRealtime()`: derin uykuda da ilerler (`nanoTime` ilerlemez — T08 §3.1).
            elapsedNow = { SystemClock.elapsedRealtime() },
            sink = { watchedMs -> bill(watchedMs) },
        )
        enforcer = PlaybackEnforcer { channel -> engineProvider().decideChannel(channel) }

        val thread = HandlerThread("eytb-enforcement").apply { start() }
        enforcementThread = thread
        enforcementHandler = Handler(thread.looper)
    }

    /**
     * Accountant'ın flush'ı: milisaniyeyi deftere çevirir.
     *
     * Log satırı kozmetik değil: cihaz kanıtında "ne kadar süre faturalandı" sorusunun
     * cevabı yalnızca burada var (`:policy` dakika tutar, tampon/arama ayrımını bilmez).
     */
    private fun bill(watchedMillis: Long) {
        val budgetRecorder = recorder ?: return
        budgetRecorder.recordMillis(watchedMillis)
        Log.i(
            TAG,
            "bütçe: +${watchedMillis}ms izlendi " +
                "(deftere yazılan ${budgetRecorder.recordedMinutes()}dk, " +
                "dakika altı kuyruk ${budgetRecorder.pendingMillis()}ms)",
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        recordResume()

        // Son aralığı kapat: kuyruk deftere yazılsın. `post` + `quitSafely` sırayı korur —
        // handler thread'i mesajı işleyip sonra ölür. Yine de her zaman çağrılmaz
        // (`Service.onDestroy` süreç öldürülünce gelmez); kayıp sınırı `FLUSH_INTERVAL_MS`.
        enforcementHandler?.let { handler ->
            handler.removeCallbacks(enforcementTick)
            handler.post { accountant?.finish() }
        }
        enforcementThread?.quitSafely()
        enforcementThread = null
        enforcementHandler = null

        session?.release()
        session = null
        player?.release()
        player = null
        ioExecutor.shutdownNow()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ istem yolu

    /**
     * IO thread'inde yapılan kısım: kapı + ağ + manifest parse.
     *
     * **Oyuncuya burada dokunulmaz.** `ExoPlayer` yalnızca uygulama looper'ında
     * (main) kullanılabilir; ilk denemede `setMediaSource` bu yüzden
     * "Player is accessed on the wrong thread" verdi. Sınır bu nesnede: burada
     * yalnızca veri üretilir.
     */
    private sealed interface Resolution {
        class Ready(
            val outcome: PlaybackOutcome.Prepared,
            val source: MediaSource,
            val startMs: Long,
            val channelId: ChannelId,
        ) : Resolution

        class Failed(val outcome: PlaybackOutcome) : Resolution
    }

    private fun resolveStreams(videoId: String, requestedStartMs: Long): Resolution {
        val source = PlaybackRuntime.contentSourceOrNull()
            ?: return Resolution.Failed(
                PlaybackOutcome.Unavailable(
                    "oynatma altyapısı kurulmamış (PlaybackRuntime.install çağrılmadı)",
                ),
            )

        // Politika yoksa bütçe de yok demektir. Kaynağı kurup "muhasebe yok" diye
        // oynatmak, sessizce sınırsız izleme demek olurdu (fail-closed).
        if (PlaybackRuntime.policyOrNull() == null) {
            return Resolution.Failed(
                PlaybackOutcome.Unavailable(
                    "bütçe/politika bağı kurulmamış (PlaybackRuntime.installPolicy)",
                ),
            )
        }

        val streams: VideoStreams = try {
            source.streams(VideoId(videoId))
        } catch (e: Exception) {
            // ContentDenied → Refused; diğer her şey → teknik sonuç. Tek ayrım noktası.
            return Resolution.Failed(PlaybackErrorClassifier.classifyThrowable(e))
        }

        val item = MediaItem.Builder()
            // Denetleyiciye giden tek kimlik: URL yok, manifest yok.
            .setMediaId(videoId)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(streams.title)
                    .build(),
            )
            .build()

        val built = try {
            streamSources!!.build(streams, item)
        } catch (e: Exception) {
            return Resolution.Failed(PlaybackErrorClassifier.classifyThrowable(e))
        }

        Log.i(
            TAG,
            "kaynak hazır: video=$videoId path=${built.path} " +
                "itag video=${streams.video.itag} ses=${streams.audio.itag} " +
                "res=${streams.video.width}x${streams.video.height} codec=${streams.video.codecs}",
        )

        // `START_FROM_RESUME` (negatif) = bellekteki konumdan devam. Açık bir konum
        // verilmişse o kazanır (ör. ileride "baştan başlat").
        val startMs = if (requestedStartMs >= 0L) {
            requestedStartMs
        } else {
            PlaybackRuntime.resume.positionOf(videoId)
        }

        return Resolution.Ready(
            outcome = PlaybackOutcome.Prepared(videoId, built.path),
            source = built.source,
            startMs = startMs,
            // Kanal, yeniden kararın tek girdisi: oynatma boyunca saklanır.
            channelId = streams.channelId,
        )
    }

    /** Main thread'de yapılan kısım: oynatıcıya dokunan tek yer burası. */
    private fun install(videoId: String, resolution: Resolution): SessionResult {
        when (resolution) {
            is Resolution.Failed -> return PlaybackOutcomes.encode(resolution.outcome)

            is Resolution.Ready -> {
                val exoPlayer = player
                    ?: return PlaybackOutcomes.encode(PlaybackOutcome.Unavailable("oynatıcı yok"))

                exoPlayer.setMediaSource(resolution.source, resolution.startMs)
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
                currentVideoId = videoId
                currentChannel = resolution.channelId
                // Yeni bir hazırlama = yeni bir umut: durdurma mandalı sıfırlanır.
                haltedFor = null

                return PlaybackOutcomes.encode(resolution.outcome)
            }
        }
    }

    // ------------------------------------------------------------------ oturum

    private inner class SessionCallback : MediaSession.Callback {

        /**
         * Özel komutumuz oturum komutlarına eklenmeli, yoksa `MediaController` onu
         * gönderemez ("a command is not accepted if it is not available").
         * Oyuncu komutları varsayılanda kalır: `PlayerView`'un denetimi çalışsın.
         */
        override fun onConnectAsync(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.ConnectionResult> =
            Futures.immediateFuture(
                MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                    .setAvailableSessionCommands(
                        // Varsayılan okuma komutları + bizim "şu videoyu hazırla" komutumuz.
                        MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                            .buildUpon()
                            .add(SessionCommand(Playback.ACTION_PREPARE, Bundle.EMPTY))
                            .add(
                                SessionCommand(
                                    Playback.ACTION_ENFORCEMENT_STOPPED,
                                    Bundle.EMPTY,
                                ),
                            )
                            .build(),
                    )
                    .build(),
            )

        /**
         * Savunma katmanı: denetleyici **MediaItem enjekte edemez**.
         *
         * Tek yol [onCustomCommand]. Bu iki metot varsayılanda çalışsaydı, oturuma
         * bağlanan bir denetleyici `setMediaItem(uri)` ile kapıyı atlayabilirdi
         * (ticket-07 §6.2, katman 3). Oynatıcı `playback` modülünde yaşadığı için
         * aynı süreçteki bir hata bile bunu kullanamaz.
         *
         * `onSetMediaItems` **ayrıca yazılmıyor**: Media3 1.11.1'de varsayılanı bu metoda
         * delege ediyor (`Util.transformFutureAsync(onAddMediaItems(...))`), yani buradaki
         * ret iki komutu da kapatıyor.
         */
        override fun onAddMediaItems(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> = Futures.immediateFailedFuture(
            UnsupportedOperationException(
                "medya öğesi eklemek desteklenmiyor — kaynak yalnızca kapıdan çözülür",
            ),
        )

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
            progressReporter: MediaSession.ProgressReporter?,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != Playback.ACTION_PREPARE) {
                return Futures.immediateFuture(
                    SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED),
                )
            }

            val videoId = args.getString(Playback.EXTRA_VIDEO_ID)
                ?: return Futures.immediateFuture(
                    PlaybackOutcomes.encode(
                        PlaybackOutcome.Unavailable("istek video kimliği taşımıyor"),
                    ),
                )

            // IO'da çözümle, sonucu ana thread'de oynatıcıya uygula, sonra tamamla.
            val startMs = args.getLong(Playback.EXTRA_START_POSITION_MS, Playback.START_FROM_RESUME)
            val settled = SettableFuture.create<SessionResult>()
            ioExecutor.execute {
                val resolution = try {
                    resolveStreams(videoId, startMs)
                } catch (e: Exception) {
                    Resolution.Failed(PlaybackErrorClassifier.classifyThrowable(e))
                }

                mainHandler.post {
                    // Başlangıç kararı `streams()` içinde, kapıda verildi: kapı kanal
                    // allowlist, bütçe ve program penceresine birlikte bakar. Oynatma
                    // *sürerken* yeniden soran taraf [enforcementTick]: tek fark zamanlama,
                    // aynı motor, aynı gerekçeler.
                    settled.set(install(videoId, resolution))
                }
            }
            return settled
        }
    }

    // ------------------------------------------------------------------ oynatıcı olayları

    private inner class PlayerListener : Player.Listener {

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                // Bitti: bu video için devam konumu anlamsız.
                //
                // `mediaId` karşılaştırması savunmacı: Media3 geri çağrıları looper üzerinden
                // sıraya girer, dolayısıyla **eski** videonun ENDED'i yeni bir hazırlamadan
                // sonra gelebilir. O durumda yeni videonun kanalını silmek, onu denetimsiz
                // bırakırdı (fail-open).
                val ended = player?.currentMediaItem?.mediaId
                if (ended == null || ended == currentVideoId) {
                    currentVideoId?.let { PlaybackRuntime.resume.clear(it) }
                    currentChannel = null
                }
            }
            Log.i(TAG, "state=$playbackState position=${player?.currentPosition ?: -1}")
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // Duraklamada konumu yaz. (Ticker değil: ticker'ın gerekçesi bütçe, T08.)
            if (!isPlaying) recordResume()

            isPlayingNow = isPlaying

            // Kenar → muhasebe. Aralık `elapsedRealtime()` ile ölçülür; `true` açar,
            // `false` kapatıp kuyruğu deftere yazar. Duraklatma, tamponlama ve ses odağı
            // kaybı burada `false` olduğu için faturaya yazılmaz; arka planda çalan ses
            // `true` kaldığı için yazılır (ticket-08 §1.2).
            accountant?.onPlayingChanged(isPlaying)

            if (isPlaying) {
                // §5.2/2: *her* yeniden başlatma kapıdan geçer. Bildirimden, kulaklıktan
                // ya da başka bir denetleyiciden gelen "oynat" da buraya düşer.
                startTicker()
            } else {
                stopTicker()
            }

            Log.i(TAG, "isPlaying=$isPlaying")
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                recordResume()
                // Arama **bedava**: konum sıçrar, duvar saati sıçramaz. Muhasebeye yalnızca
                // "bir arama oldu" bilgisi gider (teşhis), süre girmez.
                accountant?.onSeek()
                Log.i(
                    TAG,
                    "seek ${oldPosition.positionMs}→${newPosition.positionMs}ms (fatura kesilmez)",
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // Buradan `Refused` üretilemez: eşleyici yalnızca iki teknik sonuç bilir.
            val outcome = PlaybackErrorClassifier.classify(
                error.errorCode,
                httpStatusOf(error),
                error.errorCodeName,
            )
            Log.e(TAG, "oynatma hatası → $outcome (${error.errorCodeName})", error)
        }
    }

    // ------------------------------------------------------------------ zorunlu durdurma

    /**
     * Periyodik yeniden kontrol — servisin **kendi** thread'inde.
     *
     * Neden oynatıcı (main) thread'inde değil: karar `PolicyEngine`'e gider, o da saat ve
     * defter üzerinde çalışır. Oynatıcı thread'ini politika işine bağlamak, oynatıcı
     * framing'ini bir politika okumasına bağımlı kılardı. Oynatıcıya dokunan tek adım
     * ([pausePlayer]) main thread'e post edilir, çünkü `ExoPlayer` başka thread'den
     * kullanılamaz.
     */
    private val enforcementTick = object : Runnable {
        override fun run() {
            enforce()
            // Oynatma bittiyse zincir kendini durdurur; fazladan uyanma yok.
            if (isPlayingNow) enforcementHandler?.postDelayed(this, ENFORCEMENT_INTERVAL_MS)
        }
    }

    private fun startTicker() {
        val handler = enforcementHandler ?: return
        handler.removeCallbacks(enforcementTick)
        handler.post(enforcementTick)
    }

    private fun stopTicker() {
        enforcementHandler?.removeCallbacks(enforcementTick)
    }

    /**
     * Bir tur: önce muhasebe, sonra karar. Sıra önemli — bütçe, *bu saniyeye kadar* izlenen
     * süre deftere yazıldıktan sonra sorulur; ters olsaydı bütçe hep bir flush geriden gelir,
     * yani dolmuş bütçe bir süre daha "dolmamış" görünürdü.
     */
    private fun enforce() {
        accountant?.tick()

        val channel = currentChannel ?: return
        val verdict = enforcer?.check(channel) ?: return
        if (!verdict.stopsPlayback) return

        val outcome = verdict.toOutcome() ?: return

        if (haltedFor == outcome) {
            // Aynı gerekçe zaten yayınlandı. Bildirimden "oynat"a basıldıysa oynatmayı
            // yine geri duraklat, ama arayüze ikinci bir "izin yok" gönderme.
            pausePlayer()
            return
        }

        haltedFor = outcome
        // Log satırı cihaz kanıtının dayanağı: gerekçe adı burada yazılı.
        Log.w(TAG, "KAPI: oynatma durduruluyor → $outcome")
        pausePlayer()
        publishStop(outcome)
    }

    private fun pausePlayer() {
        mainHandler.post {
            player?.let { exoPlayer ->
                exoPlayer.pause()
                exoPlayer.playWhenReady = false
            }
        }
    }

    /**
     * Gerekçeyi denetleyicilere yayınlar — hazırlama reddiyle **aynı** gövde
     * ([PlaybackOutcomes.encodeToBundle]), yani arayüzde aynı metin çıkar.
     */
    private fun publishStop(outcome: PlaybackOutcome) {
        mainHandler.post {
            // `broadcastCustomCommand`: bağlı **tüm** denetleyicilere — arayüz kapalıysa kimse
            // duymaz, açıkken aynı gövdeyi alır. Dönüş değeri yok, yayın best-effort.
            session?.broadcastCustomCommand(
                SessionCommand(Playback.ACTION_ENFORCEMENT_STOPPED, Bundle.EMPTY),
                PlaybackOutcomes.encodeToBundle(outcome),
            )
        }
    }

    /**
     * 403/410 ayrımı için HTTP durum kodu.
     *
     * `HttpDataSource.InvalidResponseCodeException` **package-private** (media3-datasource
     * 1.11.1, `HttpDataSource.java:416`), dolayısıyla alanına erişilemiyor. Mesaj
     * biçimi sabit: `"Response code: " + responseCode` (aynı dosya, satır 438).
     * Bu, ticket-07 §5.2'de yazılı bilinen ödün — tek alternatifi yansıma olurdu.
     */
    private fun httpStatusOf(error: PlaybackException): Int? {
        val chain = generateSequence<Throwable>(error) { it.cause }.take(8)
        for (t in chain) {
            val code = HTTP_STATUS.find(t.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
            if (code != null) return code
        }
        return null
    }

    private fun recordResume() {
        val videoId = currentVideoId ?: return
        val exoPlayer = player ?: return

        // `STATE_ENDED`'da konum yazılmaz: video bitti, "kaldığı yer" diye son kareyi
        // kaydetmek bir sonraki açılışta videoyu sıfır saniyede bitirir (ilk denemede
        // tam bu oldu: kayıt 18954 ms'te kaldı ve tekrar oynatma anında bitti).
        if (exoPlayer.playbackState == Player.STATE_ENDED) return

        PlaybackRuntime.resume.record(videoId, exoPlayer.currentPosition)
    }

    /** Bildirime dokununca açılacak ekran: uygulamanın başlatıcı etkinliği. */
    private fun launchIntent(): PendingIntent? {
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private companion object {
        const val TAG = "EytbPlayback"
        const val SESSION_ID = "eytb"
        const val CHANNEL_ID = "eytb_playback"
        const val NOTIFICATION_ID = 1001
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 20_000

        /**
         * §5.4: durdurma gecikmesi ≈ bir tur. 1 s, 1 s'lik overshoot demek; bütçe
         * dakika cinsinden tutulduğu için bu gecikme pratikte alt sınırdır.
         */
        const val ENFORCEMENT_INTERVAL_MS = 1_000L

        /** googlevideo agresif bir UA'ya ihtiyaç duymuyor ama masaüstü UA'sı en güvenli ortak payda. */
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Mobile Safari/537.36"

        val HTTP_STATUS = Regex("Response code: (\\d{3})")
    }
}
