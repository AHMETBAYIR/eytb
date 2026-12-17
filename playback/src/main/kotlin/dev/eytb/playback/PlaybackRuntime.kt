package dev.eytb.playback

import dev.eytb.gate.ContentSource
import dev.eytb.gate.VideoOption
import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import dev.eytb.policy.PolicyEngine
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Süreç ömürlü oynatma bağı: servis, içerik kaynağını ve devam konumunu buradan okur.
 *
 * Neden köprü: `MediaSessionService` sistem tarafından kurulur, ona kurucu argüman
 * geçilemez ve uygulamaya `Application` dışında bir enjeksiyon noktası yoktur. Tek
 * `ContentSource` örneğinin (dolayısıyla tek `PolicyEngine`'in) hem feed'i hem kapıyı
 * beslemesi ADR-0001'in "tek denetim noktası" kuralının mekanik karşılığıdır.
 *
 * Kurulmamışsa servis `Unavailable` döner ve **hiçbir şey oynatmaz** — fail-closed.
 */
object PlaybackRuntime {

    @Volatile
    private var content: ContentSource? = null

    /**
     * Politika **tedarikçisi** — tek örnek değil, tedarikçi.
     *
     * `AllowList` bir snapshot; uzun ömürlü tek motor ebeveynin kaldırdığı kanalı görmez ve
     * video oynamaya devam eder (`:gate/GatedContentSource` KDoc'undaki tuzak). Oynatma
     * sürerken verilen karar ve süre muhasebesi bu yüzden her seferinde taze motor ister.
     */
    @Volatile
    private var policy: (() -> PolicyEngine)? = null

    /**
     * Devam konumu + izleme geçmişi (ticket 12). Tek örnek: servis yazar, arayüz okur.
     *
     * Eskiden burada `ResumeStore` vardı ve yalnız bellekte yaşıyordu; süreç ölünce konum
     * uçuyordu. Kalıcılık artık [installWatch] ile bağlanan [WatchJournal]'da.
     */
    val watch: WatchStore = WatchStore()

    /**
     * İzleme geçmişi deposunu bağlar. `:app` açılışta **bir kez** çağırır.
     *
     * `nowMs` güvenilir saattir (`AppContainer.now()`): "en son yarida kalan" sırası cihaz
     * saatiyle oynanarak bozulmamalı. Kurulmamışsa konum yalnız bellekte yaşar — fail-closed
     * bir çökme değil, kalıcılığın yokluğu.
     */
    /**
     * İzleme geçmişi deposunu bağlar. `:app` açılışta **bir kez** çağırır.
     *
     * `nowMs` güvenilir saattir (`AppContainer.now()`): "en son yarida kalan" sırası cihaz
     * saatiyle oynanarak bozulmamalı. Kurulmamışsa konum yalnız bellekte yaşar — fail-closed
     * bir çökme değil, kalıcılığın yokluğu.
     *
     * Yazma [diskWriter]'a veriliyor: `record()` on saniyede bir **ana iş parçacığından**
     * çağrılıyor ve `write` bir `INSERT` + `fsync` demek. Tek iş parçacıklı yürütücü hem
     * ana thread'i boşaltır hem de yazma sırasını korur (denetim `library.md` #1).
     */
    fun installWatch(journal: WatchJournal, nowMs: () -> Long) {
        watch.install(journal, nowMs, writer = diskWriter)
    }

    /**
     * Geçmiş yazmalarının **tek** iş parçacığı. Sıra burada korunuyor: kayıt → kayıt → sil
     * gönderildiği sırayla koşar, yani bir silme kendinden önceki yazmayı geçemez.
     *
     * Daemon: süreç kapanırken bu thread'in bitmesini beklemek gerekmiyor; son yazma
     * kaybolmasın diye kenar yolları `WatchStore.flush()` çağırıyor.
     */
    private val diskWriter: Executor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "eytb-watch-io").apply { isDaemon = true }
        }

    /**
     * Oynatma gerçekten sürüyor mu ve hangi kanaldan?
     *
     * Servis yayınlar, `:app`'in süpervizörü okur. **Günlük bütçe** arka planda ses
     * çalarken de sayıldığı için bu bilgi uygulama tarafında gerekli: uygulama arka
     * plandayken sayacın durması, müzikle geçen bir saati bedava bırakırdı.
     */
    @Volatile
    var isPlaying: Boolean = false
        private set

    /** Şu an oynayan videonun kanalı; hiçbir şey oynamıyorsa `null`. */
    @Volatile
    var playingChannel: ChannelId? = null
        private set

    /**
     * Şu an oynatıcıya **kurulmuş** videonun künyesi (ticket 21).
     *
     * Neden gerekli: "listeye ekle" yüzeyi oynatıcıdan da çalışıyor ve satırın `channelId`
     * alanı zorunlu (görünürlük + kuyruk ona bakıyor). Oynatıcı ekranı bunu **bilmiyor** —
     * URL/kaynak bilgisi orada hiç yok (ADR-0001). Burada taşınan şey **künye**: kimlik,
     * kanal, başlık, süre. Adres yok, yani kapıya yeni bir yol açılmıyor.
     */
    data class NowPlaying(
        val videoId: String,
        val channelId: ChannelId,
        val title: String,
        val durationMs: Long,
        /**
         * **Canlı yayın mı** (ticket 37)? Oynatıcı ekranı bunu **yayınlanan DTO'dan**
         * öğreniyor: `:app` `VideoStreams`'i görmüyor (ADR-0001), dolayısıyla "canlı"
         * bilgisi kapının DTO'sundan bu köprüye kopyalanıyor.
         *
         * Kimlik taşır, adres taşımaz: seek/hız/indirme kurallarını çizen şey bu bayrağın
         * taşıdığı **anlam**, kaynağın nerede olduğu değil.
         */
        val isLive: Boolean = false,
    )

    @Volatile
    var nowPlaying: NowPlaying? = null
        private set

    /** `:playback` içi: kaynak kurulduğunda çağrılır. */
    internal fun publishNowPlaying(item: NowPlaying?) {
        nowPlaying = item
    }

    /**
     * **Hazırlanan videonun kalite listesi** (servis yayınlar, arayüz okur).
     *
     * Neden köprü: menüyü çizmek için gereken liste hazırlama sırasında zaten üretiliyor
     * (`VideoStreams.videoOptions`). Arayüzün ayrıca `ContentSource.streams()` çağırması
     * ikinci bir extraction (ölçülen maliyet 1.6-1.9 s ve 6 HTTP çağrısı) demek olurdu —
     * yalnız bir menü için.
     *
     * Taşınan şey **veri**: kimlik, yükseklik, kodek, bit hızı. Adres yok, yani kapıya
     * yeni bir yol açılmıyor; seçim `ACTION_PREPARE` ile kimlik olarak geri dönüyor.
     */
    data class PreparedQuality(
        val videoId: String,
        val options: List<VideoOption>,
        val selectedOption: String?,
        /** Hangi yolla oynatıldığı (DASH/HLS/SABR/progressive) — "İstatistikler" sayfası için. */
        val sourcePath: SourcePath? = null,
    )

    @Volatile
    var preparedQuality: PreparedQuality? = null
        private set

    /** `:playback` içi: kaynak kurulduğunda (veya oynatma durduğunda `null` ile) çağrılır. */
    internal fun publishPreparedQuality(quality: PreparedQuality?) {
        preparedQuality = quality
    }

    /** `:app` tarafı: "şu an oynayan **medya öğesi**" için liste (kuyrukta videoId'den farklı). */
    fun qualityOf(mediaId: String?): PreparedQuality? =
        preparedQuality?.takeIf { mediaId != null && it.videoId == mediaId }

    /**
     * **Akıcı kaynak devri sürüyor** (2026-12-17): hızlı başlangıç → tercih geçişi ya da
     * elle kalite/kodek değişimi. Servis yeni kaynağı hazırlarken `true`; arayüz bu kısa
     * aralıkta eski kareyi korur, tampon göstergesini/oynat düğmesini yakıp söndürmez.
     * Kalıcı değil; `applyResolution` normal çağrısı, `READY`, hata ve durdurma temizler.
     */
    @Volatile
    var fastHandover: Boolean = false
        private set

    /** `:playback` içi: geçiş maskesi aç/kapat. */
    internal fun publishFastHandover(active: Boolean) {
        fastHandover = active
    }

    /**
     * **Meraklısı için istatistikler** (2026-12-16) — servis ExoPlayer'dan toplar, oynatıcı
     * ayarlarındaki "İstatistikler" sayfası okur. Adres/imza/kimlik taşımaz: yalnız teknik
     * sayılar ve çözücü adları. Değerler main thread'e yayınlanmadan okunabilir (`@Volatile`).
     */
    data class Metrics(
        /** Seçili kaynağın yolu (DASH/HLS/SABR/progressive); hazırlıkta yayınlanır. */
        val sourcePath: SourcePath? = null,
        /** Seçili video/ses kod çözücüsü adı (ör. `c2.qti.av1.decoder`). */
        val videoDecoder: String? = null,
        val audioDecoder: String? = null,
        /** Video çözücü sayaçları (ExoPlayer `DecoderCounters`). */
        val videoRenderedFrames: Int = 0,
        val videoDroppedFrames: Int = 0,
        /** Tahmini bant genişliği (bit/s), `DefaultBandwidthMeter` ölçümü. */
        val bandwidthEstimateBps: Long = 0L,
    )

    @Volatile
    var metrics: Metrics = Metrics()
        private set

    /** `:playback` içi: servis oynatıcıdan topladığı istatistikleri yayınlar. */
    internal fun publishMetrics(value: Metrics) {
        metrics = value
    }

    private val playingListeners = CopyOnWriteArrayList<(Boolean) -> Unit>()

    /**
     * **Arka planda yalnız ses modu** (ticket 84, ADR-0013) — oynatma başına, kalıcı değil.
     *
     * Tek durum burada: `:app` düğmeye basınca yazar ([setBackgroundAudioActive]), servis
     * okur (yeni oynatma/bitiş/durdurma sıfırlar, görev kaldırma ve çıkış kararı buna bakar).
     * `AppContainer.backgroundPlaybackAllowed` bu bayrağa delege eder.
     */
    private val backgroundAudio = BackgroundAudioMode()

    private val backgroundAudioListeners = CopyOnWriteArrayList<(Boolean) -> Unit>()

    /** Oynatıcıdaki düğme açık mı (arka planda ses izni)? */
    val backgroundAudioActive: Boolean
        get() = backgroundAudio.active

    /**
     * **"Önce hızlı aç"** (ADR-0038) — `:app` `ParentStore` tercihinden senkronlar
     * (`AppContainer` açılışı + ayarlardaki anahtar). Açıkken yeni oynatma önce en hızlı
     * açılan seçimle (H.264/≤480p; yedek yolda token istemeyen HLS) başlar; tercih edilen
     * kaynak arka planda çözülüp oynatma başlayınca aynı konumdan devralır. Varsayılan kapalı.
     */
    @Volatile
    var fastStartEnabled: Boolean = true

    /** `:app` düğmesi / servis sıfırlaması: tek yazma noktası, dinleyicileri uyarır. */
    fun setBackgroundAudioActive(active: Boolean) {
        if (backgroundAudio.active == active) return
        backgroundAudio.set(active)
        for (listener in backgroundAudioListeners) {
            runCatching { listener(active) }
        }
    }

    /** Yeni oynatma/durdurma: bayrak kapanır (oynatma başına kural). */
    fun resetBackgroundAudio() {
        setBackgroundAudioActive(false)
    }

    fun addBackgroundAudioListener(listener: (Boolean) -> Unit) {
        backgroundAudioListeners.add(listener)
    }

    fun removeBackgroundAudioListener(listener: (Boolean) -> Unit) {
        backgroundAudioListeners.remove(listener)
    }
    /**
     * Durdurma emri: `:app` "politika reddetti" der, servis uygular.
     *
     * Servis kendi periyodik bütçe döngüsünü yürütmüyor (muhasebe tek yerde, `:app`'te);
     * ama oynatmayı durduran ve gerekçeyi yayınlayan hâlâ odur — tek `ExoPlayer` orada.
     */
    @Volatile
    private var stopHook: ((PlaybackOutcome) -> Unit)? = null

    /** `:playback` içi: servis kurulurken kendini kaydeder. */
    internal fun installStopHook(hook: ((PlaybackOutcome) -> Unit)?) {
        stopHook = hook
    }

    /** `:app` tarafı: politika reddetti, oynatma dursun ve gerekçe arayüze gitsin. */
    fun requestStop(outcome: PlaybackOutcome): Boolean {
        val hook = stopHook ?: return false
        hook(outcome)
        return true
    }

    /**
     * **Kuyrukta atlanan öğe** (ticket 21).
     *
     * Servis yayınlar, arayüz okur. Neden oturum komutu değil de bu köprü: `publishPlaying`
     * zaten aynı yönde (servis → uygulama) çalışıyor ve **aynı süreçte**; ikinci bir teslim
     * yolu açmak aynı gerçeğin iki kaynağı olurdu. `MediaSession.broadcastCustomCommand`
     * ayrıca bağlı denetleyici ister — ekran kapalıyken kimse duymaz, oysa "atlandı" notu
     * ekran açılınca da görünmeli (ticket 21 §7.6'nın kabul edilen önerisi).
     *
     * [index] **0 tabanlıdır**; metin `index + 1` yazar ("2. video atlandı").
     */
    data class SkippedItem(val videoId: String, val index: Int, val reason: DenyReason)

    private val skipListeners = CopyOnWriteArrayList<(SkippedItem) -> Unit>()

    /**
     * Son atlanan öğe — ekran kapalıyken atlanan bir öğe, ekran açılınca da görünsün.
     *
     * [consumeSkip] ile **bir kez** okunur: kalıcı bir "atlandı" şeridi, olmayan bir sorun
     * gibi görünürdü.
     */
    @Volatile
    var lastSkip: SkippedItem? = null
        private set

    /** `:playback` içi: servis atlanan öğeyi bildirir. */
    internal fun publishSkip(item: SkippedItem) {
        lastSkip = item
        for (listener in skipListeners) {
            runCatching { listener(item) }
        }
    }

    /** Bir kez okur ve temizler: aynı not iki ekranda iki kez görünmesin. */
    fun consumeSkip(): SkippedItem? {
        val item = lastSkip
        lastSkip = null
        return item
    }

    fun addSkipListener(listener: (SkippedItem) -> Unit) {
        skipListeners.add(listener)
    }

    fun removeSkipListener(listener: (SkippedItem) -> Unit) {
        skipListeners.remove(listener)
    }

    /**
     * **"Yayın sona erdi"** (ticket 37).
     *
     * Canlı yayın bitince oynatıcı `STATE_ENDED`'a döner ve **kendi kendine** devam etmez:
     * canlı pencerede "son karede duran video" bir donma gibi görünür. Ürün kuralı tek
     * satır: 「Yayın sona erdi」 ve oynatma durur — sessiz donma yok.
     *
     * Neden [SkippedItem] ile aynı desen (yayın + tek seferlik okuma): ekran kapalıyken
     * biten bir yayın, ekran açılınca da cümlesini göstermeli; oturum komutu bağlı
     * denetleyici ister ve o anda kimse bağlı olmayabilir.
     */
    data class LiveEnded(val videoId: String)

    private val liveEndedListeners = CopyOnWriteArrayList<(LiveEnded) -> Unit>()

    @Volatile
    private var liveEndedNotice: LiveEnded? = null

    /** `:playback` içi: servis canlı yayının bittiğini bildirir. */
    internal fun publishLiveEnded(notice: LiveEnded) {
        liveEndedNotice = notice
        for (listener in liveEndedListeners) {
            runCatching { listener(notice) }
        }
    }

    /** Bir kez okur ve temizler: aynı cümle iki ekranda iki kez görünmesin. */
    fun consumeLiveEnded(): LiveEnded? {
        val notice = liveEndedNotice
        liveEndedNotice = null
        return notice
    }

    fun addLiveEndedListener(listener: (LiveEnded) -> Unit) {
        liveEndedListeners.add(listener)
    }

    fun removeLiveEndedListener(listener: (LiveEnded) -> Unit) {
        liveEndedListeners.remove(listener)
    }

    /**
     * **Oynatma arızası** (ticket 40) — oynatıcı doğduktan sonra gelen hata.
     *
     * Neden [LiveEnded] ile aynı desen (yayın + tek seferlik okuma): arıza, ekran
     * açılmadan **önce** de olabilir (kuyruk sıradaki öğeye geçerken) ve oturum komutu
     * bağlı bir `MediaController` ister. Köprü aynı süreçte; ikinci bir teslim yolu
     * açmak aynı gerçeğin iki kaynağı olurdu.
     *
     * `null` yayını **arıza yok** demektir: başarılı bir hazırlama ya da durdurma, eski
     * kartı temizler. Aksi hâlde düzelmiş bir oynatmanın üstünde "İnternet yok" kalırdı.
     */
    data class PlayerFailureNotice(val videoId: String, val failure: PlayerFailure)

    private val playerFailureListeners = CopyOnWriteArrayList<(PlayerFailureNotice?) -> Unit>()

    @Volatile
    private var playerFailureNotice: PlayerFailureNotice? = null

    /** `:playback` içi: servis arızayı (ya da `null` = arıza bitti) bildirir. */
    internal fun publishPlayerFailure(notice: PlayerFailureNotice?) {
        playerFailureNotice = notice
        for (listener in playerFailureListeners) {
            runCatching { listener(notice) }
        }
    }

    /** Bir kez okur ve temizler: aynı kart iki ekranda iki kez görünmesin. */
    fun consumePlayerFailure(): PlayerFailureNotice? {
        val notice = playerFailureNotice
        playerFailureNotice = null
        return notice
    }

    fun addPlayerFailureListener(listener: (PlayerFailureNotice?) -> Unit) {
        playerFailureListeners.add(listener)
    }

    fun removePlayerFailureListener(listener: (PlayerFailureNotice?) -> Unit) {
        playerFailureListeners.remove(listener)
    }

    fun addPlayingListener(listener: (Boolean) -> Unit) {
        playingListeners.add(listener)
    }

    fun removePlayingListener(listener: (Boolean) -> Unit) {
        playingListeners.remove(listener)
    }

    /** Servis yayınlar: oynatıcı kenarı. `channel` oynatma durduysa `null` olmalı. */
    internal fun publishPlaying(isPlaying: Boolean, channel: ChannelId?) {
        this.isPlaying = isPlaying
        this.playingChannel = if (isPlaying) channel else null
        for (listener in playingListeners) {
            runCatching { listener(isPlaying) }
        }
    }

    /**
     * `:app`'in `Application.onCreate`'ında **bir kez** çağrılır. Verilen kaynak
     * `GatedContentSource` olmalıdır: ham kaynağı vermek kapıyı atlamak olurdu.
     */
    fun install(source: ContentSource) {
        content = source
    }

    /**
     * Servisin bütçe/karar bağı. `:app`'in tek motor tedarikçisi (`AppContainer.engine()`)
     * buraya verilir; kurulmamışsa servis hiçbir şey oynatmaz (fail-closed).
     */
    fun installPolicy(engineProvider: () -> PolicyEngine) {
        policy = engineProvider
    }

    /**
     * Kuyruk ön-hazırlama kancası (ADR-0027): sıradaki video kimliği verilir; `:app` kurar.
     * Kurulmamışsa hiçbir şey olmaz (fail-open: ön-hazırlama isteğe bağlı bir hız kazancı).
     */
    @Volatile
    private var prewarm: ((String) -> Unit)? = null

    fun installPrewarm(hook: ((String) -> Unit)?) {
        prewarm = hook
    }

    internal fun prewarmOrNull(): ((String) -> Unit)? = prewarm

    internal fun contentSourceOrNull(): ContentSource? = content

    internal fun policyOrNull(): (() -> PolicyEngine)? = policy
}
