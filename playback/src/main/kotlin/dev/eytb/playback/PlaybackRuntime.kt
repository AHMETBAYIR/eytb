package dev.eytb.playback

import dev.eytb.gate.ContentSource
import dev.eytb.policy.ChannelId
import dev.eytb.policy.PolicyEngine
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Devam konumu — **şimdilik yalnızca bellekte**.
 *
 * Kalıcılık bilinçli olarak başka bir ticket'ın işi (`ticket-08-budget-accounting.md` §7):
 * konum, izleme geçmişi satırıyla **aynı** Room transaction'ında yazılmalı, çünkü
 * asıl gerekçe devam değil **günlük bütçe** — süreç öldürülünce tüketim kaybolursa
 * uygulamayı öldürmek bütçeyi geri verir (ADR-0001'in yasakladığı sınıf). Bu yüzden
 * burada Room yok, `DataStore` hiç yok; süreç ölünce konum uçar ve bu *bilinen* bir
 * eksiklik, sessiz bir hata değil.
 *
 * URL/manifest **asla** burada tutulmaz: imzalı adreslerin ömrü 6 saat (ölçüldü,
 * ticket-07 §5.3) ve her oynatma zaten kapıdan yeniden çözülür.
 */
class ResumeStore {

    private val positions = ConcurrentHashMap<String, Long>()

    fun positionOf(videoId: String): Long = positions[videoId] ?: 0L

    fun record(videoId: String, positionMs: Long) {
        if (positionMs <= 0L) return
        positions[videoId] = positionMs
    }

    fun clear(videoId: String) {
        positions.remove(videoId)
    }
}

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

    /** Devam konumları; uygulama ömrü boyunca yaşar. */
    val resume: ResumeStore = ResumeStore()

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

    private val playingListeners = CopyOnWriteArrayList<(Boolean) -> Unit>()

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

    internal fun contentSourceOrNull(): ContentSource? = content

    internal fun policyOrNull(): (() -> PolicyEngine)? = policy
}
