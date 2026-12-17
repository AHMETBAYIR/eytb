package dev.eytb.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Handler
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
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dev.eytb.gate.VideoOption
import dev.eytb.gate.VideoStreams
import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import dev.eytb.policy.LogRef
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId
import java.io.File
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
 * ## Uygulama *sırasında* da karar verilir — ama başka yerde
 *
 * Kapı bir kez, `streams()` çözülürken karar verirse iki sessiz açık kalır: kanal
 * allowlist'ten çıkarıldığında video sonuna kadar oynar, ve bütçe dolduğunda uzun bir
 * video durmaz. İkisi de aynı eksik parçaydı: **oynatma sürerken yeniden sormak**.
 *
 * Bu soru artık burada, servisin kendi döngüsünde sorulmuyor. Sebep: **günlük bütçe**
 * artık uygulamada geçirilen süreyi ölçüyor, yani muhasebe uygulama önplanda olduğunda
 * da dönmeli. Servis önplanda değildir, uygulama ömrünü bilmez; iki ayrı muhasebe ise
 * iki ayrı bütçe demek olurdu. Bu yüzden:
 *
 * 1. Ölçüm ve karar `:app`'teki süpervizörde (`SessionAccountant` + `PlaybackEnforcer`).
 * 2. Servis **yalnızca** "durdur" emrini uygular ([PlaybackRuntime.requestStop]) ve
 *    oynatıcı durumunu yayınlar ([PlaybackRuntime.publishPlaying]): `isPlaying`, kanal.
 * 3. Gerekçe denetleyicilere yine buradan, aynı gövdeyle yayınlanır
 *    ([Playback.ACTION_ENFORCEMENT_STOPPED]) — arayüzde "izin yok" metni tek yerden çıkar.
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

    // **Meraklısı için istatistikler** (2026-12-16): bant genişliği tahmini ve kod çözücü
    // adları serviste toplanır; `PlaybackRuntime.metrics` üzerinden ayarlar sayfasına gider.
    // **Açılış/seek siyaseti** (2026-12-17): CLOSEST_SYNC + kısa tampon (PlaybackBufferPolicy).
    // **Ön-ısınma** (StreamWarmup): kaynak çözümlemesi biter bitmez ilk baytlar istenir;
    // oynatıcının ilk isteği host ısınmış olsun diye arka planda, tek iş parçacığında.
    private val warmupExecutor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "eytb-warmup").apply { isDaemon = true }
        }
    private var bandwidthMeter: DefaultBandwidthMeter? = null
    @Volatile private var videoDecoderName: String? = null
    @Volatile private var audioDecoderName: String? = null
    @Volatile private var bandwidthEstimateBps: Long = 0L

    /** `ExoPlayer`'ın uygulama looper'ı; kaynağı kurmak ve `prepare()` için zorunlu. */
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Tek iş parçacığı: aynı anda iki extraction olmasın, sıraya girsin. */
    private val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "eytb-playback-io").apply { isDaemon = true }
    }

    /** Devam konumunu yazabilmek için "şu an hangi video" bilgisi. */
    private var currentVideoId: String? = null

    /**
     * Videonun künyesi — geçmiş satırı bunlarla yazılır (`title`, `durationMs`).
     * Hazırlama anında akıştan alınır: geçmiş tablosu içerik **künyesi** taşıyor.
     */
    private var currentTitle: String = ""
    private var currentDurationMs: Long = 0L

    /**
     * **Hazırlama anında yakalanan** profil (ticket 12 §3).
     *
     * Oynatma sürerken profil değişebilir (`AppContainer.switchProfile` — şifresiz) ve o
     * anda yazılsa satır yanlış çocuğa giderdi. Kanal için yazılmış gerekçenin aynısı:
     * bir kez öğrenilir, oynatma boyunca sabittir.
     */
    private var currentProfile: ProfileId? = null

    /**
     * Şu an oynayan videonun kanalı. Yeniden karar bu kanal için sorulur; bir kez
     * çözümlemede öğrenilir ve oynatma boyunca sabittir (video kanal değiştirmez).
     *
     * Oynatıcı thread'inden yazılır, `:app`'in süpervizörü `PlaybackRuntime` üzerinden
     * okur: **kanal başına kullanım** bu bilgi olmadan hesaplanamaz.
     */
    @Volatile
    private var currentChannel: ChannelId? = null

    /**
     * Şu an oynayan içerik **canlı yayın** mı (ticket 37)?
     *
     * Kaynaktan (kapılı `VideoStreams`) bir kez okunur ve oynatma boyunca sabittir; DVR
     * ve normal videoda `false`. İki yerde kullanılıyor: (1) geçmiş/"kaldığı yer"
     * yazımı — canlı yayının konumu kaydedilemez (yayın kaymaya devam ediyor, dünkü
     * saniye bugün başka bir sahne), (2) `STATE_ENDED` — canlı yayın bitince "yayın sona
     * erdi" cümlesi ve oynatmanın durması.
     */
    @Volatile
    private var currentIsLive = false

    /** Oynatıcı thread'inden güncellenir, süpervizör `PlaybackRuntime`'dan okur. */
    @Volatile
    private var isPlayingNow = false

    /**
     * **Hata anındaki son sağlam kare** (parity #10).
     *
     * `onPlayerError` çalıştığında media3 oynatıcıyı zaten **IDLE**'a düşürmüştür: ne konum
     * ne `playbackState` o anda "çocuk nerede bıraktı" sorusunun cevabı. Son sağlam kare
     * ([LastGoodFrame]) her [recordResume] turunda (oynatma başlangıcı, duraklama, arama,
     * 10 sn'lik yazma) IDLE dışı bir durumdan tazelenir; hata yolu kararı bundan verir.
     * Karar JVM'de test edilir (`LastGoodFrameTest`); servis burada yalnız uygular.
     *
     * Ana thread'de yazılıp ana thread'de okunuyor (`ExoPlayer` erişimi zaten öyle).
     */
    private val lastGoodFrame = LastGoodFrame()

    /**
     * Etkin **kuyruk** (ticket 21) — yalnız kimlikler + imleç.
     *
     * `null` = tek video. Dolu olduğunda `STATE_ENDED` sıradaki kimliğe geçer ve o kimlik
     * **yeniden** kapıdan geçer ([PlaybackQueue.step] → [resolveStreams]). Kuyruk adres
     * taşımadığı için önceden onaylanmış sayılmaz (ADR-0001).
     */
    private var queue: PlaybackQueue? = null

    /**
     * `STATE_ENDED` ilerlemesi için mandal (brief §6 risk 2).
     *
     * Olmadan: geri çağrı iki kez gelirse iki öğe birden atlanır; ya da çözümleme
     * başarısız olduğunda oynatıcı bitmiş öğede `playWhenReady = true` ile kalıp **ilk
     * videoyu kendiliğinden yeniden başlatır**.
     */
    private var advancing = false

    /**
     * Aynı gerekçeyle ikinci kez durdurma *yayınlanmasın*: süpervizör saniyede bir
     * "durdur" diyebilir; her saniye yeni bir "izin yok" bildirimi göndermek, gerçek bir
     * yeniden deneme gibi görünürdü. Yeni bir hazırlama ([install]) bu mandalı sıfırlar.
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
            // HLS/DASH parçaları sıkıştırılmamış okunmalı (ölçüm: `docs/research/hls-throttling.md`).
            .setDefaultRequestProperties(PlaybackHttpDefaults.DEFAULT_REQUEST_PROPERTIES)
        // **Ortak medya önbelleği** (2026-12-17): akıcı devir için hedef akış mevcut akış
        // oynarken ikinci (sessiz) oynatıcıyla bu önbelleğe indirilir; mevcut akış ancak hedef
        // önbelleğe yazıldıktan sonra değiştirilir. Önbellek `cacheDir` altında ve LRU ile
        // sınırlı (64 MB); sistem gerektiğinde silebilir. SABR özel POST akışı olduğu için bu
        // önbelleği kullanmaz (o yolda eski akıcı maske devrededir).
        // **Tembel**: `SimpleCache`/SQLite açılışı ana thread'de disk okuması yapmasın diye
        // gerçek önbellek ilk DataSource isteğinde (ExoPlayer yükleyici thread'i) kurulur.
        val baseDataSourceFactory = DefaultDataSource.Factory(this, httpFactory)
        val cachedDataSourceFactory =
            DataSource.Factory {
                obtainCacheDataSourceFactory(baseDataSourceFactory).createDataSource()
            }
        streamSources = StreamSources(cachedDataSourceFactory)

        val meter = DefaultBandwidthMeter.Builder(this).build()
        bandwidthMeter = meter
        val exoPlayer = ExoPlayer.Builder(this, LegacySubtitleRenderersFactory(this))
            .setBandwidthMeter(meter)
            // Altyazı: `SingleSampleMediaSource` ham `application/ttml+xml` örnekleri üretiyor,
            // Media3 1.11'in `TextRenderer`'ı ise yalnız önceden ayrıştırılmış cues kabul
            // ediyor. Legacy yolu açan fabrika o yüzden burada (gerekçe: aynı dosyanın KDoc'u).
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
            // **Hızlı açılış + hızlı seek** (2026-12-17): en yakın anahtar kareye atla;
            // oynatma eşiği 500 ms / yeniden tamponlama 1 sn (varsayılan 1/2 sn yerine).
            .setSeekParameters(SeekParameters.CLOSEST_SYNC)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        PlaybackBufferPolicy.MIN_BUFFER_MS,
                        PlaybackBufferPolicy.MAX_BUFFER_MS,
                        PlaybackBufferPolicy.BUFFER_FOR_PLAYBACK_MS,
                        PlaybackBufferPolicy.BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
                    )
                    .setPrioritizeTimeOverSizeThresholds(
                        PlaybackBufferPolicy.PRIORITIZE_TIME_OVER_SIZE_THRESHOLDS,
                    )
                    .build(),
            )
            .build()
        exoPlayer.addListener(PlayerListener())
        exoPlayer.addAnalyticsListener(
            object : AnalyticsListener {
                override fun onVideoDecoderInitialized(
                    eventTime: AnalyticsListener.EventTime,
                    decoderName: String,
                    initializedTimestampMs: Long,
                    initializationDurationMs: Long,
                ) {
                    videoDecoderName = decoderName
                    publishRuntimeMetrics()
                }

                override fun onAudioDecoderInitialized(
                    eventTime: AnalyticsListener.EventTime,
                    decoderName: String,
                    initializedTimestampMs: Long,
                    initializationDurationMs: Long,
                ) {
                    audioDecoderName = decoderName
                    publishRuntimeMetrics()
                }

                override fun onBandwidthEstimate(
                    eventTime: AnalyticsListener.EventTime,
                    @Suppress("UNUSED_PARAMETER") totalBytesLoaded: Int,
                    @Suppress("UNUSED_PARAMETER") elapsedMs: Long,
                    bitrateEstimate: Long,
                ) {
                    if (bitrateEstimate > 0L) {
                        bandwidthEstimateBps = bitrateEstimate
                        publishRuntimeMetrics()
                    }
                }
            },
        )
        player = exoPlayer
        mainHandler.postDelayed(metricsTicker, METRICS_INTERVAL_MS)

        session = MediaSession.Builder(this, exoPlayer)
            .setId(SESSION_ID)
            .setCallback(SessionCallback())
            .apply {
                // Bildirime dokununca uygulamanın kendi ekranı açılır. Bu satır
                // kozmetik değil: o ekran da aynı kapıdan geçmek zorunda.
                launchIntent()?.let { setSessionActivity(it) }
            }
            .build()

        // Bildirim: Media3'ün varsayılanı (oynat/duraklat + ileri/geri hazır gelir) +
        // **durdur** (ticket 84, ADR-0013). Durdur aynı `ACTION_STOP` komutunu gönderir:
        // oynatma biter, bildirim kalkar.
        setMediaNotificationProvider(
            object : DefaultMediaNotificationProvider(
                this@PlaybackService,
                DefaultMediaNotificationProvider.NotificationIdProvider { NOTIFICATION_ID },
                CHANNEL_ID,
                R.string.eytb_playback_channel_name,
            ) {
                override fun getMediaButtons(
                    session: MediaSession,
                    playerCommands: Player.Commands,
                    mediaButtons: ImmutableList<CommandButton>,
                    showPauseButton: Boolean,
                ): ImmutableList<CommandButton> =
                    ImmutableList.builder<CommandButton>()
                        .addAll(
                            super.getMediaButtons(
                                session,
                                playerCommands,
                                mediaButtons,
                                showPauseButton,
                            ),
                        )
                        .add(stopNotificationButton())
                        .build()
            },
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
     * "Durdur" emrini kabul et ve oynatıcı durumunu yayınla.
     *
     * Politika kararı burada verilmez: `:app` verir, servis uygular. Böylece muhasebe de
     * karar da tek bir yerde (uygulama) döner, oynatıcıya dokunan tek yer ise burası kalır.
     */
    private fun startEnforcement() {
        PlaybackRuntime.installStopHook { outcome ->
            mainHandler.post { halt(outcome) }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /**
     * Önbellekli DataSource fabrikasını **ilk kullanımda** (yükleyici thread'i) kurar.
     * `SimpleCache` aynı dizin için tek örnek olmalı; `cacheLock` iki oynatıcının ilk
     * isteği yarışırsa ikinci kez açmasın diye.
     */
    private fun obtainCacheDataSourceFactory(base: DataSource.Factory): CacheDataSource.Factory {
        cacheReadFactory?.let { return it }
        synchronized(cacheLock) {
            cacheReadFactory?.let { return it }
            val database = StandaloneDatabaseProvider(this)
            val cache =
                SimpleCache(
                    File(cacheDir, MEDIA_CACHE_DIR),
                    LeastRecentlyUsedCacheEvictor(MEDIA_CACHE_MAX_BYTES),
                    database,
                )
            val factory =
                CacheDataSource.Factory()
                    .setCache(cache)
                    .setUpstreamDataSourceFactory(base)
                    .setCacheWriteDataSinkFactory(CacheDataSink.Factory().setCache(cache))
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            mediaDatabase = database
            mediaCache = cache
            cacheReadFactory = factory
            return factory
        }
    }

    override fun onDestroy() {
        cancelWarmupRetry()
        stopWatchWrites()
        mainHandler.removeCallbacks(metricsTicker)
        fastSwitchClear()
        warmupExecutor.shutdownNow()
        PlaybackRuntime.publishMetrics(PlaybackRuntime.Metrics())
        recordResume()
        flushResume()
        // "Her ihtimale karşı": `stopSelf()`/sistem kaynaklı her ölüm yolu bildirimi
        // sahipsiz bırakmasın. `stopForeground` bugüne kadar yalnız ACTION_STOP
        // yollarındaydı (denetim `lifecycle.md` #4; kopya: NewPipe `PlayerService.cleanup()`).
        stopForeground(STOP_FOREGROUND_REMOVE)

        // Kuyruk süreçle birlikte ölür: yeniden başlatılan bir servis, kullanıcının
        // istemediği bir listeyi kendiliğinden sürdürmemeli.
        queue = null
        advancing = false

        PlaybackRuntime.installStopHook(null)
        // Süreç buradan sonra ölürse muhasebe kaybı süpervizörün flush aralığıyla sınırlı
        // (`Service.onDestroy` zaten süreç öldürülünce çağrılmaz).
        PlaybackRuntime.publishPlaying(isPlaying = false, channel = null)
        PlaybackRuntime.publishNowPlaying(null)
        PlaybackRuntime.publishPreparedQuality(null)
        PlaybackRuntime.publishPlayerFailure(null)

        session?.release()
        session = null
        player?.release()
        player = null
        preloadPlayer?.let { runCatching { it.release() } }
        preloadPlayer = null
        runCatching { mediaCache?.release() }
        mediaCache = null
        runCatching { mediaDatabase?.close() }
        mediaDatabase = null
        cacheReadFactory = null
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
            /** Kaynak künyesi: ön-yükleme oynatıcısı için aynı akıştan ikinci MediaSource kurulur. */
            val streams: VideoStreams,
            /** HLS yolu seçildiyse progresif yedek kaynağı (ADR-0017); yoksa `null`. */
            val fallbackSource: MediaSource? = null,
            val fallbackPath: SourcePath? = null,
            val startMs: Long,
            val channelId: ChannelId,
            val profileId: ProfileId,
            val title: String,
            val durationMs: Long,
            /** Menü için: seçilebilir kaliteler ve **şu an seçili** olan. */
            val options: List<VideoOption>,
            val selectedOption: String?,
            /** Canlı yayın mı (ticket 37): oynatma kuralları ve "yayın sona erdi" buna bağlı. */
            val isLive: Boolean,
        ) : Resolution

        class Failed(val outcome: PlaybackOutcome) : Resolution
    }

    private fun Resolution.toOutcome(): PlaybackOutcome = when (this) {
        is Resolution.Ready -> outcome
        is Resolution.Failed -> outcome
    }

    private fun resolveStreams(
        videoId: String,
        requestedStartMs: Long,
        /** Kalite seçeneği kimliği; `null` = kaynağın kendi seçimi (kalite değişimi değil). */
        option: String? = null,
        /** Hazırlama isteğinin başladığı an (monotonik) — `hazır_ms` logu için. */
        startedAtMs: Long,
    ): Resolution {
        // Profil **burada**, yani hazırlama anında yakalanır: oynatma sürerken yapılan
        // geçiş, sürmekte olan oynatmanın geçmiş satırını başka çocuğa yazmaz.
        val profile = PlaybackRuntime.watch.activeProfile()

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
            // **Kalite kimliği kapıya geri gider** (ADR-0001): seçenek listesi bir izin
            // belgesi değil. Kapı, istenen temsili seçtikten sonra aynı kanal sorusunu
            // yeniden sorar; bu yüzden kalite değiştirmek yeni bir içerik yolu açmaz.
            source.streams(VideoId(videoId), option)
        } catch (e: Exception) {
            // ContentDenied → Refused; diğer her şey → teknik sonuç. Tek ayrım noktası.
            return Resolution.Failed(PlaybackErrorClassifier.classifyThrowable(e))
        }
        // **Ön-ısınma** (2026-12-17): ilk bayt isteği burada, oynatıcı kaynağı kurarken
        // paralelde gider; oynatıcının ilk isteği host ısınmış olsun diye. Sonuç oynatmayı
        // etkilemez.
        warmFirstBytes(streams)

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

        // HLS yolu seçildiyse ve aynı yanıttan progresif adres geldiyse yedek kaynağı da
        // hazırla (oynatma sırasında HLS hatasına karşı tek seferlik düşüş — ADR-0017).
        // SABR yolu da tokens-free'de 60 s'de attestation hatasına takılır; aynı yanıttan
        // gelen itag 18 progresif adresi varsa HLS yoluyla aynı tek seferlik düşüş hazırdır.
        val fallback = if (
            built.path == SourcePath.HLS_VOD || built.path == SourcePath.SABR_VOD
        ) {
            streamSources!!.progressiveFallback(streams, item)
        } else {
            null
        }

        // İlk açılış gecikmesi: hazırlama isteğinden kaynak hazır olana kadar geçen monotonik
        // süre (logcat `EytbPlayback`). Yalnız sayı — adres/kimlik dışı gizlilik riski yok.
        val hazirMs = SystemClock.elapsedRealtime() - startedAtMs
        Log.i(
            TAG,
            "kaynak hazır: video=${LogRef.of(videoId)} path=${built.path} " +
                "itag video=${streams.video.itag} ses=${streams.audio.itag} " +
                // Dublaj izi sayısı (0/1 = tek ses; >1 = ayarlarda "Dublaj" seçimi var).
                "sesIz=${streams.audioTracks.size} " +
                "res=${streams.video.width}x${streams.video.height} codec=${streams.video.codecs} " +
                // Altyazı sayısı sonuç türünü değiştirmez (`PlaybackOutcome.SourcePath` tel
                // formatı sabit); teşhis için yalnız logda görünür: "altyazı neden yok".
                "subtitles=${streams.subtitles.size} " +
                // Kalite menüsünün kanıtı: kaç seçenek sunuldu ve hangisi seçili.
                "options=${streams.videoOptions.size} selected=${streams.selectedVideoOption} " +
                // **Canlı kanıtı** (ticket 37): cihazda "canlı gerçekten canlı yoldan mı
                // oynadı" sorusu bu iki alanla cevaplanıyor (log = kanıt, `dump` değil).
                "live=${streams.isLive} hls=${streams.liveHlsUrl != null} " +
                "hlsVod=${streams.hlsUrl != null} tek=${built.path == SourcePath.PROGRESSIVE_SINGLE} " +
                "yedek=${fallback?.path ?: "-"} hazır_ms=$hazirMs",
        )

        // **Canlı yayın** (ticket 37): kaydedilmiş bir konum yok, olmamalı da. Media3 canlı
        // pencerede varsayılan konumu (canlı uç) kendisi seçiyor; biz `C.TIME_UNSET`'i
        // "kaynağın kararı" olarak geçiyoruz (`setMediaSource(source, long)` sözleşmesi).
        // `START_FROM_RESUME` yorumlanmadığı için "dünkü yayının 1245. saniyesi" gibi bir
        // konum canlı yayına sızamıyor.
        //
        // `START_FROM_RESUME` (negatif) = bellekten/diskten bilinen konumdan devam. Açık bir
        // konum verilmişse o kazanır (kalite değişimi bu yolu kullanır — `QualitySwitch`).
        val startMs =
            if (streams.isLive) {
                C.TIME_UNSET
            } else {
                QualitySwitch.effectiveStartMs(
                    requestedMs = requestedStartMs,
                    resumeMs = PlaybackRuntime.watch.positionOf(profile, VideoId(videoId)),
                )
            }

        return Resolution.Ready(
            outcome = PlaybackOutcome.Prepared(videoId, built.path),
            source = built.source,
            streams = streams,
            fallbackSource = fallback?.source,
            fallbackPath = fallback?.path,
            startMs = startMs,
            // Kanal, yeniden kararın tek girdisi: oynatma boyunca saklanır.
            channelId = streams.channelId,
            profileId = profile,
            // Geçmiş satırının künyesi: başlık ve süre akıştan gelir, uydurulmaz.
            title = streams.title,
            durationMs = streams.durationSeconds * 1000L,
            options = streams.videoOptions,
            selectedOption = streams.selectedVideoOption,
            isLive = streams.isLive,
        )
    }

    /** Main thread'de yapılan kısım: oynatıcıya dokunan tek yer burası. */
    private fun install(
        videoId: String,
        resolution: Resolution,
        playWhenReady: Boolean,
        newPlayback: Boolean,
        /** Elle kalite/kodek değişiminde **uygulama anındaki** canlı konum (eski kaynak oynarken). */
        startPositionOverrideMs: Long? = null,
        /** Aynı videoda akıcı kaynak değişimi (elle kalite/kodek) — eski kare korunur, spinner yok. */
        smoothSwitch: Boolean = false,
    ): SessionResult {
        when (resolution) {
            is Resolution.Failed -> {
                // Hazırlama arızası (tek video) daha önce yalnız karta yansıyordu; artık
                // sayaç + ayrıntılı günlüğe de yazılır (2026-12-17). Politika reddi `null`dir.
                PlayerFailures.ofOutcome(resolution.outcome)?.let { failure ->
                    recordPlayerFailure(failure = failure, videoId = videoId)
                }
                return PlaybackOutcomes.encode(resolution.outcome)
            }

            is Resolution.Ready -> {
                applyResolution(
                    videoId = videoId,
                    resolution = resolution,
                    playWhenReady = playWhenReady,
                    newPlayback = newPlayback,
                    startPositionOverrideMs = startPositionOverrideMs,
                    fastHandover = smoothSwitch,
                )
                return PlaybackOutcomes.encode(resolution.outcome)
            }
        }
    }

    /** Oynatıcıya uygula; dönüş `false` = oynatıcı yok (teknik). */
    private fun applyResolution(
        videoId: String,
        resolution: Resolution.Ready,
        playWhenReady: Boolean = true,
        /**
         * Yeni oynatma mı (yeni video / kuyruk adımı), yoksa aynı videonun kalite değişimi mi?
         * Yeni oynatmada arka planda yalnız ses modu kapanır ve video izi açılır (ticket 84).
         */
        newPlayback: Boolean = true,
        /** Hızlı başlangıç → tercih geçişi / elle kalite değişiminde **canlı** konum. */
        startPositionOverrideMs: Long? = null,
        /**
         * Hızlı başlangıç → tercih geçişi ya da elle kalite/kodek değişimi mi? `true` ise kısa
         * yeniden hazırlama sırasında arayüz eski kareyi korur ve tampon göstergesini yakıp
         * söndürmez ([PlaybackRuntime.fastHandover]).
         */
        fastHandover: Boolean = false,
    ): Boolean {
        clearFastHandover()
        cancelPreloadOnly()
        val exoPlayer = player ?: return false
        if (fastHandover) {
            PlaybackRuntime.publishFastHandover(true)
            mainHandler.postDelayed(clearFastHandoverTask, FastStartPolicy.HANDOVER_MASK_TIMEOUT_MS)
        }
        // Yeni kaynak uygulanıyor: eski oynatmanın bekleyen ısınma tekrarı düşer.
        cancelWarmupRetry()

        if (newPlayback) {
            // **Oynatma başına** kural (ADR-0013): düğme kalıcı değil; her yeni video/oynatma
            // kapalı bayrakla ve açık video iziyle başlar.
            PlaybackRuntime.resetBackgroundAudio()
            exoPlayer.trackSelectionParameters =
                exoPlayer.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                    .build()
        }

        exoPlayer.setMediaSource(resolution.source, startPositionOverrideMs ?: resolution.startMs)
        exoPlayer.prepare()
        // **Oynatma isteği parametre**: hazırlama onu kendi başına "evet"e çevirmez.
        // Sabit `true` yazmak, duraklatılmış videoda kalite değiştiren kullanıcının
        // oynatmayı kendi eliyle başlatmasına yol açıyordu (`QualitySwitchPlayStateTest`).
        exoPlayer.playWhenReady = playWhenReady
        currentVideoId = videoId
        currentChannel = resolution.channelId
        currentProfile = resolution.profileId
        currentTitle = resolution.title
        currentDurationMs = resolution.durationMs
        currentIsLive = resolution.isLive
        currentOption = resolution.selectedOption
        currentPath = resolution.outcome.sourcePath
        currentFallbackSource = resolution.fallbackSource
        // Yeni öğe = yeni kare: önceki videonun "son sağlam karesi" bu videonun hata yoluna
        // sızamaz (P0). Kalite değişimi de buradan geçer: aynı video yeniden hazırlanınca
        // eski kare de atılır — yeniden hazırlanan oynatma kendi karesini yeniden kazanır.
        lastGoodFrame.forget()
        // "Listeye ekle" yüzeyi için künye: kanal kimliği burada, oynatıcı ekranında değil.
        PlaybackRuntime.publishNowPlaying(
            PlaybackRuntime.NowPlaying(
                videoId = videoId,
                channelId = resolution.channelId,
                title = resolution.title,
                durationMs = resolution.durationMs,
                isLive = resolution.isLive,
            ),
        )
        // Kalite menüsü: liste hazırlama sırasında zaten üretildi, arayüz ikinci bir
        // extraction yapmasın diye buradan yayınlanıyor (adres yok, yalnız kimlik/ölçü).
        PlaybackRuntime.publishPreparedQuality(
            PlaybackRuntime.PreparedQuality(
                videoId = videoId,
                options = resolution.options,
                selectedOption = resolution.selectedOption,
                sourcePath = resolution.outcome.sourcePath,
            ),
        )
        // Yeni kaynak = yeni kod çözücüler: önceki videonun çözücü adları istatistiğe sızmasın.
        videoDecoderName = null
        audioDecoderName = null
        publishRuntimeMetrics()
        // Yeni bir hazırlama = yeni bir umut: durdurma mandalı sıfırlanır.
        haltedFor = null
        // Ve arıza kartı kalkar: düzelmiş oynatmanın üstünde "İnternet yok" kalmamalı.
        PlaybackRuntime.publishPlayerFailure(null)
        PlaybackRuntime.publishPlaying(isPlayingNow, resolution.channelId)
        return true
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
                            .add(SessionCommand(Playback.ACTION_PREPARE_QUEUE, Bundle.EMPTY))
                            // Durdurma komutu da **açıkça ilan edilmeli**: Media3, ilan
                            // edilmemiş özel komutları sessizce düşürüyor — cihazda ölçüldü
                            // (2026-12-13): oynatma durdu ama bildirim kaldı, çünkü
                            // `sendCustomCommand(ACTION_STOP)` sunucuda hiç çalışmadı.
                            .add(SessionCommand(Playback.ACTION_STOP, Bundle.EMPTY))
                            .add(SessionCommand(Playback.ACTION_SET_SKIP_SILENCE, Bundle.EMPTY))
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
        ): ListenableFuture<SessionResult> = when (customCommand.customAction) {
            Playback.ACTION_SET_SKIP_SILENCE -> {
                // Yerleşik özellik: kendi ses işlememizi yazmıyoruz (Flow da böyle yapıyor).
                player?.skipSilenceEnabled = args.getBoolean(Playback.EXTRA_SKIP_SILENCE, false)
                Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            Playback.ACTION_PREPARE -> prepareSingle(args)
            Playback.ACTION_PREPARE_QUEUE -> prepareQueue(args)
            // Oynatıcı ekranından çıkıldı: oynatma durur, servis kapanır, bildirim gider.
            // Temizliğin gövdesi **tek**: [stopFunnel] (denetim P2).
            Playback.ACTION_STOP -> {
                stopFunnel("oynatıcıdan çıkış")
                Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            else -> Futures.immediateFuture(
                SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED),
            )
        }
    }

    /**
     * Hazırlama **nesli** — tek sayaç, **iki** hazırlama yolu ([PrepareGeneration]).
     *
     * Cihazda ölçülen hata (2026-12-13): hazırlık sırasında geri basılınca ses hemen
     * duruyordu ama 10 sn sonra **arka planda çalmaya başlıyordu** — `prepare` asenkron
     * olduğu için STOP onu iptal etmiyordu. Koruma o zaman yalnız tek videoya kondu ve
     * **kuyruk yolunda açık kaldı**: `prepareQueue` sayacı hiç artırmıyordu, `playQueueStep`
     * gelen çözümlemeyi nesil kontrolü olmadan uyguluyordu (denetim `player-core.md` #2).
     *
     * Artık iki yol da aynı sayacı kullanıyor; durdurmanın ([stopFunnel]) ilk işi onu
     * geçersiz kılmak.
     */
    private val prepareGeneration = PrepareGeneration()

    /**
     * Şu anki oynatmanın **seçili kalite kimliği** (yoksa `null`) — süresi dolmuş adres
     * yenilenirken aynı kaliteyle yeniden çözümlenir (ADR-0016).
     */
    private var currentOption: String? = null

    /**
     * Süresi dolmuş adres için otomatik yenilemenin **hangi nesilde denendiği** (ADR-0016).
     * Aynı nesilde ikinci kez denenmez: yenileme döngü değildir.
     */
    private var refreshedGeneration: Long? = null

    /** Şu anki kaynağın HLS yedeği (progresif itag 18); yoksa `null` (ADR-0017). */
    private var currentFallbackSource: MediaSource? = null

    /** HLS → progressive düşüşünün hangi nesilde denendiği (ADR-0017). */
    private var progressiveFallbackGeneration: Long? = null

    /** SABR reddedilip SABR'siz yeniden çözümlemenin yapıldığı nesil (nesil başına bir kez). */
    private var sabrRetryGeneration: Long? = null

    /** Oynatılan kaynağın yolu (`Resolution.Ready.outcome.sourcePath`); SABR reddi kararının girdisi. */
    private var currentPath: SourcePath? = null

    /** **Hızlı başlangıç sonrası tercih edilen kaynağa geçiş** bekleyen durum (ADR-0038). */
    private class FastSwitchState(
        val generation: Long,
        val videoId: String,
        val fastSelected: String?,
        val fastPath: SourcePath?,
    )

    private var fastSwitchState: FastSwitchState? = null

    /** Akıcı devir modu: hızlı başlangıç sonrası tercih ya da elle kalite/kodek seçimi. */
    private enum class PreloadMode {
        FAST_HANDOVER,
        MANUAL_QUALITY,
    }

    /**
     * **Hedef akışı mevcut akış oynamaya devam ederken ön-yükleme** (2026-12-17).
     * İkinci (sessiz) oynatıcı hedefi ortak önbelleğe indirir; mevcut akış ancak hedef
     * [FastStartPolicy.PRELOAD_AHEAD_MS] önüne kadar hazır olunca değiştirilir.
     */
    private class PendingPreload(
        val generation: Long,
        val videoId: String,
        val resolution: Resolution.Ready,
        val mode: PreloadMode,
        /** Ön-yükleme başlarken aktif kaynak: kullanıcı başka bir şeye geçtiyse iptal. */
        val expectOption: String?,
        val expectPath: SourcePath?,
        val fastState: FastSwitchState? = null,
    )

    private var pendingPreload: PendingPreload? = null
    private var preloadPollTask: Runnable? = null
    private var preloadStartedAtMs: Long = 0L
    private var preloadPlayer: ExoPlayer? = null
    private var mediaCache: SimpleCache? = null
    private var mediaDatabase: StandaloneDatabaseProvider? = null
    private var cacheReadFactory: CacheDataSource.Factory? = null
    private val cacheLock = Any()

    /** Geçiş maskesi zaman aşımı: `PlaybackRuntime.fastHandover` sonsuza dek açık kalmasın. */
    private val clearFastHandoverTask = Runnable { PlaybackRuntime.publishFastHandover(false) }

    /**
     * 403 ısınma tekrarının hangi nesilde denendiği (2026-12-16 ölçümü): aynı nesilde en
     * fazla bir kez; yeni hazırlama (yeni nesil) hakkı sıfırlar. Karar
     * [WarmupRetryPolicy]'de.
     */
    private var warmupRetriedGeneration: Long? = null

    /** Bekleyen ısınma tekrarı görevi — yeni hazırlama/durdurma/çıkışta iptal edilir. */
    private var warmupRetryTask: Runnable? = null

    /**
     * Tek video. Kuyruk varsa **bırakılır** (yoksa `STATE_ENDED` eski listeyi sürdürürdü);
     * kalite değişiminde (`option != null`) liste korunur.
     */
    private fun prepareSingle(args: Bundle): ListenableFuture<SessionResult> {
        // Yeni hazırlama bekleyen ısınma tekrarıyla yarışmamalı: önce iptal.
        cancelWarmupRetry()
        // Yeni hazırlama (kullanıcı kalite seçimi, tekrar dene, başka video) bekleyen
        // hızlı-başlangıç geçişini düşürür (ADR-0038).
        fastSwitchClear()
        val generation = prepareGeneration.begin()
        val videoId = args.getString(Playback.EXTRA_VIDEO_ID)
            ?: return Futures.immediateFuture(
                PlaybackOutcomes.encode(
                    PlaybackOutcome.Unavailable("istek video kimliği taşımıyor"),
                ),
            )
        // Cihaz kanıtı (ticket 40): "Tekrar dene" gerçekten **yeniden hazırlıyor** mu?
        // Kanıt bu satır: her hazırlama yeni bir nesil açar, art arda iki dokunuşta `nesil=`
        // iki kez artar. Oynatıcı yeniden kurulmaz — yalnız kaynak yeniden çözülür.
        Log.i(TAG, "hazırlama başladı video=${LogRef.of(videoId)} nesil=$generation")
        val startedAtMs = SystemClock.elapsedRealtime()

        // Kalite seçimi: kimlik, **yetki değil**; `streams()` içinde kapı yeniden karar verir.
        // `null` = kaynağın kendi seçimi (menü hiç açılmadı) — davranış eskisiyle aynı.
        val option = args.getString(Playback.EXTRA_VIDEO_OPTION_ID)

        // **Oynatma isteği istek anında yakalanır** (Flow `MediaLoader.kt:195-209`): yeniden
        // hazırlama oynatıcıyı yeniden kurar, ama kullanıcının "duraklat" kararı bu videoya
        // ait — kalite değişimi onu çalmaz. `playQueueStep` ve yeni video yolları varsayılanla
        // (`true`) çalışmaya devam eder.
        val playWhenReady =
            QualitySwitch.echoPlayWhenReady(
                currentlyPlaying = player?.playWhenReady ?: true,
                isQualityChange = option != null,
            )

        // **Kalite değişimi kuyruğu düşürmez**: aynı video yeniden hazırlanıyor, liste
        // ilerlemesi yerinde kalmalı. Yeni bir video hazırlamaksa (option == null) eski
        // liste bırakılır, yoksa `STATE_ENDED` başka bir listeyi sürdürürdü.
        if (option == null) {
            queue = null
            advancing = false
        }

        // **Hızlı başlangıç** (ADR-0038, ayarlardaki "Önce hızlı aç"): seçim yapılmamışsa önce
        // en hızlı açılan seçimle (H.264/≤480p; yedek yolda token istemeyen HLS) oynat;
        // tercih edilen kaynak arka planda çözülüp oynatma başlayınca aynı konumdan devralır.
        // Açık seçim (kalite menüsü) ve kapalı ayar eski tek adımlı yolu kullanır.
        val stagedFastStart = option == null && PlaybackRuntime.fastStartEnabled

        // IO'da çözümle, sonucu ana thread'de oynatıcıya uygula, sonra tamamla.
        val startMs = args.getLong(Playback.EXTRA_START_POSITION_MS, Playback.START_FROM_RESUME)
        val settled = SettableFuture.create<SessionResult>()
        ioExecutor.execute {
            fun resolveSafely(optionId: String?): Resolution =
                try {
                    resolveStreams(videoId, startMs, optionId, startedAtMs)
                } catch (e: Exception) {
                    Resolution.Failed(PlaybackErrorClassifier.classifyThrowable(e))
                }

            var usedFast = false
            val resolution: Resolution =
                if (stagedFastStart) {
                    val fastStartedAtMs = SystemClock.elapsedRealtime()
                    var fast = resolveSafely(VideoOption.FAST_START_ID)
                    if (fast is Resolution.Failed &&
                        fast.outcome is PlaybackOutcome.NetworkUnavailable
                    ) {
                        val firstMs = SystemClock.elapsedRealtime() - fastStartedAtMs
                        Log.i(
                            TAG,
                            "hızlı başlangıç ağ hatası (${firstMs}ms) — bir kez yeniden " +
                                "denenecek video=${LogRef.of(videoId)}",
                        )
                        fast = resolveSafely(VideoOption.FAST_START_ID)
                    }
                    if (fast is Resolution.Ready) {
                        usedFast = true
                        fast
                    } else {
                        // Hızlı seçim kurulamadı: sessiz düşme yok (2026-12-18); süre ve
                        // sonuç türü loglanır, tercih edilen (normal) çözümlemeye geçilir.
                        val fastMs = SystemClock.elapsedRealtime() - fastStartedAtMs
                        val kind = when ((fast as? Resolution.Failed)?.outcome) {
                            is PlaybackOutcome.NetworkUnavailable -> "ağ"
                            is PlaybackOutcome.SignInRequired -> "oturum"
                            is PlaybackOutcome.Unavailable -> "teknik"
                            is PlaybackOutcome.Refused -> "ret"
                            else -> "bilinmiyor"
                        }
                        Log.i(
                            TAG,
                            "hızlı başlangıç kaynağı çözülemedi: video=${LogRef.of(videoId)} " +
                                "süre=${fastMs}ms sonuç=$kind — tercih edilen çözümleniyor",
                        )
                        resolveSafely(null)
                    }
                } else {
                    resolveSafely(option)
                }

            mainHandler.post {
                // Nesil değiştiyse kullanıcı çıktı: sonucu **yükleme**, oynatıcıyı boşalt.
                if (!prepareGeneration.isCurrent(generation)) {
                    Log.i(TAG, "hazırlama düşürüldü (tek video, nesil=$generation)")
                    player?.stop()
                    player?.clearMediaItems()
                    settled.set(SessionResult(SessionResult.RESULT_SUCCESS))
                    return@post
                }
                // **Elle kalite/kodek değişimi** (2026-12-17): eski kaynak çözümleme boyunca
                // oynamaya devam etti; yeni kaynak tıklama anındaki eski konuma değil, **şu
                // anki canlı konuma** başlamalı (geri sarma/jump olmasın). Oynatma sürüyorsa
                // akıcı devir maskesi açılır (eski kare + spinner/ikon oynamaz).
                val exo = player
                val sameVideoLive =
                    option != null &&
                        currentVideoId == videoId &&
                        exo != null &&
                        exo.mediaItemCount > 0 &&
                        (exo.playbackState == Player.STATE_READY ||
                            exo.playbackState == Player.STATE_BUFFERING)
                val liveSwitchMs =
                    if (sameVideoLive) exo?.currentPosition?.coerceAtLeast(0L) else null
                // Kullanıcı çözümleme sürerken duraklat/oynat yaptıysa **şu anki** isteği koru;
                // tıklama anındaki bayrak eski kalırsa duraklatılan video kendiliğinden oynardı.
                val effectivePlayWhenReady =
                    if (sameVideoLive) exo?.playWhenReady ?: playWhenReady else playWhenReady
                if (liveSwitchMs != null) {
                    Log.i(
                        TAG,
                        "kalite geçişi: akıcı devir video=${LogRef.of(videoId)} " +
                            "konum=${liveSwitchMs}ms playWhenReady=$effectivePlayWhenReady",
                    )
                }
                // **Elle kalite/kodek değişimi — paralel ön-yükleme** (2026-12-17): eski
                // kaynak oynamaya devam ederken hedef akış ikinci oynatıcıyla ortak önbelleğe
                // indirilir; hazır olmadan eski akış bırakılmaz. SABR gibi önbelleklenemeyen
                // hedeflerde eski akıcı maske doğrudan uygulanır.
                if (liveSwitchMs != null && resolution is Resolution.Ready) {
                    val preloaded =
                        startPreload(
                            generation = generation,
                            videoId = videoId,
                            resolution = resolution,
                            mode = PreloadMode.MANUAL_QUALITY,
                        )
                    if (preloaded) {
                        settled.set(PlaybackOutcomes.encode(resolution.outcome))
                        return@post
                    }
                }
                // Başlangıç kararı `streams()` içinde, kapıda verildi: kapı kanal
                // allowlist, bütçe ve program penceresine birlikte bakar.
                val result = install(
                    videoId,
                    resolution,
                    effectivePlayWhenReady,
                    newPlayback = option == null,
                    startPositionOverrideMs = liveSwitchMs,
                    smoothSwitch = liveSwitchMs != null && effectivePlayWhenReady,
                )
                if (stagedFastStart && usedFast && resolution is Resolution.Ready) {
                    schedulePreferredAfterFast(
                        generation = generation,
                        videoId = videoId,
                        fast = resolution,
                    )
                }
                settled.set(result)
            }
        }
        return settled
    }

    /**
     * **Kuyruk** (ticket 21): yalnız kimlikler + başlangıç indeksi.
     *
     * Buradan sonra her öğe sırası geldiğinde [resolveStreams] ile **yeniden** çözülür,
     * yani kanal bu arada allowlist'ten çıkarıldıysa o öğe oynatılamaz ve atlanır.
     * Kuyruk "önceden onaylanmış" değil (ADR-0001).
     */
    private fun prepareQueue(args: Bundle): ListenableFuture<SessionResult> {
        cancelWarmupRetry()
        fastSwitchClear()
        val ids = args.getStringArrayList(Playback.EXTRA_QUEUE_IDS)
        val startIndex = args.getInt(Playback.EXTRA_QUEUE_START_INDEX, 0)
        if (ids.isNullOrEmpty() || startIndex !in ids.indices) {
            return Futures.immediateFuture(
                PlaybackOutcomes.encode(PlaybackOutcome.Unavailable("kuyruk boş")),
            )
        }

        val started = try {
            PlaybackQueue(ids.toList(), startIndex)
        } catch (e: IllegalArgumentException) {
            return Futures.immediateFuture(
                PlaybackOutcomes.encode(PlaybackOutcome.Unavailable("kuyruk geçersiz")),
            )
        }

        queue = started
        advancing = true
        // Kuyruk yolu **aynı** nesil sayacını kullanır (denetim P2): STOP bu damgayı
        // geçersiz kılar, IO'dan dönen ilk çözümleme oynatıcıya uygulanmaz.
        val generation = prepareGeneration.begin()
        val settled = SettableFuture.create<SessionResult>()
        playQueueStep(settled, generation)
        return settled
    }

    /**
     * Kuyruktaki imleçten itibaren oynatılabilir ilk öğeyi bul ve oynat.
     *
     * Karar [PlaybackQueue.step] içinde: yalnız `CHANNEL_NOT_ALLOWED` atlanır, teknik arıza
     * ve bütçe/pencere **durdurur** (brief §4 tablosu). Atlanan her öğe
     * [PlaybackRuntime.publishSkip] ile arayüze düşer — sessiz atlama yok.
     *
     * [settled] `null` = `STATE_ENDED` sonrası ilerleme (bekleyen istek yok, gerekçe
     * denetleyicilere `halt` ile yayınlanır).
     */
    private fun playQueueStep(settled: SettableFuture<SessionResult>?, generation: Long) {
        val cursor = queue
        if (cursor == null) {
            advancing = false
            settled?.set(PlaybackOutcomes.encode(PlaybackOutcome.Unavailable("kuyruk yok")))
            return
        }

        ioExecutor.execute {
            // `resolve` bir turda en fazla bir kez çağrılır; PLAY kararı hemen ardından
            // geldiği için tek yuvalı tutmak yeterli (çözümlemeyi iki kez yapmıyoruz).
            val stepStartedAtMs = SystemClock.elapsedRealtime()
            var last: Resolution? = null
            var lastRequestedVideoId: String? = null
            var lastSkip: DenyReason? = null
            val step = try {
                cursor.step(
                    resolve = { id ->
                        val resolution = resolveStreams(
                            id,
                            Playback.START_FROM_RESUME,
                            startedAtMs = stepStartedAtMs,
                        )
                        last = resolution
                        lastRequestedVideoId = id
                        resolution.toOutcome()
                    },
                    onSkip = { index, videoId, reason ->
                        lastSkip = reason
                        // Gerekçe de taşınıyor: "atlandı" cümlesi tek metin kaynağından
                        // (`refusalText`) yazılsın, ikinci bir cümle uydurulmasın.
                        PlaybackRuntime.publishSkip(
                            PlaybackRuntime.SkippedItem(videoId = videoId, index = index, reason = reason),
                        )
                    },
                )
            } catch (e: Exception) {
                QueueStep.Stop(PlaybackErrorClassifier.classifyThrowable(e))
            }

            mainHandler.post {
                advancing = false
                // Nesil değiştiyse kullanıcı çıktı (ya da yeni bir istek geldi): sonucu
                // **yükleme**, oynatıcıyı boşalt. Tek videodaki korumanın aynısı — kuyruk
                // yolunda yoktu ve çıkıştan sonra ses başlatabiliyordu (denetim P2).
                if (!prepareGeneration.isCurrent(generation)) {
                    Log.i(TAG, "hazırlama düşürüldü (kuyruk, nesil=$generation)")
                    player?.stop()
                    player?.clearMediaItems()
                    settled?.set(SessionResult(SessionResult.RESULT_SUCCESS))
                    return@post
                }
                when (step) {
                    is QueueStep.Play -> {
                        val resolution = last
                        val started =
                            resolution is Resolution.Ready && applyResolution(step.videoId, resolution)
                        val encoded =
                            if (started) {
                                PlaybackOutcomes.encode(resolution.outcome)
                            } else {
                                PlaybackOutcomes.encode(PlaybackOutcome.Unavailable("oynatıcı yok"))
                            }
                        settled?.set(encoded)
                        // Ön-hazırlama (ADR-0027): sıradaki öğenin akışını arka planda çöz —
                        // kapıdan geçen bir `streams()` çağrısı; sıra da karar da değişmez.
                        if (started) {
                            cursor?.peekAfterCurrent()?.let { next ->
                                PlaybackRuntime.prewarmOrNull()?.invoke(next)
                            }
                        }
                    }

                    is QueueStep.Stop -> {
                        val outcome = step.outcome
                        when {
                            // Liste bitti: hata değil. Son karede kalınır, yeniden
                            // başlatılmaz (`playWhenReady = false`).
                            outcome == null -> {
                                finishQueue()
                                settled?.set(
                                    PlaybackOutcomes.encode(
                                        PlaybackOutcome.Refused(
                                            lastSkip ?: DenyReason.CHANNEL_NOT_ALLOWED,
                                        ),
                                    ),
                                )
                            }
                            // İlk hazırlama: gerekçe yanıtla döner, kart ekranda çıkar.
                            settled != null -> {
                                pausePlayer()
                                PlayerFailures.ofOutcome(outcome)?.let { failure ->
                                    recordPlayerFailure(
                                        failure = failure,
                                        videoId = lastRequestedVideoId,
                                    )
                                }
                                settled.set(PlaybackOutcomes.encode(outcome))
                            }
                            // Biten videodan sonra: denetleyicilere yayınla (`halt`).
                            else -> halt(outcome)
                        }
                    }
                }
            }
        }
    }

    /** Liste bitti: oynatıcı son karede kalır, kendiliğinden yeniden başlamaz. */
    private fun finishQueue() {
        queue = null
        pausePlayer()
    }

    /** Bir sonraki öğeye geç — `STATE_ENDED`'dan, main thread'den çağrılır. */
    private fun advanceQueue() {
        val cursor = queue ?: return
        if (advancing) return
        if (!cursor.advance()) {
            finishQueue()
            return
        }
        cancelWarmupRetry()
        advancing = true
        // Sıradaki öğe **yeni bir istek değil**: süren hazırlığın nesli korunur, ama araya
        // giren bir durdurma (nesil artışı) bu adımı yine düşürür.
        playQueueStep(settled = null, generation = prepareGeneration.current())
    }

    // ------------------------------------------------------------------ oynatıcı olayları

    /**
     * Uygulama arka plana düşünce (ana ekran / başka uygulama) oynatmayı durduran niyet.
     *
     * `ACTION_STOP` iki yoldan gelir: (1) oynatıcı ekranından çıkış — özel komut,
     * (2) uygulamanın tamamı arka plana düşmesi — bu niyet. İkisi de aynı temizliği yapar.
     *
     * İleride "arka planda oynat" düğmesi eklenecek: o zaman bu niyet
     * `AppContainer.backgroundPlaybackAllowed` açıkken **gönderilmez**.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == Playback.ACTION_STOP) {
            stopFunnel("arka plan")
            return START_NOT_STICKY
        }
        return super.onStartCommand(intent, flags, startId)
    }

    /**
     * **Görev listesinden silme** (denetim `lifecycle.md` #1).
     *
     * Ürün kararı: arka planda oynatma yok — görev gittiyse ses de gider. Media3'ün
     * varsayılanı bunu **yapmıyor**: `onTaskRemoved` içinde `isPlaybackOngoing() &&
     * isAnySessionPlaying()` ise sessizce dönüyor (media3-session 1.11.1 bytecode), yani
     * önplanda çalan bir servisi swipe durdurmuyor. Bizim durdurmamız bu yüzden
     * `ProcessLifecycleOwner`'ın `ON_STOP` kenarına ve yutulan bir `startService`'e
     * bağlıydı; burada olayın kendisinde, servisin içinde veriliyor.
     *
     * `super.onTaskRemoved` **bilinçli olarak çağrılmıyor**: gövdesi yalnız "oynatmıyorsa
     * `pauseAllPlayersAndStopSelf()`" diyor, o da [stopFunnel]'ın bir alt kümesi. Aynı işi
     * iki yoldan yapmak ikinci bir durdurma yolu demek olurdu (kopya: Flow
     * `VideoPlayerService.onTaskRemoved` → `stop()` + `stopSelf()`).
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        // **Arka planda yalnız ses** açıkken görev kaldırma oynatmayı durdurmaz (ticket 84):
        // ses ekran kapalıyken/uygulama arka plandayken sürmeye devam eder. Kapalıyken
        // bugünkü davranış korunur.
        if (PlaybackRuntime.backgroundAudioActive) {
            Log.i(TAG, "görev kaldırıldı: arka planda ses açık, oynatma sürüyor")
            return
        }
        stopFunnel("görev kaldırıldı")
    }

    /**
     * **Durdurma hunisi — tek gövde, üç çağıran.**
     *
     * 1. [SessionCallback] `ACTION_STOP` — oynatıcı ekranından çıkış,
     * 2. [onStartCommand] `ACTION_STOP` — uygulama arka plana düştü,
     * 3. [onTaskRemoved] — görev listesinden silme.
     *
     * Denetim P2'nin sebebi buydu: temizlik üç yerde ayrı ayrı yazılıydı, üçüncüsü hiç
     * yoktu ve **kuyruk hiç boşaltılmıyordu**. Sıra upstream'lerle aynı
     * (`AbstractPlayerService.kt:493-522`): **önce konum, sonra `stop()`.**
     */
    private fun stopFunnel(reason: String) {
        // Bekleyen ısınma tekrarı (varsa) durdurmayla birlikte iptal edilir.
        cancelWarmupRetry()
        fastSwitchClear()
        // 1. Süren hazırlık: tek sayaç, iki hazırlama yolu. IO'dan dönen sonuç artık düşer.
        prepareGeneration.invalidate()
        // 2–4. Sıra tek yerde: [StopFunnel] (karar tablosu `StopFunnelTest`). Konum, oynatıcı
        //    durmadan **önce** yazılır. Sonra yazmak `stop()` + `clearMediaItems()` sonrası
        //    tanımsız bir konuma bakmak olurdu (`lifecycle.md` #2).
        StopFunnel(
            recordPosition = {
                stopWatchWrites()
                recordResume()
                flushResume()
            },
            stopPlayer = {
                // Oynatıcı durur, medya boşalır. **Kuyruk da boşalır**: `queue` kalsaydı
                // gecikmiş bir `STATE_ENDED` (ya da yeniden hazırlama) eski listeyi sürdürürdü.
                player?.stop()
                player?.clearMediaItems()
                queue = null
                advancing = false
                // Duran oynatmanın karesi kalmasın: sonraki hazırlama sıfırdan başlar.
                lastGoodFrame.forget()
            },
            teardown = {
                // Kalite listesi oynatmayla yaşar: duran oynatmanın menüsü olmaz.
                PlaybackRuntime.publishPreparedQuality(null)
                // İstatistik sayfası da oynatmayla yaşar: durmuş oynatmanın sayaçları kalmasın.
                PlaybackRuntime.publishMetrics(PlaybackRuntime.Metrics())
                // Arıza kartı da oynatmayla yaşar: çıkıştan sonra açılan ekranda eski hata
                // görünmesin.
                PlaybackRuntime.publishPlayerFailure(null)
                // Arka planda yalnız ses modu oynatmayla yaşar: duran oynatmanın düğmesi olmaz.
                PlaybackRuntime.resetBackgroundAudio()
                // SABR reddi durumu da oynatmayla yaşar: sonraki video kendi kararını verir.
                currentPath = null
                sabrRetryGeneration = null
                // Bildirim foreground servisin malı: `STATE_NONE` ile oturum susar ama
                // bildirim `stopForeground` olmadan kalır (cihazda ölçüldü, 2026-12-13).
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            },
        ).run()
        Log.i(TAG, "durdurma hunisi: $reason")
    }

    /**
     * Medya yoksa **bildirim de yok**.
     *
     * Ürün kararı: oynatıcı ekranından çıkılınca oynatma durur (arka planda ses yok). Ama
     * Media3 bildirimi `FOREGROUND_SERVICE|NO_CLEAR` ile yayınlıyor ve oynatıcı `IDLE`'a
     * düşünce yeniden gönderiyordu — cihazda ölçüldü (2026-12-13): çıkıştan sonra bildirim
     * kalıyordu. Medya öğesi kalmadıysa süper çağrılmaz; bildirim yayınlanmaz.
     */
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        val p = player
        if (p == null || p.mediaItemCount == 0 || p.currentMediaItem == null) return
        super.onUpdateNotification(session, startInForegroundRequired)
    }

    private inner class PlayerListener : Player.Listener {

        override fun onPlaybackStateChanged(playbackState: Int) {
            // Hızlı başlangıç geçişi tamamlandı: arayüz artık dürüst durumu görsün.
            if (playbackState == Player.STATE_READY && PlaybackRuntime.fastHandover) clearFastHandover()
            if (playbackState == Player.STATE_ENDED) {
                // Bitti: satır **silinmez**, konumu süreye çekilir.
                //
                // "Tekrar izle" kuralı `≤ %90` olduğu için satır şeritten kendiliğinden
                // düşer ama **geçmişte kalır** (ticket 12). Eskiden burada `clear` vardı:
                // bitti diye konumu silmek geçmişi de silmek olurdu.
                //
                // `mediaId` karşılaştırması savunmacı: Media3 geri çağrıları looper üzerinden
                // sıraya girer, dolayısıyla **eski** videonun ENDED'i yeni bir hazırlamadan
                // sonra gelebilir.
                val ended = player?.currentMediaItem?.mediaId
                // Aynı video **yeniden** hazırlandığında eski oynatmanın ENDED'i yeni
                // oynatmanın üstüne düşebilir (medya kimliği aynı!). O durumda satırı
                // bitirmek, yeni oynatmayı anında bitmiş göstermek olurdu.
                //
                // Koruma **oynatıcının o anki** hâline bakar, `isPlayingNow` kopyasına
                // değil: cihazda ölçüldü (2026-12-13) — gerçek bitişte ENDED geri çağrısı
                // `onIsPlayingChanged(false)`'dan **önce** geliyor, yani kopya hâlâ `true`
                // idi ve bitirme hiç çalışmıyordu (video şeritte kalıyordu).
                val exoPlayer = player
                val actuallyEnded =
                    exoPlayer != null &&
                        exoPlayer.playbackState == Player.STATE_ENDED &&
                        !exoPlayer.isPlaying
                if (actuallyEnded && (ended == null || ended == currentVideoId)) {
                    val video = currentVideoId

                    // **Canlı yayın bitti** (ticket 37): tek cümle + oynatma durur.
                    //
                    // Neden ayrı dal: canlı pencerenin sonu bir "video sonu" değil, *yayının*
                    // sonudur. Kaydın bitişindeki davranış (satırı bitir, `Replay` ikonu,
                    // kuyrukta sıradaki) burada yanlış olurdu: tekrar oynatılacak bir kayıt
                    // yok, ve kuyrukta sıradaki öğeye geçmek, çocuğun izlediği yayın
                    // bitti diye başka bir videoya atlamak demekti (otomatik oynatma yasak).
                    if (currentIsLive) {
                        Log.i(TAG, "CANLI: yayın sona erdi video=${video?.let { LogRef.of(it) } ?: "-"}")
                        currentChannel = null
                        currentProfile = null
                        PlaybackRuntime.publishPlaying(isPlaying = false, channel = null)
                        PlaybackRuntime.publishNowPlaying(null)
                        if (video != null) {
                            PlaybackRuntime.publishLiveEnded(PlaybackRuntime.LiveEnded(video))
                        }
                        // Oynatma durur: son karede donmuş bir yayın bırakılmaz.
                        pausePlayer()
                        // `currentIsLive` **true kalıyor**: `stopFunnel` içindeki son
                        // `recordResume()` çağrısı canlı için de yutulsun (canlı yayın izleme
                        // geçmişine "yarıda kalan" satırı yazmaz — bkz. `recordResume`).
                        stopFunnel("canlı yayın sona erdi")
                        currentIsLive = false
                        return
                    }

                    // Oynatma başlarken satır zaten yazıldı (aşağıda, `onIsPlayingChanged`),
                    // yani `markFinished` satırı bulur; bulamazsa hiçbir şey uydurmaz.
                    val profile = currentProfile
                    if (profile != null && video != null) {
                        PlaybackRuntime.watch.markFinished(profile, VideoId(video))
                    }
                    currentChannel = null
                    currentProfile = null
                    PlaybackRuntime.publishPlaying(isPlaying = false, channel = null)
                    PlaybackRuntime.publishNowPlaying(null)
                    // **Kuyruk** (ticket 21): liste varsa sıradaki öğeye geç. Atlanacaksa
                    // kararı `PlaybackQueue.step` verir ve gerekçeyi yayınlar. `advancing`
                    // mandalı, aynı ENDED'in iki kez ilerletmesini engeller (brief §6 risk 2).
                    // Biten videonun karesi kalmasın: liste yoksa sıradaki hazırlama gelmeyecek,
                    // kalan kare sonraki videonun hatasına "bitmiş" yazabilirdi.
                    lastGoodFrame.forget()
                    // **Arka planda yalnız ses** (ticket 84, ADR-0013): video bitince oynatma
                    // durur, bildirim kalkar; otomatik oynatma/kuyruk ilerlemesi yoktur.
                    if (PlaybackRuntime.backgroundAudioActive) {
                        stopFunnel("video bitti")
                    } else {
                        advanceQueue()
                    }
                }
            }
            Log.i(TAG, "state=$playbackState position=${player?.currentPosition ?: -1}")
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                // Başlarken **hemen** yaz: bir satır ancak varsa bitirilebilir, ve süreç
                // 10 saniyeden önce ölürse konum hiç kaybolmasın.
                recordResume()
                startWatchWrites()
            } else {
                stopWatchWrites()
                // Duraklamada konumu yaz — ve **diske düşür**: uygulama burada arka plana
                // itilebilir, kuyruktaki satır o zaman uçardı.
                recordResume()
                flushResume()
            }

            isPlayingNow = isPlaying

            // Durum yayını: `:app`'in süpervizörü arka planda ses çalarken de sayması
            // gerektiği için "oynatma sürüyor mu, hangi kanaldan" bilgisi uygulamaya gider.
            // Ölçüm ve karar orada; burada yalnızca rapor var.
            PlaybackRuntime.publishPlaying(isPlaying, currentChannel)

            Log.i(
                TAG,
                "isPlaying=$isPlaying channel=${currentChannel?.let { LogRef.of(it.value) } ?: "-"}",
            )
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                recordResume()
                // Arama **bedava**: konum sıçrar, duvar saati sıçramaz. Muhasebeye hiçbir
                // süre girmez — ölçüm artık `:app`'te ve orada da konum okunmuyor.
                Log.i(
                    TAG,
                    "seek ${oldPosition.positionMs}→${newPosition.positionMs}ms (fatura kesilmez)",
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            clearFastHandover()
            cancelPreloadOnly()
            // **Önce kaydet, sonra bildir** (parity #10). Sıra tersine dönerse hata kartı
            // "tekrar dene" der ama konum yazılmamıştır: çocuk 14. dakikadan 0'a döner.
            // Kopya (fikir): NewPipe `Player.java:1555-1560` — `saveStreamProgressState()`
            // `onPlayerError`'ın ilk işi. Karar [PlaybackResumePolicy.writeOnError]'da.
            recordResumeOnError()

            val httpStatus = httpStatusOf(error)
            // **Isınma tekrarı** (2026-12-16 ölçümü): taze googlevideo adresi yeni hostta
            // ilk istekte 403 dönebilir, birkaç saniye sonra aynı adres 206 verir. URL'yi
            // hemen yenilemek yerine aynı çözülmüş medya kısa bir gecikmeyle bir kez
            // yeniden denenir. Döngü yoktur: nesil başına bir kez; ikinci hata URL
            // yenilemeye (ADR-0016) düşer.
            if (
                WarmupRetryPolicy.shouldWarmupRetry(
                    httpStatus = httpStatus,
                    isLive = currentIsLive,
                    generation = prepareGeneration.current(),
                    retriedGeneration = warmupRetriedGeneration,
                ) && scheduleWarmupRetry(httpStatus, error)
            ) {
                return
            }

            // **Süresi dolmuş adres** (ADR-0016): uzun duraklatmadan sonra imza süresi dolar
            // (403/404/410). Tek seferlik yeniden çözümleme aynı konum ve kaliteyle devam
            // eder; kullanıcıya kart gösterilmez. Döngü yoktur: `UrlRefreshPolicy` bir
            // nesilde bir kez der; yenilenen akış da hata verirse aşağıdaki kart çıkar.
            // **SABR reddi** (2026-12-16 ölçümü): bazı videolarda SABR sunucusu hiç medya
            // vermiyor; okuyucu `sabr: …` hatası fırlatır. Aynı video, aynı kapıdan,
            // **SABR'siz** (HLS/doğrudan en iyi aday) bir kez yeniden çözümlenir. Döngü yoktur:
            // nesil başına bir kez; o da başarısızsa URL yenileme → progressive → kart.
            if (tryResolveWithoutSabr(error)) return

            if (tryRefreshExpiredStreams(httpStatus)) return

            // **HLS → progressive düşüşü** (ADR-0017): HLS yolu seçiliyken oynatma hatası
            // alınırsa (adres süresi dolmadığı için yukarıdaki yenilemeye girmeyen ya da
            // yenilemenin de başarısız olduğu durum) aynı yanıttan gelen progresif itag 18'e
            // bir kez düşülür. Döngü yoktur; o da başarısızsa kart çıkar.
            if (tryProgressiveFallback()) return

            // Buradan `Refused` üretilemez: eşleyici yalnızca iki teknik sonuç bilir.
            val outcome = PlaybackErrorClassifier.classify(
                error.errorCode,
                httpStatus,
                error.errorCodeName,
            )

            // **Sessiz hata yok** (ticket 40): kart için Türkçe metin + (kodek arızasında)
            // denenecek bir alt basamak. Kalite listesi hazırlamada üretildi, burada
            // yalnız okunuyor — ikinci bir extraction yok.
            val quality = PlaybackRuntime.qualityOf(currentVideoId)
            val failure = PlayerFailures.of(
                errorCode = error.errorCode,
                httpStatus = httpStatus,
                errorCodeName = error.errorCodeName,
                lowerOption = PlayerFailures.nextLowerOption(
                    options = quality?.options.orEmpty(),
                    selectedOption = quality?.selectedOption,
                ),
            )
            // Haftalık sayaç + ayrıntılı arıza günlüğü (2026-12-17): tür, video, başlık,
            // kaynak yolu, kalite, konum ve teknik ayrıntı raporda görünür. Eşleme yukarıda
            // yapıldı; burada yalnız hazır sonucu yazıyoruz (ikinci sınıflandırma yok).
            recordPlayerFailure(
                failure = failure,
                videoId = currentVideoId,
                title = currentTitle,
                sourcePath = currentPath,
                option = quality?.selectedOption,
                positionMs = player?.currentPosition?.coerceAtLeast(0L),
            )
            // Log satırı cihaz kanıtının dayanağı: tür Türkçe metne değil, buraya yazılır.
            // Ham istisna metni imzalı adres taşıyabilir: yalnız sınıf + gizlenmiş özet yazılır.
            Log.e(
                TAG,
                "OYNAMA HATASI: tur=${failure.kind} " +
                    "video=${currentVideoId?.let { LogRef.of(it) } ?: "-"} " +
                    "nesil=${prepareGeneration.current()} | ${LogRef.redact(outcome.toString())} " +
                    "(${error.errorCodeName}) | sebep=${error.javaClass.simpleName}: " +
                    LogRef.redact(error.message.orEmpty()),
            )
            PlaybackRuntime.publishPlayerFailure(
                PlaybackRuntime.PlayerFailureNotice(
                    videoId = currentVideoId.orEmpty(),
                    failure = failure,
                ),
            )
            // **Otomatik yeniden deneme YOK** (ticket 40 kuralı): her deneme kullanıcı
            // dokunuşuyla olur; arka planda süren bir döngü günlük bütçeyi boşa yakardı.
            // Tek istisna yukarıdaki **süresi dolmuş adres** yenilemesidir (ADR-0016):
            // tek seferliktir, döngü değildir ve kapıdan geçer.
            pausePlayer()
        }
    }

    // ------------------------------------------------------------------ zorunlu durdurma

    /**
     * **403 ısınma tekrarı** — hata sonrası aynı zaten çözülmüş medyayı kısa gecikmeyle
     * bir kez yeniden hazırlar. `false` = planlanamadı (oynatıcı/video yok), çağıran
     * doğrudan URL yenilemeye geçer.
     *
     * Bekleyen görev nesil + video kimliği denetler; yeni hazırlama, durdurma, kalite
     * değişimi ve çıkış [cancelWarmupRetry] ile iptal eder — yeni `prepare()` ile yarışmaz.
     * Konum son sağlam kareden geri yüklenir; log yalnız `LogRef` taşır (adres yok).
     */
    private fun scheduleWarmupRetry(httpStatus: Int?, error: PlaybackException): Boolean {
        val videoId = currentVideoId ?: return false
        val exoPlayer = player ?: return false
        cancelWarmupRetry()
        val generation = prepareGeneration.current()
        warmupRetriedGeneration = generation
        val wasPlaying = exoPlayer.playWhenReady
        val startMs = lastGoodFrame.frameFor(videoId)?.positionMs ?: exoPlayer.currentPosition.coerceAtLeast(0L)
        val retry = Runnable {
            warmupRetryTask = null
            if (!prepareGeneration.isCurrent(generation) || currentVideoId != videoId) return@Runnable
            val p = player ?: return@Runnable
            Log.i(
                TAG,
                "ısınma tekrarı: video=${LogRef.of(videoId)} nesil=$generation http=$httpStatus " +
                    "konum=${startMs}ms durum=${error.errorCodeName}",
            )
            p.seekTo(startMs)
            p.prepare()
            p.playWhenReady = wasPlaying
        }
        warmupRetryTask = retry
        mainHandler.postDelayed(retry, WarmupRetryPolicy.WARMUP_RETRY_DELAY_MS)
        Log.i(
            TAG,
            "ısınma tekrarı planlandı: video=${LogRef.of(videoId)} nesil=$generation http=$httpStatus " +
                "gecikme=${WarmupRetryPolicy.WARMUP_RETRY_DELAY_MS}ms",
        )
        return true
    }

    /** **Ön-ısınma** — arka planda ilk baytları ister (`StreamWarmup`); hata yutulur, yalnız log. */
    private fun warmFirstBytes(streams: VideoStreams) {
        val target = StreamWarmup.target(streams) ?: return
        warmupExecutor.execute {
            val outcome = StreamWarmup.warm(target, USER_AGENT)
            Log.i(TAG, "ön-ısınma: video=${LogRef.of(streams.videoId.value)} hedef=${target.label} $outcome")
        }
    }


    /** Bekleyen ısınma tekrarını iptal eder (yeni hazırlama/durdurma/çıkış). */
    private fun cancelWarmupRetry() {
        warmupRetryTask?.let { mainHandler.removeCallbacks(it) }
        warmupRetryTask = null
    }

    /**
     * **Süresi dolmuş akış adresini yenile** (ADR-0016) — `onPlayerError`'dan (main thread).
     *
     * Karar [UrlRefreshPolicy.shouldRefresh]'de: yalnız HTTP 403/404/410, canlı değil ve aynı
     * hazırlama neslinde ilk kez. Yeniden çözümleme **kapıdan** geçer (`resolveStreams` →
     * gated `streams()`): bütçe/pencere/allowlist bu arada değiştiyse onların kararına uyar
     * (ret → [halt]). Başarılıysa aynı video, aynı kalite ([currentOption]) ve son sağlam
     * karedeki konumdan devam eder; kullanıcıya hata kartı gösterilmez.
     */
    private fun tryRefreshExpiredStreams(httpStatus: Int?): Boolean {
        cancelWarmupRetry()
        val videoId = currentVideoId ?: return false
        if (!UrlRefreshPolicy.shouldRefresh(
                httpStatus = httpStatus,
                isLive = currentIsLive,
                generation = prepareGeneration.current(),
                refreshedGeneration = refreshedGeneration,
            )
        ) {
            return false
        }
        val option = currentOption
        val wasPlaying = player?.playWhenReady == true
        val startMs = lastGoodFrame.frameFor(videoId)?.positionMs ?: Playback.START_FROM_RESUME
        val token = prepareGeneration.begin()
        refreshedGeneration = token
        Log.i(
            TAG,
            "URL yenileme: video=${LogRef.of(videoId)} nesil=$token http=$httpStatus konum=${startMs}ms",
        )
        reResolveAsync(
            videoId = videoId,
            startMs = startMs,
            option = option,
            playWhenReady = wasPlaying,
            token = token,
            droppedLog = "URL yenileme düşürüldü (nesil=$token)",
            successLog = "URL yenileme başarılı: video=${LogRef.of(videoId)}",
        )
        return true
    }

    /**
     * **SABR reddedildi → SABR'siz yeniden çözümleme** — `onPlayerError`'dan (main thread).
     *
     * Karar [SabrFailurePolicy.shouldResolveWithoutSabr]: yol SABR, hata okuyucunun
     * (`sabr: …`), canlı değil ve aynı hazırlama neslinde ilk kez. Yenileme **kapıdan** geçer
     * ve [VideoOption.NO_SABR_ID] ister: kaynak aynı yanıtın HLS/doğrudan adaylarından en
     * iyisini seçer (360p progressive yedeğinden iyi). Kaynağa da reddi bildirilir
     * (`noteStreamFailure`): aynı video bir sonraki açılışta token için SABR'e yönlenmez.
     * Konum son sağlam kareden; kare yoksa depodaki kaldığı yerden.
     */
    private fun tryResolveWithoutSabr(error: PlaybackException): Boolean {
        cancelWarmupRetry()
        val videoId = currentVideoId ?: return false
        if (!SabrFailurePolicy.shouldResolveWithoutSabr(
                path = currentPath,
                isSabrFailure = SabrFailurePolicy.isSabrFailure(error),
                isLive = currentIsLive,
                generation = prepareGeneration.current(),
                retriedGeneration = sabrRetryGeneration,
            )
        ) {
            return false
        }
        PlaybackRuntime.contentSourceOrNull()
            ?.noteStreamFailure(VideoId(videoId), SabrFailurePolicy.FAILURE_PATH)
        val wasPlaying = player?.playWhenReady == true
        val startMs = lastGoodFrame.frameFor(videoId)?.positionMs ?: Playback.START_FROM_RESUME
        val token = prepareGeneration.begin()
        sabrRetryGeneration = token
        Log.i(
            TAG,
            "SABR reddedildi → SABR'siz yeniden çözümleme: video=${LogRef.of(videoId)} " +
                "nesil=$token konum=${startMs}ms",
        )
        reResolveAsync(
            videoId = videoId,
            startMs = startMs,
            option = VideoOption.NO_SABR_ID,
            playWhenReady = wasPlaying,
            token = token,
            droppedLog = "SABR'siz çözümleme düşürüldü (nesil=$token)",
            successLog = "SABR'siz çözümleme başarılı: video=${LogRef.of(videoId)}",
        )
        return true
    }

    /** Bekleyen hızlı-başlangıç/elle geçiş ön-yüklemesini iptal eder (yeni hazırlama, durdurma, çıkış). */
    private fun fastSwitchClear() {
        cancelPreloadOnly()
        fastSwitchState = null
        clearFastHandover()
    }

    /** Yalnız ön-yükleme görevini ve sessiz oynatıcıyı durdurur; hızlı-başlangıç durumuna dokunmaz. */
    private fun cancelPreloadOnly() {
        preloadPollTask?.let { mainHandler.removeCallbacks(it) }
        preloadPollTask = null
        pendingPreload = null
        preloadPlayer?.let { standby ->
            runCatching {
                standby.stop()
                standby.clearMediaItems()
                standby.playWhenReady = false
            }
        }
    }

    /** Geçiş maskesini ve zaman aşımı görevini temizler; normal oynatmayı etkilemez. */
    private fun clearFastHandover() {
        mainHandler.removeCallbacks(clearFastHandoverTask)
        if (PlaybackRuntime.fastHandover) PlaybackRuntime.publishFastHandover(false)
    }

    /**
     * Hedef akışı önbelleğe indirecek **sessiz ikinci oynatıcı**. Oturuma/arayüze bağlı
     * değildir; ses odağı istemez (`handleAudioFocus=false`), sesi 0'a kısıktır, kısa tamponla
     * (2–12 sn) yalnız hedefi önbelleğe yazacak kadar ilerler. İlk ihtiyaçta kurulur, servis
     * ölünce bırakılır.
     */
    private fun ensurePreloadPlayer(): ExoPlayer {
        preloadPlayer?.let { return it }
        val standby =
            ExoPlayer.Builder(this, LegacySubtitleRenderersFactory(this))
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    /* handleAudioFocus= */ false,
                )
                .setHandleAudioBecomingNoisy(false)
                // **30 sn tampon hedefi**: yavaş açılan/kaydırmalı SABR hedefte sessiz
                // oynatıcı aktif akışın önüne geçebilsin diye geniş; hızlı HTTP hedeflerinde
                // gereken `PRELOAD_AHEAD_MS` dolar dolmaz geçiş yapılır (fazla veri boşa
                // gitmez: önbellekte kalır ve aktif oynatıcı oradan okur).
                .setLoadControl(
                    DefaultLoadControl.Builder()
                        .setBufferDurationsMs(5_000, 30_000, 500, 1_000)
                        .setPrioritizeTimeOverSizeThresholds(true)
                        .build(),
                )
                .build()
        standby.volume = 0f
        preloadPlayer = standby
        return standby
    }

    /**
     * **Hedef akışı mevcut akış oynamaya devam ederken ön-yükle** (2026-12-17).
     * Kaynak aynı `StreamSources` (önbellekli DataSource) ile ikinci kez kurulur; sessiz
     * oynatıcı aktif konumdan başlar ve ortak önbelleğe yazar. Başarılıysa aktif akış
     * [finishPreloadReady] gelene kadar hiç dokunulmadan oynamaya devam eder.
     */
    private fun startPreload(
        generation: Long,
        videoId: String,
        resolution: Resolution.Ready,
        mode: PreloadMode,
        fastState: FastSwitchState? = null,
    ): Boolean {
        // Canlı yayında ön-yükleme yok (tek HLS yolu). SABR özel POST akışı ortak HTTP
        // önbelleğini kullanamaz; zaman tabanlı seek ile doğrudan akıcı maske yolundan
        // geçilir (2026-12-17: bayt onbellegi yerine SabrSeekPosition).
        if (resolution.isLive || resolution.streams.sabr != null) return false
        val active = player ?: return false
        val sources = streamSources ?: return false
        val item =
            MediaItem.Builder()
                .setMediaId(videoId)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(resolution.title).build())
                .build()
        val source =
            try {
                sources.build(resolution.streams, item).source
            } catch (e: Exception) {
                Log.w(
                    TAG,
                    "ön-yükleme kaynağı kurulamadı: video=${LogRef.of(videoId)} " +
                        "${e.javaClass.simpleName}",
                )
                return false
            }
        cancelPreloadOnly()
        val standby = ensurePreloadPlayer()
        val startPos = active.currentPosition.coerceAtLeast(0L)
        pendingPreload =
            PendingPreload(
                generation = generation,
                videoId = videoId,
                resolution = resolution,
                mode = mode,
                expectOption = currentOption,
                expectPath = currentPath,
                fastState = fastState,
            )
        preloadStartedAtMs = SystemClock.elapsedRealtime()
        runCatching {
            standby.stop()
            standby.clearMediaItems()
            standby.volume = 0f
            standby.playbackParameters = active.playbackParameters
            standby.setMediaSource(source, startPos)
            standby.playWhenReady = true
            standby.prepare()
        }.onFailure {
            Log.w(TAG, "ön-yükleme başlatılamadı: video=${LogRef.of(videoId)} ${it.javaClass.simpleName}")
            cancelPreloadOnly()
            return false
        }
        Log.i(
            TAG,
            "ön-yükleme başladı: video=${LogRef.of(videoId)} " +
                "hedef=${resolution.outcome.sourcePath}/${resolution.selectedOption} " +
                "konum=${startPos}ms mod=$mode",
        )
        schedulePreloadPoll()
        return true
    }

    private fun schedulePreloadPoll() {
        preloadPollTask?.let { mainHandler.removeCallbacks(it) }
        val task =
            Runnable {
                preloadPollTask = null
                pollPreload()
            }
        preloadPollTask = task
        mainHandler.postDelayed(task, FastStartPolicy.SWITCH_POLL_MS)
    }

    /**
     * Sessiz oynatıcının durumunu yoklar: hedef `READY` ve **aktif konumun önünde**
     * [FastStartPolicy.PRELOAD_AHEAD_MS] önbelleğe yazılmışsa mevcut akış bırakılır.
     * Hata/zaman aşımında hızlı başlangıçta mevcut akış kalır; elle seçimde seçilen kalite
     * doğrudan akıcı maskeyle uygulanır.
     */
    private fun pollPreload() {
        val pending = pendingPreload ?: return
        val active = player
        val standby = preloadPlayer
        if (active == null || standby == null) {
            finishPreloadFailure(pending, "oynatıcı yok")
            return
        }
        if (!prepareGeneration.isCurrent(pending.generation) || currentVideoId != pending.videoId) {
            cancelPreloadOnly()
            return
        }
        if (pending.mode == PreloadMode.FAST_HANDOVER) {
            val fs = pending.fastState
            if (fs == null ||
                fastSwitchState !== fs ||
                currentOption != fs.fastSelected ||
                currentPath != fs.fastPath ||
                currentIsLive
            ) {
                fastSwitchClear()
                return
            }
        } else if (currentOption != pending.expectOption || currentPath != pending.expectPath || currentIsLive) {
            cancelPreloadOnly()
            return
        }
        val activePos = active.currentPosition.coerceAtLeast(0L)
        val error = standby.playerError
        val bufferedAhead = standby.bufferedPosition - activePos
        val verdict =
            FastStartPolicy.preloadVerdict(
                standbyReady =
                    standby.playbackState == Player.STATE_READY ||
                        standby.playbackState == Player.STATE_ENDED,
                hasError = error != null,
                bufferedAheadMs = bufferedAhead,
                waitedMs = SystemClock.elapsedRealtime() - preloadStartedAtMs,
            )
        when (verdict) {
            FastStartPolicy.PreloadVerdict.WAIT -> schedulePreloadPoll()
            FastStartPolicy.PreloadVerdict.READY ->
                finishPreloadReady(pending, active, activePos, bufferedAhead.coerceAtLeast(0L))
            FastStartPolicy.PreloadVerdict.FAILED ->
                finishPreloadFailure(pending, "hata=${error?.errorCodeName ?: "?"}")
            FastStartPolicy.PreloadVerdict.TIMEOUT ->
                finishPreloadFailure(pending, "zaman aşımı ${FastStartPolicy.PRELOAD_TIMEOUT_MS}ms")
        }
    }

    /** Hedef önbellekte hazır: mevcut akışı bırakıp hedefi **aynı canlı konumdan** uygula. */
    private fun finishPreloadReady(
        pending: PendingPreload,
        active: ExoPlayer,
        livePositionMs: Long,
        cachedAheadMs: Long,
    ) {
        val resolution = pending.resolution
        val keepPlayWhenReady = active.playWhenReady
        Log.i(
            TAG,
            "akıcı geçiş: hedef hazır video=${LogRef.of(pending.videoId)} " +
                "hedef=${resolution.outcome.sourcePath}/${resolution.selectedOption} " +
                "konum=${livePositionMs}ms önTampon=${cachedAheadMs}ms mod=${pending.mode}",
        )
        cancelPreloadOnly()
        if (pending.mode == PreloadMode.FAST_HANDOVER) fastSwitchClear()
        cancelWarmupRetry()
        applyResolution(
            videoId = pending.videoId,
            resolution = resolution,
            playWhenReady = keepPlayWhenReady,
            newPlayback = false,
            startPositionOverrideMs = livePositionMs,
            fastHandover = keepPlayWhenReady,
        )
    }

    /** Hedef ön-yüklenemedi: hızlı başlangıçta mevcut akış kalır; elle seçim doğrudan geçer. */
    private fun finishPreloadFailure(pending: PendingPreload, reason: String) {
        cancelPreloadOnly()
        if (pending.mode == PreloadMode.FAST_HANDOVER) {
            Log.i(
                TAG,
                "hızlı başlangıç: hedef ön-yüklenemedi ($reason) — mevcut akış kalıyor " +
                    "video=${LogRef.of(pending.videoId)}",
            )
            fastSwitchClear()
            return
        }
        Log.w(
            TAG,
            "kalite geçişi: ön-yükleme başarısız ($reason) — doğrudan akıcı geçiş " +
                "video=${LogRef.of(pending.videoId)}",
        )
        val active = player ?: return
        if (!prepareGeneration.isCurrent(pending.generation) || currentVideoId != pending.videoId) return
        val livePositionMs = active.currentPosition.coerceAtLeast(0L)
        val keepPlayWhenReady = active.playWhenReady
        applyResolution(
            videoId = pending.videoId,
            resolution = pending.resolution,
            playWhenReady = keepPlayWhenReady,
            newPlayback = false,
            startPositionOverrideMs = livePositionMs,
            fastHandover = keepPlayWhenReady,
        )
    }

    /**
     * **Hızlı başlangıç → tercih edilen kaynağa geçiş** (ADR-0038) — hızlı kaynak uygulandıktan
     * hemen sonra, ana thread'de çağrılır.
     *
     * Tercih edilen kaynak (`option = null`, kodek önceliği AV1 → VP9 → H.264) **hemen**
     * IO'da çözülmeye başlar (hızlı oynatma sürerken, paralel). Sonuç gelince hedef **ön-yüklenir**
     * ([startPreload]); mevcut hızlı akış hedef tamamen hazır olana kadar bırakılmaz. Canlıda,
     * hızlı kaynak zaten tercih edilenle aynıysa ya da kullanıcı arada kalite seçtiyse geçiş yapılmaz.
     */
    private fun schedulePreferredAfterFast(
        generation: Long,
        videoId: String,
        fast: Resolution.Ready,
    ) {
        val exo = player ?: return
        if (fast.isLive) return
        fastSwitchClear()
        val state =
            FastSwitchState(
                generation = generation,
                videoId = videoId,
                fastSelected = fast.selectedOption,
                fastPath = fast.outcome.sourcePath,
            )
        fastSwitchState = state
        val snapshotMs = exo.currentPosition.coerceAtLeast(0L)
        val startedAtMs = SystemClock.elapsedRealtime()
        ioExecutor.execute {
            val preferred =
                try {
                    resolveStreams(videoId, snapshotMs, null, startedAtMs)
                } catch (e: Exception) {
                    Resolution.Failed(PlaybackErrorClassifier.classifyThrowable(e))
                }
            mainHandler.post { onPreferredAfterFast(state, preferred) }
        }
    }

    private fun onPreferredAfterFast(state: FastSwitchState, preferred: Resolution) {
        if (fastSwitchState !== state) return
        if (!prepareGeneration.isCurrent(state.generation) || currentVideoId != state.videoId) {
            fastSwitchClear()
            return
        }
        if (preferred !is Resolution.Ready) {
            Log.i(
                TAG,
                "hızlı başlangıç: tercih çözülemedi — hızlı kaynak kalıyor video=${LogRef.of(state.videoId)}",
            )
            fastSwitchClear()
            return
        }
        if (!FastStartPolicy.needsSwitch(
                fastPath = state.fastPath,
                fastSelected = state.fastSelected,
                preferredPath = preferred.outcome.sourcePath,
                preferredSelected = preferred.selectedOption,
            )
        ) {
            Log.i(
                TAG,
                "hızlı başlangıç zaten tercih edilen kaynak: video=${LogRef.of(state.videoId)} " +
                    "path=${preferred.outcome.sourcePath} option=${preferred.selectedOption}",
            )
            fastSwitchClear()
            return
        }
        if (!FastStartPolicy.shouldApplyPreferred(
                pending = true,
                generationMatches = state.generation == prepareGeneration.current(),
                videoMatches = currentVideoId == state.videoId,
                fastStillSelected =
                    currentOption == state.fastSelected && currentPath == state.fastPath,
                isLive = currentIsLive,
            )
        ) {
            fastSwitchClear()
            return
        }
        // **SABR hedefi ön-yüklenemez** (özel POST akışı): hızlı HLS akışını bırakıp
        // doğrudan SABR'a geçmek oynatmayı donduruyordu. Aynı yükseklikte ön-yüklenebilir
        // H.264 seçeneği varsa o çözülüp sessiz oynatıcıyla önbelleğe iner; yoksa hızlı
        // akış kesintisiz kalır (SABR yalnız elle seçimde zaman-seek ile uygulanır).
        if (preferred.streams.sabr != null) {
            val alternative =
                FastStartPolicy.preloadableAlternative(
                    options = preferred.options,
                    selectedOption = preferred.selectedOption,
                )
            if (alternative == null) {
                Log.i(
                    TAG,
                    "hızlı başlangıç: SABR için ön-yüklenebilir alternatif yok — hızlı akış kalıyor " +
                        "video=${LogRef.of(state.videoId)} hedef=video-${preferred.selectedOption}",
                )
                fastSwitchClear()
                return
            }
            Log.i(
                TAG,
                "hızlı başlangıç: SABR hedefi yerine alternatif çözülüyor: " +
                    "video=${LogRef.of(state.videoId)} alternatif=${alternative.id}/${alternative.height}p",
            )
            val snapshotMs = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
            val startedAtMs = SystemClock.elapsedRealtime()
            ioExecutor.execute {
                val altResolution =
                    try {
                        resolveStreams(state.videoId, snapshotMs, alternative.id, startedAtMs)
                    } catch (e: Exception) {
                        Resolution.Failed(PlaybackErrorClassifier.classifyThrowable(e))
                    }
                mainHandler.post {
                    onPreferredAlternativeAfterFast(state, alternative, altResolution)
                }
            }
            return
        }
        // **Paralel ön-yükleme**: hedef aynı anda ikinci sessiz oynatıcıyla önbelleğe iner.
        if (startPreload(
                generation = state.generation,
                videoId = state.videoId,
                resolution = preferred,
                mode = PreloadMode.FAST_HANDOVER,
                fastState = state,
            )
        ) {
            return
        }
        // Ön-yüklenemeyen (SABR/canlı/adres kurulamadı) hedef: mevcut akış hazırsa eski
        // akıcı maske yoluyla doğrudan devret (kodek kazanımı kaybolmasın).
        val exo = player
        if (exo == null) {
            fastSwitchClear()
            return
        }
        val livePositionMs = exo.currentPosition.coerceAtLeast(0L)
        val keepPlayWhenReady = exo.playWhenReady
        Log.i(
            TAG,
            "hızlı başlangıç → tercih edilen kaynak (doğrudan): video=${LogRef.of(state.videoId)} " +
                "hızlı=${state.fastPath}/${state.fastSelected} " +
                "tercih=${preferred.outcome.sourcePath}/${preferred.selectedOption} " +
                "konum=${livePositionMs}ms",
        )
        val videoId = state.videoId
        fastSwitchClear()
        cancelWarmupRetry()
        applyResolution(
            videoId = videoId,
            resolution = preferred,
            playWhenReady = keepPlayWhenReady,
            newPlayback = false,
            startPositionOverrideMs = livePositionMs,
            fastHandover = keepPlayWhenReady,
        )
    }

    /** SABR tercihi için çözülen ön-yüklenebilir alternatifin sonucunu işler (ana thread). */
    private fun onPreferredAlternativeAfterFast(
        state: FastSwitchState,
        alternative: VideoOption,
        resolution: Resolution,
    ) {
        if (fastSwitchState !== state) return
        if (!prepareGeneration.isCurrent(state.generation) ||
            currentVideoId != state.videoId ||
            currentOption != state.fastSelected ||
            currentPath != state.fastPath ||
            currentIsLive
        ) {
            fastSwitchClear()
            return
        }
        if (resolution !is Resolution.Ready || resolution.streams.sabr != null) {
            Log.i(
                TAG,
                "hızlı başlangıç: SABR alternatifi çözülemedi — hızlı akış kalıyor " +
                    "video=${LogRef.of(state.videoId)} alternatif=${alternative.id}",
            )
            fastSwitchClear()
            return
        }
        if (!FastStartPolicy.needsSwitch(
                fastPath = state.fastPath,
                fastSelected = state.fastSelected,
                preferredPath = resolution.outcome.sourcePath,
                preferredSelected = resolution.selectedOption,
            )
        ) {
            Log.i(
                TAG,
                "hızlı başlangıç: alternatif zaten hızlı kaynak: " +
                    "video=${LogRef.of(state.videoId)} path=${resolution.outcome.sourcePath}",
            )
            fastSwitchClear()
            return
        }
        if (startPreload(
                generation = state.generation,
                videoId = state.videoId,
                resolution = resolution,
                mode = PreloadMode.FAST_HANDOVER,
                fastState = state,
            )
        ) {
            return
        }
        Log.i(
            TAG,
            "hızlı başlangıç: alternatif ön-yüklenemedi — hızlı akış kalıyor " +
                "video=${LogRef.of(state.videoId)} alternatif=${alternative.id}",
        )
        fastSwitchClear()
    }

    /**
     * Yeniden çözümleme iskeleti — [tryRefreshExpiredStreams] ve [tryResolveWithoutSabr]
     * ortak: IO'da **kapıdan** çöz (`resolveStreams`), main'de nesil denetleyip uygular.
     * Karar burada değildir; çağıran policy'siyle "nesil başına bir kez" der, bu işlev yalnız
     * uygular. Başarısızlıkta [failRefresh] (ret → durdurma, arıza → kart).
     */
    private fun reResolveAsync(
        videoId: String,
        startMs: Long,
        option: String?,
        playWhenReady: Boolean,
        token: Long,
        droppedLog: String,
        successLog: String,
    ) {
        val startedAtMs = SystemClock.elapsedRealtime()
        ioExecutor.execute {
            val resolution = try {
                resolveStreams(videoId, startMs, option, startedAtMs)
            } catch (e: Exception) {
                Resolution.Failed(PlaybackErrorClassifier.classifyThrowable(e))
            }
            mainHandler.post {
                if (!prepareGeneration.isCurrent(token)) {
                    Log.i(TAG, droppedLog)
                    return@post
                }
                when (resolution) {
                    is Resolution.Ready -> {
                        Log.i(TAG, "$successLog path=${resolution.outcome.sourcePath}")
                        applyResolution(videoId, resolution, playWhenReady = playWhenReady, newPlayback = false)
                    }
                    is Resolution.Failed -> failRefresh(videoId, resolution.outcome)
                }
            }
        }
    }


    /**
     * **HLS → progressive düşüş** (ADR-0017) — `onPlayerError`'dan (main thread).
     *
     * Yedek kaynak hazırlamada zaten kuruldu (`resolveStreams` → `StreamSources.progressiveFallback`);
     * burada yalnız oynatıcıya konum + `playWhenReady` korunarak uygulanır. Karar
     * [StreamFallbackPolicy]'de: yedek varsa ve aynı hazırlama neslinde ilk kez.
     */
    private fun tryProgressiveFallback(): Boolean {
        val fallback = currentFallbackSource ?: return false
        val videoId = currentVideoId ?: return false
        if (!StreamFallbackPolicy.shouldFallbackToProgressive(
                hasFallbackSource = true,
                generation = prepareGeneration.current(),
                usedGeneration = progressiveFallbackGeneration,
            )
        ) {
            return false
        }
        val exoPlayer = player ?: return false
        val frame = lastGoodFrame.frameFor(videoId) ?: return false
        progressiveFallbackGeneration = prepareGeneration.current()
        val wasPlaying = exoPlayer.playWhenReady
        Log.w(
            TAG,
            "HLS hatası → progressive yedeğe düşülüyor: video=${LogRef.of(videoId)} " +
                "konum=${frame.positionMs}ms",
        )
        exoPlayer.setMediaSource(fallback, frame.positionMs)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = wasPlaying
        lastGoodFrame.forget()
        return true
    }

    /**
     * Arızayı hem sayaçta hem **ayrıntılı günlükte** kaydeder (2026-12-17): tanılama raporu
     * hangi video + hangi hata + hangi kaynak yolu olduğunu gösterebilsin. Tek çağrı noktası;
     * tür eşlemesi zaten [PlayerFailure] içinde yapıldı, ikinci sınıflandırma yok.
     */
    private fun recordPlayerFailure(
        failure: PlayerFailure,
        videoId: String?,
        title: String? = null,
        sourcePath: SourcePath? = null,
        option: String? = null,
        positionMs: Long? = null,
    ) {
        PlayerFailureCounts.record(
            kind = failure.kind,
            videoId = videoId,
            title = title?.takeIf { it.isNotBlank() },
            sourcePath = sourcePath?.name,
            option = option,
            positionMs = positionMs,
            detail = failure.detail,
        )
    }

    /** Yenileme çözümlemesi başarısızsa: politika reddi → durdurma; arıza → hata kartı. */
    private fun failRefresh(videoId: String, outcome: PlaybackOutcome) {
        Log.w(TAG, "URL yenileme başarısız: video=${LogRef.of(videoId)} → ${LogRef.redact(outcome.toString())}")
        if (outcome is PlaybackOutcome.Refused) {
            halt(outcome)
            return
        }
        val failure = PlayerFailures.ofOutcome(outcome)
        if (failure != null) {
            recordPlayerFailure(
                failure = failure,
                videoId = videoId,
                title = currentTitle.takeIf { currentVideoId == videoId },
                sourcePath = currentPath.takeIf { currentVideoId == videoId },
                option = PlaybackRuntime.qualityOf(videoId)?.selectedOption,
                positionMs = player?.currentPosition?.coerceAtLeast(0L),
            )
            PlaybackRuntime.publishPlayerFailure(
                PlaybackRuntime.PlayerFailureNotice(videoId = videoId, failure = failure),
            )
        }
        pausePlayer()
    }

    /**
     * Durdur emri — **her thread'den** çağrılabilir (süpervizör kendi thread'inden çağırır).
     *
     * Politika sorusu sorulmaz: karar verilmiş, gerekçe taşınıyor. Oynatıcıya dokunmak main
     * thread'e post edilir (`ExoPlayer` başka thread'den kullanılamaz); gerekçe de aynı
     * sırada denetleyicilere yayınlanır. Aynı gerekçe ikinci kez yayınlanmaz — süpervizör
     * bütçe bitince saniyede bir "durdur" der, arayüzde tek banner görünmeli.
     */
    private fun halt(outcome: PlaybackOutcome) {
        if (haltedFor == outcome) {
            // Zaten durduruldu ve bildirildi; bildirimden "oynat"a basıldıysa yine duraklat.
            pausePlayer()
            return
        }

        haltedFor = outcome
        // Hazırlama arızası da sayılır (ticket 77): tür, hazır `PlayerFailures.ofOutcome`
        // eşlemesinden okunur — yeni bir sınıflandırma tablosu açılmıyor. Politika reddi
        // (`Refused`) `null` döner, yani reddin sayacı **yok**: o bir kapı kararı, arıza değil.
        PlayerFailures.ofOutcome(outcome)?.let { failure ->
            recordPlayerFailure(
                failure = failure,
                videoId = currentVideoId,
                title = currentTitle,
                sourcePath = currentPath,
                option = PlaybackRuntime.qualityOf(currentVideoId)?.selectedOption,
                positionMs = player?.currentPosition?.coerceAtLeast(0L),
            )
        }
        // Log satırı cihaz kanıtının dayanağı: gerekçe adı burada yazılı.
        Log.w(TAG, "KAPI: oynatma durduruluyor → ${LogRef.redact(outcome.toString())}")
        pausePlayer()
        publishStop(outcome)
        // Bütçe/pencere/ret: oynatma durur **ve bildirim kalkar** (ADR-0013; ticket 84).
        // Temizliğin gövdesi tek: [stopFunnel] (konum yazılır, öğeler boşalır, ön plan
        // servisi durur, arka plan ses bayrağı sıfırlanır).
        stopFunnel("politika reddi")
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

    /**
     * "Kaldığı yer" yazımı — **karar** [PlaybackResumePolicy]'de, burada yalnız uygulama.
     *
     * Denetim P3'ün kökü: yazma *koşulsuzdu*. `stop()` + `clearMediaItems()` sonrası
     * çalışan bir yazma 0'ı kaydedebiliyordu; canlı yayında/çözülmemiş akışta
     * `durationMs = 0` gelince satırın ölçüsü siliniyor ve satır şeritten sessizce
     * düşüyordu. Upstream (LibreTube `PlayerHelper.kt:834-837`) boş/IDLE oynatıcıdan gelen
     * değeri **hiç** yazmıyor; Flow (`ViewHistory.kt:224-236`) süre 0 ise satırdaki süreyi
     * koruyor ([WatchStore.record]).
     *
     * Üçüncü kural da buradan: sonun toleransı ([PlaybackResumePolicy.END_TOLERANCE_MS]).
     * Bitmeye 1.5 saniye kala (ya da sürenin son %2'sinde) bırakılan video artık **bitmiş**
     * yazılır; yoksa yeniden açıldığında "2 saniye oynayıp bitiyordu" (`player-core.md` #6).
     */
    private fun recordResume() {
        // **Canlı yayında geçmiş yazılmaz** (ticket 37). "Kaldığı yer" canlı bir pencerede
        // anlamsız: konum bir sahne değil, canlı ucun gerisindeki gecikmedir; yayın bitip
        // kayıt (VOD) olduğunda aynı milisaniye bambaşka bir yere düşer. Yazsaydık
        // "Kaldığın yerden" şeridi, hiç yarıda bırakılmamış bir yayının ortasından devam
        // önerirdi. Bütçe muhasebesi bu satırdan **bağımsız** (o `:app`'te, duvar saatiyle).
        if (currentIsLive) return

        val videoId = currentVideoId ?: return
        val exoPlayer = player ?: return

        // Künye olmadan satır yazılmaz: kanal ve profil, satırın kimliği.
        val channel = currentChannel ?: return
        val profile = currentProfile ?: return

        // Süre: künye akıştan gelir. Bilinmiyorsa (canlı yayın) oynatıcının çözebildiği
        // değere düşülür; ikisi de yoksa "bilinmiyor" kalır ve depo sakladığı süreyi korur.
        val durationMs = currentDurationMs.takeIf { it > 0L } ?: exoPlayer.duration

        // Sonraki olası hataya "kaldığı yer" bırak (parity #10).
        rememberLastGood(exoPlayer)

        persistResume(
            profile = profile,
            videoId = videoId,
            channel = channel,
            durationMs = durationMs,
            write = PlaybackResumePolicy.write(
                positionMs = exoPlayer.currentPosition,
                durationMs = durationMs,
                playbackState = exoPlayer.playbackState,
            ),
        )
    }

    /**
     * **Hata anında** yazım (parity #10) — [recordResume]'ün hata ikizi.
     *
     * Üç farkı var, üçü de aynı sebepten (oynatıcı o an IDLE ve konumu güvenilmez):
     * - konum/durum **son sağlam kare**den ([lastGoodPositionMs], [lastGoodPlaybackState]),
     * - karar [PlaybackResumePolicy.writeOnError]'dan (politika atlanmıyor),
     * - yazımdan sonra [flushResume]: hata çoğu zaman "bağlantı gitti" demek, süreç
     *   arkasından ölebilir; kuyruktaki satır uçarsa kayıt hiç yapılmamış sayılır.
     */
    private fun recordResumeOnError() {
        // Canlı yayında geçmiş yazılmaz ([recordResume] ile aynı gerekçe, ticket 37).
        if (currentIsLive) return
        val videoId = currentVideoId ?: return
        val channel = currentChannel ?: return
        val profile = currentProfile ?: return

        val durationMs = currentDurationMs.takeIf { it > 0L }
            ?: player?.duration?.takeIf { it > 0L }
            ?: 0L

        persistResume(
            profile = profile,
            videoId = videoId,
            channel = channel,
            durationMs = durationMs,
            write = lastGoodFrame.writeOnError(videoId = videoId, durationMs = durationMs),
        )
        flushResume()
    }

    /**
     * Son sağlam kareyi tazeler — yalnız IDLE **dışı** durumdan.
     *
     * IDLE'ı atlamak şart: `stop()`/hazırlama sonrası `currentPosition` 0'dır ve onu
     * "son bilinen konum" diye saklamak hata yolunu baştan başlatırdı.
     */
    private fun rememberLastGood(exoPlayer: ExoPlayer) {
        lastGoodFrame.remember(currentVideoId, exoPlayer.currentPosition, exoPlayer.playbackState)
    }

    /** Kararı uygular: `Skip` ise **hiç yazmaz** (0 yazmak "sildim" demek olurdu). */
    private fun persistResume(
        profile: ProfileId,
        videoId: String,
        channel: ChannelId,
        durationMs: Long,
        write: ResumeWrite,
    ) {
        // 0 / IDLE / ENDED: **hiç yazma**. "Konumu 0 yap" değil, "dokunma" (`positionOrNull`).
        val positionMs = write.positionOrNull() ?: return

        PlaybackRuntime.watch.record(
            profile = profile,
            video = VideoId(videoId),
            channel = channel,
            title = currentTitle,
            durationMs = durationMs,
            positionMs = positionMs,
        )
    }

    /**
     * Son yazmanın **diske düştüğünü** bekler; kenar yollarında [recordResume]'ün ardından.
     *
     * Gerekçe: yazma artık ana thread'de değil (`WatchStore.persist` → disk yürütücüsü),
     * yani "yazdım" demek "diskte" demek değil. `onDestroy`/`stopFunnel`/duraklama
     * kenarından hemen sonra süreç ölebilir; kuyruktaki son konum o an uçarsa
     * "kaldığım yer" bir önceki on saniyeye döner (kayıp yazma).
     *
     * Bekleme sınırlı (`WatchStore.flush`, 500 ms): yavaş disk oynatmayı kilitlemesin.
     */
    private fun flushResume() {
        if (!PlaybackRuntime.watch.flush()) {
            Log.w(TAG, "geçmiş yazması 500 ms içinde diske düşmedi")
        }
    }

    /**
     * **10 saniyelik yazma döngüsü** (ticket 12: "10 sn'de bir tek transaction").
     *
     * Fikir Flow'un `WatchProgressSaveEffect`'inden (10 s'de bir, oynatma sürdükçe); kod
     * değil, çünkü orada bir Compose effect, burada tek `ExoPlayer`'ın sahibi olan servis.
     * Yalnız oynatma sürerken döner: duraklamada konum zaten yazılıyor, arka planda boş
     * yere yazmak diski yorardı. Her tur **tek** satır yazar.
     */
    private fun startWatchWrites() {
        mainHandler.removeCallbacks(watchWriteTask)
        mainHandler.postDelayed(watchWriteTask, WATCH_WRITE_INTERVAL_MS)
    }

    private fun stopWatchWrites() {
        mainHandler.removeCallbacks(watchWriteTask)
    }

    private val watchWriteTask = object : Runnable {
        override fun run() {
            if (!isPlayingNow) return
            recordResume()
            mainHandler.postDelayed(this, WATCH_WRITE_INTERVAL_MS)
        }
    }

    /** 1 sn'de bir: çözücü sayaçları + bant genişliği → `PlaybackRuntime.metrics`. */
    private val metricsTicker = object : Runnable {
        override fun run() {
            publishRuntimeMetrics()
            mainHandler.postDelayed(this, METRICS_INTERVAL_MS)
        }
    }

    /**
     * **Meraklısı için istatistikler** — yalnız teknik sayılar/çözücü adları; adres/imza yok.
     * `DecoderCounters.ensureUpdated()` çağrılır (alanlar oynatma thread'inden güncelleniyor).
     */
    private fun publishRuntimeMetrics() {
        val exo = player
        val video = exo?.videoDecoderCounters
        runCatching { video?.ensureUpdated() }
        PlaybackRuntime.publishMetrics(
            PlaybackRuntime.Metrics(
                sourcePath = PlaybackRuntime.preparedQuality?.sourcePath,
                videoDecoder = videoDecoderName,
                audioDecoder = audioDecoderName,
                videoRenderedFrames = video?.renderedOutputBufferCount ?: 0,
                videoDroppedFrames = video?.droppedBufferCount ?: 0,
                bandwidthEstimateBps =
                    bandwidthEstimateBps.takeIf { it > 0L }
                        ?: (bandwidthMeter?.bitrateEstimate ?: 0L),
            ),
        )
    }

    /**
     * Bildirimdeki **Durdur** düğmesi (ticket 84): Media3'ün varsayılan bildirimi yalnız
     * oynat/duraklat verir; durdur özel komutuyla ([Playback.ACTION_STOP]) aynı huniye
     * ([stopFunnel]) düşer — oynatma biter, bildirim kalkar.
     */
    private fun stopNotificationButton(): CommandButton =
        CommandButton.Builder(CommandButton.ICON_STOP)
            .setDisplayName(BackgroundAudioMode.STOP_BUTTON_LABEL)
            .setSessionCommand(SessionCommand(Playback.ACTION_STOP, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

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
        const val MEDIA_CACHE_DIR = "eytb-media-cache"
        const val MEDIA_CACHE_MAX_BYTES = 64L * 1024 * 1024
        const val TAG = "EytbPlayback"
        const val SESSION_ID = "eytb"
        const val CHANNEL_ID = "eytb_playback"
        const val NOTIFICATION_ID = 1001
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 20_000

        /** İzleme konumu yazma aralığı (ticket 12: "10 sn'de bir"). */
        const val WATCH_WRITE_INTERVAL_MS = 10_000L

        /** İstatistik sayacı yayın aralığı (ms). */
        const val METRICS_INTERVAL_MS = 1_000L

        /** googlevideo agresif bir UA'ya ihtiyaç duymuyor ama masaüstü UA'sı en güvenli ortak payda. */
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Mobile Safari/537.36"

        val HTTP_STATUS = Regex("Response code: (\\d{3})")
    }
}
