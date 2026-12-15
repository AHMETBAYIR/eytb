package dev.eytb.playback

import androidx.media3.common.Player
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Durdurma dizisinin JVM sahteleri — `MediaController` `final` ve Android'li; dikişler
 * [ControllerFuture] / [ControllerLink]. Olaylar tek listede toplanır: **sıra, sözleşmenin
 * kendisi** (komut bırakmadan önce; istemci oynatıcıyı durdurmaz).
 */
internal class FakeControllerFuture(private val events: MutableList<String>) : ControllerFuture {
    private val latch = CountDownLatch(1)
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private var link: ControllerLink? = null
    private var failed = false
    val releases = AtomicInteger()

    override val isDone: Boolean
        get() = latch.count == 0L

    override fun completedOrNull(): ControllerLink? {
        // Gerçek adaptör burada `future.get()` ile **bekler**: ana looper kilitlenir (ANR).
        // Sahte, kilitlenmeyi sınırlı bir bekleme + açık hata olarak gösterir; test de
        // `run()`'ı ayrı iş parçacığında süreyle çağırıp "döndü mü" diye sorar.
        if (!latch.await(5, TimeUnit.SECONDS)) {
            error("denetleyici future'ı beklerken ana thread kilitlendi (ANR)")
        }
        return if (failed) null else link
    }

    override fun whenComplete(listener: () -> Unit) {
        if (isDone) listener() else listeners += listener
    }

    override fun release() {
        events += "release"
        releases.incrementAndGet()
    }

    fun complete(link: ControllerLink) {
        this.link = link
        latch.countDown()
        listeners.forEach { it() }
    }

    fun fail() {
        failed = true
        latch.countDown()
        listeners.forEach { it() }
    }
}

/** Sahte oturum ucu: `MediaController`'ın servise dokunan iki çağrısı. */
internal class FakeControllerLink(
    private val events: MutableList<String>,
    private val service: FakeService? = null,
    private val failSend: Boolean = false,
) : ControllerLink {
    /**
     * Komutun servise ulaşıp işlenmesi; test tamamlar. `SessionResult` Android'siz kurulamaz
     * (`Bundle`), bu yüzden future'ın değer tipi burada silinir — dizi yalnız tamamlanmaya bakar.
     */
    private val done = SettableFuture.create<Any>()

    @Suppress("UNCHECKED_CAST")
    private val doneFuture: ListenableFuture<SessionResult> = done as ListenableFuture<SessionResult>

    override fun sendStop(): ListenableFuture<SessionResult> {
        if (failSend) {
            events += "sendStopFailed"
            error("oturum kapandı")
        }
        events += "sendStop"
        service?.onStopCommand()
        return doneFuture
    }

    override fun setSkipSilence(enabled: Boolean) = Unit

    /** Servis komutu işledi (yanıt döndü). */
    fun completeCommand() {
        done.set(Unit)
    }
}

/** Sahte oynatıcı: servisin `recordResume`'de okuduğu dört değer. */
internal class FakePlayer(
    var positionMs: Long,
    val durationMs: Long,
    var playbackState: Int,
    val isLive: Boolean = false,
) {
    /** `ExoPlayer.stop()`: IDLE, konum 0. */
    fun stop() {
        playbackState = Player.STATE_IDLE
        positionMs = 0L
    }
}

/**
 * Gerçek servisin JVM'deki karşılığı: `stopFunnel`'in 2–3. adımları ve `recordResume`'ün
 * yazma çekirdeği. Karar üretimde koşan sınıflarda ([StopFunnel], [PlaybackResumePolicy]);
 * burada yalnız bağlantı var.
 */
internal class FakeService(
    private val player: FakePlayer,
    private val store: WatchStore,
    private val profile: ProfileId,
    private val video: VideoId,
    private val channel: ChannelId,
) {
    val funnel = StopFunnel(
        recordPosition = {
            // `recordResume`: canlı yayında geçmiş yazılmaz (ticket 37); karar politikada,
            // uygulama depoda. IDLE/ENDED/0 → `Skip` → dokunma.
            if (!player.isLive) {
                PlaybackResumePolicy.write(player.positionMs, player.durationMs, player.playbackState)
                    .positionOrNull()
                    ?.let { store.record(profile, video, channel, "video", player.durationMs, it) }
            }
        },
        stopPlayer = { player.stop() },
        teardown = {},
    )

    /** `ACTION_STOP` → `stopFunnel("oynatıcıdan çıkış")`. */
    fun onStopCommand() = funnel.run()
}
