package dev.eytb

import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Lifecycle
import android.content.Context
import android.media.AudioManager
import android.util.Log
import android.view.View
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.WindowInsets as ComposeWindowInsets
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import dev.eytb.playback.FailureAction
import dev.eytb.playback.PlayAction
import dev.eytb.playback.Playback
import dev.eytb.playback.PlaybackOutcome
import dev.eytb.playback.PlayerFailure
import dev.eytb.playback.PlayerFailures
import dev.eytb.playback.PlaybackRuntime
import dev.eytb.playback.PlayerSeekPolicy
import dev.eytb.playback.QualitySwitch
import dev.eytb.playback.SeekTarget
import dev.eytb.policy.LogRef
import dev.eytb.ui.flow.ui.components.shared.BrightnessOverlay
import dev.eytb.ui.flow.ui.components.shared.VolumeOverlay
import dev.eytb.ui.flow.ui.components.shared.playbackSpeedLabel
import dev.eytb.ui.flow.ui.components.videoplayer.controls.PlayerBottomBar
import dev.eytb.ui.flow.ui.components.videoplayer.controls.PlayerBottomBarMetrics
import dev.eytb.ui.flow.ui.components.videoplayer.controls.PlayerControlActions
import dev.eytb.ui.flow.ui.components.videoplayer.controls.PlayerTouchTargetSize
import dev.eytb.ui.flow.ui.components.videoplayer.controls.PlayerTransportControls
import dev.eytb.ui.flow.ui.components.videoplayer.controls.VideoPlayerTopBar
import dev.eytb.ui.flow.ui.components.videoplayer.controls.compactPlayerQualityBadge
import dev.eytb.ui.flow.ui.components.videoplayer.controls.playerQualityBadgeLabel
import dev.eytb.ui.flow.ui.components.videoplayer.gesture.ActivityWindowBrightness
import dev.eytb.ui.flow.ui.components.videoplayer.gesture.BRIGHTNESS_OVERRIDE_NONE
import dev.eytb.ui.flow.ui.components.videoplayer.gesture.PlayerPosition
import dev.eytb.ui.flow.ui.components.videoplayer.gesture.SeekTapAccumulator
import dev.eytb.ui.flow.ui.components.videoplayer.gesture.SeekTapZone
import dev.eytb.ui.flow.ui.components.videoplayer.gesture.WindowBrightness
import dev.eytb.ui.flow.ui.components.videoplayer.gesture.playerDragGestures
import dev.eytb.ui.flow.ui.components.videoplayer.settings.PlayerSettingsState
import dev.eytb.ui.flow.ui.components.videoplayer.settings.QualityOption
import dev.eytb.ui.flow.ui.components.videoplayer.settings.SettingsMenuDialog
import dev.eytb.ui.flow.ui.screens.player.PlaybackSpeedContext
import dev.eytb.ui.flow.ui.screens.player.PlaybackSpeedPolicy
import dev.eytb.ui.flow.ui.screens.player.SpeedDecision
import dev.eytb.ui.flow.ui.theme.PlayerScrimContent
import kotlinx.coroutines.delay

private const val TAG = "EytbPlayer"

/** Oynatıcıda double tap / ±10 sn düğmesinin adımı. */
private const val SKIP_MS = 10_000L

/** Dokunuşun katmanı kaç ms sonra kapatması: Flow'un `PlayerControlsOverlay` varsayılanı. */
private const val CONTROLS_AUTO_HIDE_MS = 3_000L

/**
 * "Atlandı" şeridinin ekranda kalma süresi. Bloklamaz (dokunuşu yemez) ve kart değildir:
 * oynatma durmaz, kuyruk sıradaki öğeye geçmiştir.
 */
private const val SKIP_NOTICE_MS = 4_000L

/**
 * Hız **oturum boyunca** kalır: oynatıcıdan çıkıp başka video açıldığında korunur, süreç
 * ölünce sıfırlanır. Ürün sahibi kararı: görünür hız hapı, jest değil.
 */
internal object PlayerSessionSpeed {
    var value: Float = 1f
        private set

    /** Oturumda seçilen hız; `null` = hiç seçilmedi (Flow: "hatırlanan hız"). */
    private var chosen: Float? = null

    fun remember(speed: Float) {
        value = speed
        chosen = speed
    }

    fun context(): PlaybackSpeedContext = PlaybackSpeedContext(rememberedSpeed = chosen)

    fun label(): String = playbackSpeedLabel(value)

    /** Flow: `PlaybackSpeedPolicy.decide` — yeni video açılırken uygulanacak hız. */
    fun decideForNewVideo(): Float =
        when (val decision = PlaybackSpeedPolicy.decide(context())) {
            is SpeedDecision.Remembered -> decision.speed
            is SpeedDecision.Override -> decision.speed
            SpeedDecision.Keep -> 1f
        }
}

/**
 * Altyazı **oturum** belleği: bu oturumda verilen karar video değişince korunur, süreç
 * ölünce sıfırlanır — `PlayerSessionSpeed` ile aynı desen (ticket 16 §3.3).
 *
 * Neden `Tracks.Group` referansı saklanmıyor: yeniden hazırlamada grup **nesneleri** değişir
 * ve bayat referans sessizce hiçbir şey yapmaz (seçim tutmuş gibi görünür, tutmaz).
 * Saklanan tek şey **dil etiketi**; grup oynatma anında `currentTracks`'ten bulunur.
 */
internal object PlayerSessionSubtitles {

    /** Bu oturumda karar verildi mi? `false` = ebeveyn tercihi (`subtitle_default_on`). */
    var decided: Boolean = false
        private set

    /** Karar verildiyse: açık mı? */
    var enabled: Boolean = false
        private set

    /** Seçilen dil etiketi; `null` = cihaz dili / tercih geçerli. */
    var languageTag: String? = null
        private set

    fun rememberOn(languageTag: String?) {
        decided = true
        enabled = true
        this.languageTag = languageTag
    }

    fun rememberOff() {
        decided = true
        enabled = false
        languageTag = null
    }

    /** Altyazı açık mı: oturum kararı varsa o, yoksa ebeveyn tercihi. */
    fun isEnabled(defaultOn: Boolean): Boolean = if (decided) enabled else defaultOn
}

/**
 * Oynatıcı ekranı — **Flow'un oynatıcısının kopyası** (ADR-0005, ticket 30).
 *
 * Elle yazılan üç dikiş dışında her şey kopya:
 *
 * | Parça | Kaynak |
 * |---|---|
 * | Üst bar | `ui/components/videoplayer/controls/VideoPlayerTopBar.kt` |
 * | Taşıma (oynat/±10 sn) | `…/controls/PlayerTransportControls.kt` |
 * | Alt bar (süre · hız · kalite · tam ekran) | `…/controls/PlayerBottomBar.kt` |
 * | Ayarlar sayfası | `…/settings/PlayerSettingsSheet.kt` + sayfaları |
 * | Jestler (parlaklık/ses/sar) | `…/gesture/PlayerDragGestures.kt` |
 * | Görsel dil (bölüm/kart/satır/alt sayfa) | `…/shared/FlowListRows.kt`, `FlowBottomSheet.kt` |
 *
 * Dikişler (yalnızca üç tane):
 * 1. **İçerik yolu**: Flow `Video` verir, biz `MediaController` + `Playback.prepare(videoId)`.
 *    URL bu ekranda **hiç** görünmez; kaynağı servis kapıdan geçirip kurar (ADR-0001).
 * 2. **Bütçe rozeti** (`78 dk`): alt barda `trailingContent` yuvasına giren bizim çipimiz.
 * 3. **Ret kartı**: `DenyReason` → tek Türkçe cümle (`DenyTexts.kt`).
 *
 * `PlayerView` interop kuralları (siyah ekran dersi): `PlayerView` **bir kez** `remember` ile
 * kurulur, `update` yalnız `player` bağlar, `onDispose` oynatmayı **durdurmaz** — oynatıcı
 * serviste yaşar.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun EytbPlayerScreen(
    container: AppContainer,
    videoId: String,
    title: String,
    onBack: () -> Unit,
    /**
     * **Kuyruk** (ticket 21) — yalnız kimlikler + başlangıç indeksi; `null` = tek video.
     *
     * Buradan servise giden şey adres değil, kimlik listesi. Her öğe sırası geldiğinde
     * kapıdan yeniden geçer (ADR-0001).
     */
    queue: PlaylistQueue? = null,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val haptics = LocalHapticFeedback.current

    // Pencere parlaklığının tek okuma/yazma yeri. Parlaklık **pencerenin** özelliğidir ve
    // uygulama tek penceredir; geri verilmezse oynatıcıdan çıkan çocuğun ana ekranı ve veli PIN
    // ekranı kısık kalır (denetim `player-ui.md` #4).
    val windowBrightness = remember(activity) { ActivityWindowBrightness(activity) }

    var controller by remember { mutableStateOf<MediaController?>(null) }
    var connectionError by remember { mutableStateOf<String?>(null) }
    var outcome by remember { mutableStateOf<PlaybackOutcome?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    // **Tekrar hazırlama** (ticket 40) — hazırlamayı yeniden tetikleyen tek şey bu ikili.
    //   `retryFromMs`: çocuk 10. dakikadayken kalite düşürünce başa dönmesin.
    //   `retryOption`: "bir alt kalite dene" basamağın **kimliği** (adres değil).
    var retryFromMs by remember { mutableLongStateOf(Playback.START_FROM_RESUME) }
    var retryOption by remember { mutableStateOf<String?>(null) }
    // **Arka plan durdurmasından dönüş** (ADR-0013): uygulama arka plana düşünce `stopFunnel`
    // oynatıcıyı durdurup medyayı boşaltır; ekran açık kalır. Ön plana dönüldüğünde boş
    // oynatıcı yüzünden video "devam etmiyordu". `hadMedia`: medya gerçekten hazırlanmış
    // mıydı (ilk açılışta yanlış tetiklemeyi önler). `lastQualityOption`: seçili kalite
    // yeniden hazırlamada korunsun.
    var hadMedia by remember(videoId) { mutableStateOf(false) }
    var lastQualityOption by remember(videoId) { mutableStateOf<String?>(null) }

    // **Arka planda oynat** (ticket 84, ADR-0013) — yalnız ses, oynatma başına.
    // Aynı video arka planda çalıyorsa ekran yeniden açıldığında düğme açık başlar;
    // yeni videoda servis bayrağı sıfırlar (`PlaybackService.applyResolution`).
    var backgroundAudio by remember(videoId) {
        mutableStateOf(
            container.backgroundPlaybackAllowed &&
                PlaybackRuntime.nowPlaying?.videoId == videoId,
        )
    }

    // Bağlantı bir kez kurulur. Ekran kapanınca oynatma **varsayılan olarak durdurulur**;
    // arka planda yalnız ses düğmesi açıksa bağlantı durdurmadan bırakılır (ses sürer).
    DisposableEffect(Unit) {
        val connection =
            Playback.connect(
                context = context,
                onReady = { controller = it },
                onError = {
                    connectionError = "${it.javaClass.simpleName}: ${LogRef.redact(it.message.orEmpty())}"
                },
                onEnforced = { outcome = it },
            )
        onDispose {
            // Arka planda ses açıksa ya da başka bir video oynatıcıya geçtiyse eski ekranın
            // çıkışı yeni oynatmayı durdurmaz; bağlantı sessizce bırakılır.
            val playingOther = PlaybackRuntime.nowPlaying?.videoId?.let { it != videoId } == true
            if (container.backgroundPlaybackAllowed || playingOther) {
                connection.release(context)
            } else {
                connection.stopAndRelease(context)
            }
        }
    }

    // Servis bayrağı sıfırlarsa (video bitti, bütçe/pencere, bildirimden durdur) düğme de kapanır.
    DisposableEffect(Unit) {
        val listener: (Boolean) -> Unit = { active -> backgroundAudio = active }
        PlaybackRuntime.addBackgroundAudioListener(listener)
        onDispose { PlaybackRuntime.removeBackgroundAudioListener(listener) }
    }

    // **Parlaklık geri verilir** (denetim `player-ui.md` #4; kopya: Flow
    // `ui/screens/player/effects/PlayerWindowEffects.kt:117-119` + `MainActivity.onStop`):
    // jest ne yazdıysa, oynatıcıdan çıkarken pencereye `BRIGHTNESS_OVERRIDE_NONE` (-1 = sistem)
    // yazılır. Eksikliği, süreç ölene kadar tüm uygulamayı kısık bırakıyordu.
    DisposableEffect(windowBrightness) {
        onDispose { windowBrightness.restore() }
    }

    // Kaynağı **servis** kurar: burada yalnızca video kimliği gidiyor (URL değil).
    // Kuyruk varsa aynı servis sıradaki öğelere kendi geçer ve her birini yeniden kapıdan
    // geçirir; atlanan öğe [PlaybackRuntime.lastSkip] + dinleyicilerle buraya düşer.
    LaunchedEffect(controller, videoId, attempt) {
        val ready = controller ?: return@LaunchedEffect
        // Aynı video arka planda çalıyorsa yeniden hazırlama: ses kesilmesin; görüntü
        // düğmeyle geri gelir (ticket 84). Yeniden deneme (`attempt > 0`) hazırlar.
        if (
            attempt == 0 &&
            container.backgroundPlaybackAllowed &&
            PlaybackRuntime.nowPlaying?.videoId == videoId
        ) {
            return@LaunchedEffect
        }
        val option = retryOption
        if (queue != null && option == null) {
            Playback.prepareQueue(
                controller = ready,
                ids = queue.ids,
                startIndex = queue.startIndex,
                onOutcome = { outcome = it },
            )
        } else {
            Playback.prepare(
                controller = ready,
                videoId = videoId,
                // "Tekrar dene" videoyu başa almaz: konum o anki yerden geri gider.
                startPositionMs = retryFromMs,
                option = option,
                onOutcome = { outcome = it },
            )
        }
    }

    BackHandler { onBack() }

    // ---------------------------------------------------------------- oynatıcı durumu
    var isPlaying by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    // **Oynatıcının kendi durumu** (`Player.STATE_*`): "bitti mi" tahmini değil, kararı bu
    // veriyor (`PlayerSeekPolicy.ended`). 250 ms'lik yoklamada tazeleniyor — `Player.Listener`
    // da olurdu ama bu ekran zaten dört alanı aynı yerden okuyor.
    var playbackState by remember { mutableIntStateOf(Player.STATE_IDLE) }
    var tracks by remember { mutableStateOf<Tracks?>(null) }
    // **İstatistikler sayfası** (2026-12-16): 250 ms yoklamasında tazelenen ek ölçümler.
    var bufferedPositionMs by remember { mutableLongStateOf(0L) }
    var isLoadingNow by remember { mutableStateOf(false) }
    var runtimeMetrics by remember { mutableStateOf(PlaybackRuntime.metrics) }
    // Metin izleri düz liste: seçicideki satır (`SubtitleOption.index`) ile aynı sırada.
    val subtitleTracks = remember(tracks) { textTracksOf(tracks) }
    // Ses parçaları da **düz liste**: menüdeki satır (`PlayerSettingsState.currentAudioTrack`)
    // `Tracks.groups`'u aynı şekilde düzleştiriyor; iki ayrı kural iki ayrı satır demek olurdu.
    val audioTracks = remember(tracks) { audioTracksOf(tracks) }
    // **Kalite listesi** servisten gelir, `Tracks`'ten değil: bizim DASH MPD'miz tek
    // `Representation` taşıyor (upstream extractor çok-temsilli VOD üreticisi sunmuyor),
    // yani `currentTracks` her zaman **tek** video izi gösterir. Menüdeki öteki satırlar
    // hazırlama anında üretilen seçenek listesidir (`PlaybackRuntime.preparedQuality`).
    // Adres taşımaz; seçim `Playback.prepare(option = …)` ile kimlik olarak geri döner.
    // **Compose durumu (2026-12-17):** 250 ms'lik yoklamada tazelenir; aksi hâlde kalite
    // geçişi duraklatılmışken/konum değişmezken rozet eski (360p) seçenekte kalabiliyordu.
    var preparedQuality by remember { mutableStateOf(PlaybackRuntime.preparedQuality) }
    // Varsayılan karar bu video için uygulandı mı? `null` = henüz. Değer **medya öğesi
    // kimliği**: kuyrukta sıradaki video açıldığında ekran aynı kalır (`videoId` değişmez),
    // yani "hangi video için uygulandı" bilgisi videoId ile tutulamaz.
    var subtitlesResolvedFor by remember(videoId) { mutableStateOf<String?>(null) }

    /** Şu an oynayan **medya öğesi** kimliği (kuyrukta videoId'den farklı olabilir). */
    fun currentMediaId(): String = controller?.currentMediaItem?.mediaId ?: videoId

    // ------------------------------------------------------------------ canlı yayın (ticket 37)
    //
    // "Canlı mı" bilgisi **yayınlanan künyeden** geliyor: `:app` `VideoStreams`'i görmez
    // (ADR-0001), servis ise DTO'daki bayrağı `PlaybackRuntime.NowPlaying`e kopyalıyor.
    // Anahtar ekrandaki `videoId` değil **o an oynayan medya öğesi** kimliği: kuyrukta
    // sıradaki video açıldığında ekran aynı kalıyor.
    val playingIsLive = PlaybackRuntime.nowPlaying?.takeIf { it.videoId == currentMediaId() }?.isLive == true

    /**
     * Canlı uçtan gecikme (ms) — "Canlıya dön" düğmesinin tek girdisi.
     *
     * `Player.getCurrentLiveOffset()` canlı olmayan içerikte `C.TIME_UNSET` döndürüyor;
     * 250 ms'lik yoklama bu değeri de okuyor (yeni bir dinleyici kurmadan).
     */
    var liveOffsetMs by remember { mutableLongStateOf(C.TIME_UNSET) }

    /**
     * **"Yayın sona erdi"** (ticket 37) — servis yayın bitince yayınlıyor.
     *
     * Tek satır, tek düğme yok: yapılacak bir şey yok, oynatma durdu. Kalıcı bir kart
     * göstermek, çocuğa "tekrar dene" vaadi olurdu; yayın bittiyse tekrar denenecek bir
     * şey yok. `consumeLiveEnded` **ekran açılmadan önce** biten yayını da yakalıyor.
     */
    var liveEnded by remember { mutableStateOf(PlaybackRuntime.consumeLiveEnded()) }
    DisposableEffect(Unit) {
        val listener: (PlaybackRuntime.LiveEnded) -> Unit = { notice ->
            // Yalnız **bu ekranda** oynayan video için: kuyrukta başka bir öğeye geçilmişse
            // eski yayının cümlesi yeni videonun üstüne düşmemeli.
            if (notice.videoId == currentMediaId()) liveEnded = notice else liveEnded = null
        }
        PlaybackRuntime.addLiveEndedListener(listener)
        onDispose { PlaybackRuntime.removeLiveEndedListener(listener) }
    }

    /**
     * **Oynatma arızası** (ticket 40) — servis yayınlar, ekran gösterir.
     *
     * İki yol var çünkü arıza her an gelebilir: `consumePlayerFailure` ekran **açılmadan**
     * önce olanı yakalar (kuyruk sıradaki öğeye geçerken), dinleyici ekran açıkken olanı.
     * Yalnız **bu videoya** ait arıza gösterilir: kuyrukta başka bir öğeye geçildiyse eski
     * videonun cümlesi yenisinin üstüne düşmemeli (`LiveEnded` ile aynı kural).
     */
    var playerFailure by remember {
        mutableStateOf(
            PlaybackRuntime.consumePlayerFailure()?.takeIf { it.videoId == videoId }?.failure,
        )
    }
    DisposableEffect(Unit) {
        val listener: (PlaybackRuntime.PlayerFailureNotice?) -> Unit = { notice ->
            // `null` = "arıza bitti": başarılı bir hazırlama ya da durdurma kartı kaldırır.
            playerFailure = if (notice == null) {
                null
            } else if (notice.videoId == videoId || notice.videoId == currentMediaId()) {
                notice.failure
            } else {
                playerFailure
            }
        }
        PlaybackRuntime.addPlayerFailureListener(listener)
        onDispose { PlaybackRuntime.removePlayerFailureListener(listener) }
    }

    var isLooping by remember { mutableStateOf(false) }
    // Sessiz kısımları atla — oturum boyunca korunur, cihaz tercihine yazılır.
    var skipSilence by remember { mutableStateOf(container.store.skipSilence()) }
    // **"Önce hızlı aç"** tercihi (ayarlar → Oynatma; kalıcı, `ParentStore`). Sonraki hazırlamada geçerli.
    var fastStartEnabled by remember { mutableStateOf(container.store.preferAutoQuality()) }
    var speed by remember { mutableFloatStateOf(PlayerSessionSpeed.value) }
    var scrubbing by remember { mutableStateOf(false) }

    // Flow: yeni video açılırken hız politikası (`PlaybackSpeedPolicy`) uygulanır.
    LaunchedEffect(controller, videoId) {
        val ready = controller ?: return@LaunchedEffect
        speed = PlayerSessionSpeed.decideForNewVideo()
        runCatching { ready.setPlaybackSpeed(speed) }
            .onFailure { Log.w(TAG, "oynatma hızı uygulanamadı", it) }
    }

    // `Tracks` yalnız değiştiğinde okunur: her karede okumak ayarlar sayfasını gereksiz çizer.
    DisposableEffect(controller) {
        val ready = controller ?: return@DisposableEffect onDispose { }
        val listener =
            object : Player.Listener {
                override fun onTracksChanged(tracksValue: Tracks) {
                    tracks = tracksValue
                }

                override fun onRepeatModeChanged(repeatMode: Int) {
                    isLooping = repeatMode == Player.REPEAT_MODE_ONE
                }
            }
        ready.addListener(listener)
        tracks = ready.currentTracks
        isLooping = ready.repeatMode == Player.REPEAT_MODE_ONE
        // Tercih açıksa oynatma başlamadan uygula.
        Playback.setSkipSilence(ready, skipSilence)
        // Arka planda yalnız ses açıkken video izi kapalı kalır (yeniden bağlanmada da).
        if (backgroundAudio) Playback.setVideoTrackDisabled(ready, true)
        onDispose { ready.removeListener(listener) }
    }

    LaunchedEffect(controller) {
        val player = controller ?: return@LaunchedEffect
        while (true) {
            val state = player.playbackState
            val smoothHandover =
                PlaybackRuntime.fastHandover && player.playWhenReady && state != Player.STATE_ENDED
            // **Sessiz devir teslim** (2026-12-17): hızlı koddan tercih edilene geçerken kısa
            // yeniden hazırlama boyunca arayüz "oynatılıyor" kalır; eski kare korunur
            // (`PlayerView.setKeepContentOnPlayerReset(true)`), tampon göstergesi ve oynat/duraklat
            // ikonu yakıp sönmez; konum/süre/tampon çubuğu sıfıra düşmez.
            val visualState =
                if (smoothHandover && (state == Player.STATE_BUFFERING || state == Player.STATE_IDLE)) {
                    Player.STATE_READY
                } else {
                    state
                }
            playbackState = visualState
            buffering = visualState == Player.STATE_BUFFERING || visualState == Player.STATE_IDLE
            isPlaying = player.isPlaying || smoothHandover
            if (!smoothHandover) {
                durationMs = player.duration.coerceAtLeast(0L)
                // Canlı uçtan gecikme: düğmenin kararı bu sayıdan (`PlayerSeekPolicy`).
                liveOffsetMs = player.currentLiveOffset
                if (!scrubbing) positionMs = player.currentPosition.coerceAtLeast(0L)
                bufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L)
            }
            isLoadingNow = player.isLoading && !smoothHandover
            runtimeMetrics = PlaybackRuntime.metrics
            // `Tracks` dinleyicisi bazı kaynak değişimlerinde gecikebiliyor: rozet/istatistik
            // eski Format'ı (ör. 360p) göstermesin diye 250 ms'lik yoklamada tazele.
            val freshTracks = player.currentTracks
            if (freshTracks != tracks) tracks = freshTracks
            // Kalite seçenekleri/seçili seçenek de Compose durumu olarak tazelenir.
            if (preparedQuality !== PlaybackRuntime.preparedQuality) {
                preparedQuality = PlaybackRuntime.preparedQuality
            }
            val mediaIdNow = player.currentMediaItem?.mediaId
            if (mediaIdNow != null) {
                hadMedia = true
                PlaybackRuntime.qualityOf(mediaIdNow)?.selectedOption?.let { lastQualityOption = it }
            }
            delay(250L)
        }
    }

    // **Arka plan durdurmasından dönüş** (ADR-0013): ön plana dönüldüğünde oynatıcının
    // medyası boşalmışsa (arka plan durdurması) aynı video **kaldığı yerden** hazırlanır:
    // konum izleme deposundan (`START_FROM_RESUME`; `stopFunnel` konumu yazmayı bırakmıştı),
    // kalite son seçilen kimlikle korunur. `hadMedia` ilk açılışta tetiklemeyi önler;
    // arka planda ses modu açıksa medya boşaltılmadığından bu yol çalışmaz.
    DisposableEffect(controller, videoId) {
        val ready = controller
        if (ready == null) {
            onDispose { }
        } else {
            val observer =
                LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_START &&
                        hadMedia &&
                        ready.currentMediaItem == null &&
                        !backgroundAudio
                    ) {
                        hadMedia = false
                        Playback.prepare(
                            controller = ready,
                            videoId = videoId,
                            startPositionMs = Playback.START_FROM_RESUME,
                            option = lastQualityOption,
                            onOutcome = { outcome = it },
                        )
                    }
                }
            val lifecycle = ProcessLifecycleOwner.get().lifecycle
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
    }

    // **Ekran açık tutma yalnızca oynarken** (ticket 16): duraklatınca sistemin uyku süresi
    // işler. Tampon da sayılır — yükleme sırasında ekranın kapanması aynı hatanın ikizi.
    KeepScreenOnImmersive(keepScreenOn = isPlaying || buffering)

    // ----------------------------------------------------------------------- katmanlar
    var controlsVisible by remember { mutableStateOf(true) }
    var showRemaining by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var settingsOpen by remember { mutableStateOf(false) }
    var zoomed by remember { mutableStateOf(false) }

    LaunchedEffect(controlsVisible, interactionTick, isPlaying, scrubbing, settingsOpen) {
        if (!controlsVisible || settingsOpen) return@LaunchedEffect
        if (!isPlaying || scrubbing) return@LaunchedEffect
        delay(CONTROLS_AUTO_HIDE_MS)
        controlsVisible = false
    }

    // ------------------------------------------------------------------------ jestler
    // Flow: `PlayerGestureModifier` — yan ölü bölge sistemin geri jestinindir; en az 24 dp
    // (düğme navigasyonunda bile bir parmak ucu kadar kenar serbest kalır).
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val systemGestures = ComposeWindowInsets.systemGestures
    val sideEdgeIgnorePx =
        remember(density, layoutDirection, systemGestures) {
            maxOf(
                systemGestures.getLeft(density, layoutDirection).toFloat(),
                systemGestures.getRight(density, layoutDirection).toFloat(),
                with(density) { 24.dp.toPx() },
            )
        }

    var hudTick by remember { mutableIntStateOf(0) }
    // `-1` = "pencere parlaklığa karışmıyor" (otomatik). Jestin tohumu bu değer değil,
    // **pencerenin kendisi** (`windowBrightness.read()`): 0f tohumu ilk dikey jesti %0'dan
    // başlatıp "ilk aşağı sürükleme çalışmıyor" hissini üretiyordu (denetim `player-ui.md` #3).
    var brightnessLevel by remember { mutableFloatStateOf(BRIGHTNESS_OVERRIDE_NONE) }
    var showBrightness by remember { mutableStateOf(false) }
    var volumeLevel by remember { mutableFloatStateOf(0f) }
    var showVolume by remember { mutableStateOf(false) }

    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    val maxVolume =
        remember(audioManager) {
            audioManager?.let { am -> runCatching { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(15) } ?: 15
        }

    LaunchedEffect(audioManager) {
        val am = audioManager ?: return@LaunchedEffect
        volumeLevel = (am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume.coerceAtLeast(1))
    }

    LaunchedEffect(hudTick, showBrightness) {
        if (!showBrightness) return@LaunchedEffect
        delay(700L)
        showBrightness = false
    }
    LaunchedEffect(hudTick, showVolume) {
        if (!showVolume) return@LaunchedEffect
        delay(700L)
        showVolume = false
    }

    /**
     * Mutlak seek — **politikadan geçerek** (`PlayerSeekPolicy.seekTarget`).
     *
     * Eski hâli `targetMs.coerceIn(0L, durationMs)` idi: süre bilinmiyorken (`0`) hedef
     * her zaman **0** oluyordu, yani şeride dokunmak videoyu başa sarıyordu (denetim
     * `player-core.md` #5). Şimdi süre bilinmiyorsa istek **yutulur**.
     */
    fun seekTo(targetMs: Long) {
        val player = controller ?: return
        // Canlıda seek isteği **yutulur** (ticket 37): şerit zaten çizilmiyor, ±10 sn
        // düğmeleri yok, sürükleme sahiplenilmiyor; bu son savunma katmanı (çift dokunma).
        when (val target = PlayerSeekPolicy.seekTarget(targetMs, durationMs, isLive = playingIsLive)) {
            SeekTarget.Ignore -> {
                interactionTick++
                return
            }

            is SeekTarget.Position -> {
                player.seekTo(target.positionMs)
                positionMs = target.positionMs
                interactionTick++
            }
        }
    }

    fun seekBy(deltaMs: Long) = seekTo(positionMs + deltaMs)

    /**
     * Oynat/duraklat — **bitmiş videoda baştan başlatır**.
     *
     * Media3'te `play()` yalnız `setPlayWhenReady(true)`; `STATE_ENDED`'da iç motor iş
     * üretmiyor, yani düğme ölü kalıyordu (`player-ui.md` #1). Ürün kuralı: bitmiş video
     * baştan başlar — `seekTo(0)` + `play()`.
     */
    fun playOrReplay() {
        val player = controller ?: return
        val ended = PlayerSeekPolicy.ended(
            playbackState = player.playbackState,
            isPlaying = player.isPlaying,
            positionMs = player.currentPosition,
            durationMs = player.duration,
        )
        when (PlayerSeekPolicy.playAction(ended = ended, isPlaying = player.isPlaying)) {
            PlayAction.Pause -> player.pause()
            PlayAction.Play -> player.play()
            PlayAction.Restart -> {
                // **Canlı yayında "tekrar oynat" yok** (ticket 37): yayın bittiyse yeniden
                // başlatılacak bir kayıt yok, süren bir yayında ise bitmiş sayılmaz.
                if (playingIsLive) return
                // Konum **yerelde** de sıfırlanıyor: 250 ms'lik yoklama gelene kadar
                // şerit eski uçta kalmasın. `playbackState` bilinçli olarak yazılmıyor —
                // `MediaController` durumu oturumdan alıyor, burada taklit etmek yalan olurdu.
                player.seekTo(0L)
                player.play()
                positionMs = 0L
            }
        }
        interactionTick++
    }

    fun applySpeed(next: Float) {
        val player = controller ?: return
        speed = PlaybackSpeedPolicy.apply(next, PlayerSessionSpeed::remember)
        runCatching { player.setPlaybackSpeed(speed) }
            .onFailure { Log.w(TAG, "oynatma hızı uygulanamadı", it) }
        interactionTick++
    }

    fun toggleLoop(next: Boolean) {
        controller?.repeatMode = if (next) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        isLooping = next
    }

    fun setTrackTypeDisabled(disabled: Boolean) {
        val player = controller ?: return
        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, disabled)
                .build()
    }

    /**
     * **Arka planda oynat** (ticket 84, ADR-0013): açıkken video izi kapanır, bayrak açılır;
     * ikinci basışta aynı videonun görüntüsü geri gelir. Oynatma başına, kalıcı değil.
     */
    fun toggleBackgroundAudio() {
        val next = !backgroundAudio
        backgroundAudio = next
        container.backgroundPlaybackAllowed = next
        controller?.let { Playback.setVideoTrackDisabled(it, next) }
        interactionTick++
    }

    /**
     * Altyazı seçimini uygula — **önce doğrula, sonra yaz**.
     *
     * ## Neden bu kadar dikkatli (cihazdaki çökme)
     *
     * `TrackSelectionOverride` bir `TrackGroup` **nesnesi** taşır. Grup nesneleri her
     * yeniden hazırlamada yeniden üretilir (`SingleSampleMediaSource` çocukları her seferinde
     * yeni `TrackGroup` yapar), yani seçicide tutulan referans bir sonraki hazırlamada
     * **bayat**lar. Bayat grupla override yazmanın iki zararı var: (1) seçim **sessizce**
     * hiçbir şey yapmaz — ekran "altyazı açık" der, metin gelmez; (2) grup nesnesine
     * doğrudan indeksle erişen yol, o grup oynatıcının izlerinden kalktığında tutarsız
     * durumda kalır. Ürün sahibinin bildirdiği "altyazıyı açınca çöküyor" arızasının
     * tek şüpheli yolu buydu (ticket 34); aşağıdaki kontrol onu **temsil edilemez** hâle
     * getiriyor, çünkü bayat grupla parametre yazılmıyor.
     *
     * ## Kaynağı: LibreTube `AbstractPlayerService.kt:188-200` (`SET_CAPTION_TRACK`)
     *
     * Upstream, altyazıyı **grup nesnesiyle değil**, parçanın `language` + `roleFlags`
     * tercihiyle seçiyor ve bunu `trackSelector.updateParameters` ile yazıyor. Bu, yeniden
     * hazırlamaya dayanıklıdır: tercih oynatıcıda kalır, grup nesnesi saklanmaz. Biz aynı
     * iki tercihi yazıyoruz **ve** doğrulanmış grup için override'ı da ekliyoruz — override
     * `DefaultTrackSelector`'da tercihten üstündür, yani kullanıcının seçtiği **o satır**
     * kazanır; tercih ise yeniden hazırlamadan sonra seçimin dil olarak yaşamasını sağlar.
     *
     * @return `true` = seçim uygulandı; `false` = parça artık oynatıcıda yok (override
     *   temizlendi, metin türü kapatıldı). Çağıran, `false` gördüğünde arayüzü
     *   "altyazı yok" durumunda bırakmalı.
     */
    fun applyTextOverride(track: TextTrackRef): Boolean {
        val player = controller ?: return false

        // **Doğrulama**: parça gerçekten şu anki izlerde mi? Grup **aynı nesne** olarak ve
        // indeks de grubun içinde olmak zorunda. Bayat referansı yazmak yerine hiçbir şey
        // yapmıyoruz: "seçim tutmuş gibi görünüp tutmaması" bu projede yasak desen.
        val live = player.currentTracks.groups.firstOrNull { group ->
            group.type == C.TRACK_TYPE_TEXT &&
                group.mediaTrackGroup == track.group.mediaTrackGroup &&
                track.trackIndex in 0 until group.length
        }
        if (live == null) {
            Log.w(
                TAG,
                "altyazı izi oynatıcıda yok: ${track.languageTag} (grup bayat) — seçim yazılmadı",
            )
            setTrackTypeDisabled(true)
            return false
        }

        val roleFlags = live.getTrackFormat(track.trackIndex).roleFlags
        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                // Yeniden hazırlamaya dayanıklı kısım (LibreTube): dil + rol bayrağı
                // tercihi oynatıcıda kalır, grup nesnesi saklanmaz.
                .apply {
                    track.languageTag?.let { setPreferredTextLanguage(it) }
                    setPreferredTextRoleFlags(roleFlags)
                }
                // Anlık, kesin seçim: **doğrulanmış** grup nesnesi.
                .setOverrideForType(
                    TrackSelectionOverride(live.mediaTrackGroup, track.trackIndex),
                )
                .build()
        return true
    }

    /** Tek parça seç (ya da `null` = kapat) ve kararı **oturum belleğine** yaz. */
    fun chooseSubtitle(track: TextTrackRef?) {
        if (track == null) {
            PlayerSessionSubtitles.rememberOff()
            setTrackTypeDisabled(true)
        } else if (applyTextOverride(track)) {
            PlayerSessionSubtitles.rememberOn(track.languageTag)
        } else {
            // Parça oynatıcıda **yok** (grup bayat): tercih "açık" yazılsaydı ekran
            // altyazının açık olduğunu söylerken hiçbir metin görünmezdi.
            PlayerSessionSubtitles.rememberOff()
            setTrackTypeDisabled(true)
        }
        subtitlesResolvedFor = currentMediaId()
        interactionTick++
    }

    /**
     * Ses parçası seçimini uygula — **önce doğrula, sonra yaz** (`applyTextOverride` deseni).
     *
     * `TrackSelectionOverride` bir `TrackGroup` **nesnesi** taşır ve o nesneler her yeniden
     * hazırlamada yenilenir. Bu yüzden seçim **kimlikle** doğrulanıyor: karar
     * [PlayerAudioChoice]'da (saf, test edilmiş), kimlik **canlı** `currentTracks`'ten
     * yeniden hesaplanıp karşılaştırılıyor. Eşleşme yoksa önceki override **temizlenir** ve
     * `false` dönülür: ekranın "seçili" demesi ile sesin gerçekten değişmesi ayrışmasın.
     *
     * Doğrulamayı `runCatching` ile yumuşatmak yasak deseni geri getirirdi (sessiz başarısız
     * seçim); kural açıkça yazılıyor.
     */
    fun applyAudioOverride(track: AudioTrackRef): Boolean {
        val player = controller ?: return false
        val liveGroups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val decision =
            PlayerAudioChoice.decide(
                live = liveGroups.map { group -> PlayerAudioChoice.LiveAudioGroup(
                    groupId = group.mediaTrackGroup.id,
                    languages = audioLanguagesOf(group),
                ) },
                wantedIdentity = audioIdentityOf(track.group),
                trackIndex = track.trackIndex,
            )

        val live = when (decision) {
            is PlayerAudioChoice.Decision.Clear -> null
            is PlayerAudioChoice.Decision.Apply ->
                liveGroups.firstOrNull { it.mediaTrackGroup.id == decision.groupId }
        }
        if (decision !is PlayerAudioChoice.Decision.Apply || live == null) {
            // Parça oynatıcıda yok (grup bayat / video değişti): uydurma override yazılmaz,
            // eskisi de kalkar — yoksa "seçili görünen ama uygulanmamış" durum kalırdı.
            Log.w(TAG, "ses parçası oynatıcıda yok: ${track.languageTag} — seçim yazılmadı")
            player.trackSelectionParameters =
                player.trackSelectionParameters
                    .buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    .build()
            return false
        }

        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                // Yeniden hazırlamaya dayanıklı kısım: dil tercihi oynatıcıda kalır, grup
                // nesnesi saklanmaz (kalite değişiminden sonra seçim dil olarak yaşar).
                .apply { decision.language?.let { setPreferredAudioLanguage(it) } }
                // Anlık, kesin seçim: **canlı** grup nesnesi.
                .setOverrideForType(
                    TrackSelectionOverride(live.mediaTrackGroup, decision.trackIndex),
                )
                .build()
        Log.i(
            TAG,
            "ses izi seçildi: dil=${decision.language ?: "-"} parça=${decision.trackIndex} " +
                "grup=${live.mediaTrackGroup.id}",
        )
        return true
    }

    /** Menü satırı → seçim. `null` (satır yok) hiçbir şey yazmaz. */
    fun chooseAudioTrack(track: AudioTrackRef?) {
        if (track == null) return
        applyAudioOverride(track)
        interactionTick++
    }

    fun setSubtitlesEnabled(enabled: Boolean) {
        if (!enabled) {
            chooseSubtitle(null)
            return
        }
        // **Açık istek** (CC hapı / ayar satırı): önce oturumun/cihazın dili, uyan yoksa ilk
        // parça. Burada "hiçbir şey yapmamak", düğmenin çalışmadığı hissini verirdi. Bu yol
        // yalnız kullanıcı dokunuşunda çalışır — **varsayılan açık** tercihi bu yolu
        // kullanmaz (aşağıdaki tek seferlik efekt), yoksa rastgele dil açardı (ticket 16).
        val wanted = PlayerSessionSubtitles.languageTag ?: PlayerSubtitleChoice.deviceLanguageTag()
        val chosen =
            PlayerSubtitleChoice.bestMatch(
                candidates = subtitleTracks,
                preferredLanguageTag = wanted,
                tagOf = { it.languageTag },
                isAutoGenerated = { it.isAutoGenerated },
            ) ?: subtitleTracks.firstOrNull()
        chooseSubtitle(chosen)
    }

    // **Varsayılan** altyazı kararı her video için **bir kez** uygulanır: her `tracks`
    // değişiminde uygulansaydı kullanıcının seçimini geri alırdı (iz seçimi `currentTracks`'i
    // değiştirir, o da bu efekti yeniden tetikler).
    LaunchedEffect(controller, videoId, tracks) {
        val player = controller ?: return@LaunchedEffect
        val mediaId = player.currentMediaItem?.mediaId ?: videoId
        // Karar **medya öğesi + seçili kalite** için bir kez: kalite değişimi kaynağı
        // yeniden kurar ve metin izlerinin grup **nesneleri** yenilenir. Yalnız medya
        // öğesine bakılsaydı eski karar "uygulanmış" sayılır ve altyazı sessizce kaybolurdu.
        val resolvedKey = mediaId + "#" + (PlaybackRuntime.qualityOf(mediaId)?.selectedOption ?: "-")
        if (subtitlesResolvedFor == resolvedKey) return@LaunchedEffect

        val wanted = PlayerSessionSubtitles.isEnabled(container.subtitleDefaultOn())

        // Önceki videonun kararı yeni videoya taşınmaz: grup nesneleri başka, override
        // sessizce hiçbir şey yapmazdı.
        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !wanted)
                .build()

        if (!wanted) {
            subtitlesResolvedFor = resolvedKey
            return@LaunchedEffect
        }

        if (subtitleTracks.isEmpty()) {
            // `tracks` boş = kaynak henüz hazırlanıyor, metin izleri sonra bildirilebilir:
            // bekle. Gruplar var ama metin yok = videoda altyazı yok: tercih açık olsa da
            // açılmaz (`availableSubtitles.isEmpty()` → CC hapı zaten görünmez).
            if (tracks?.groups?.isNotEmpty() == true) {
                setTrackTypeDisabled(true)
                subtitlesResolvedFor = resolvedKey
            }
            return@LaunchedEffect
        }

        val chosen =
            PlayerSubtitleChoice.bestMatch(
                candidates = subtitleTracks,
                preferredLanguageTag =
                    PlayerSessionSubtitles.languageTag ?: PlayerSubtitleChoice.deviceLanguageTag(),
                tagOf = { it.languageTag },
                isAutoGenerated = { it.isAutoGenerated },
            )
        if (chosen == null) {
            // Cihaz diline uyan parça yok: **rastgele dil açılmaz**. Anlamadığı dilde altyazı,
            // altyazısızlıktan kötüdür.
            setTrackTypeDisabled(true)
        } else if (!applyTextOverride(chosen)) {
            // İz bildirilmiş görünüyordu ama uygulanamadı (grup bayat): metin türü kapatılır,
            // ekran "açık" demez — `chooseSubtitle` ile aynı kural.
            setTrackTypeDisabled(true)
        }
        subtitlesResolvedFor = resolvedKey
    }

    /**
     * **Kalite değiştir** — kaynağı seçilen temsille yeniden hazırla, konumu koru.
     *
     * Kaynak: LibreTube `services/AbstractPlayerService.kt:173-180` (`SET_RESOLUTION`) ve
     * `ui/views/CustomExoPlayerView.kt:1015-1044` (`onQualityClicked`). Upstream kaliteyi
     * `TrackSelectionParameters` ile seçiyor çünkü onun kaynağı tüm temsilleri taşıyor.
     * **Bizim kaynağımız taşımıyor**: `NewPipeExtractor v0.27.1` çok-temsilli VOD MPD'si
     * üretmiyor (yalnız `YoutubeProgressiveDashManifestCreator`, tek `Representation`).
     * Bu yüzden kalite seçimi = seçilen temsille **yeniden hazırlama** — LibreTube'ın
     * SABR'sız yolda yaptığının aynısı.
     *
     * Konum `QualitySwitch.startPositionMs` ile **açıkça** gönderilir: `prepare()` tek başına
     * videoyu 0'a döndürürdü. Oturum durmaz: aynı `ExoPlayer`, aynı medya öğesi kimliği,
     * aynı bildirim.
     */
    fun chooseQuality(option: QualityOption) {
        val player = controller ?: return
        // Kimliksiz satır seçilemez: `streamKey` olmayan tek satırlı yedek menü seçim sunmaz.
        val id = option.streamKey ?: return
        val mediaId = player.currentMediaItem?.mediaId ?: videoId
        // Zaten seçili olanı yeniden hazırlamak oynatmayı boşuna keserdi.
        if (PlaybackRuntime.qualityOf(mediaId)?.selectedOption == id) return

        subtitlesResolvedFor = null
        Playback.prepare(
            controller = player,
            videoId = mediaId,
            startPositionMs = QualitySwitch.startPositionMs(player.currentPosition),
            option = id,
            onOutcome = { outcome = it },
        )
        interactionTick++
    }

    // --------------------------------------------------------------------- bütçe rozeti
    // Tek okuma: ilk değer `remember` başlangıcında, sonra her tikte bir `usageToday()`.
    val initialUsage = remember { container.usageToday() }
    var remainingMinutes by remember { mutableStateOf(initialUsage.remaining?.value) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(10_000L)
            remainingMinutes = container.usageToday().remaining?.value
        }
    }

    // --------------------------------------------------------------- kuyruk: "atlandı"
    // Ekran **açılmadan önce** atlanan öğe de görünsün: `consumeSkip` bir kez okur, yoksa
    // kalıcı bir şerit olmayan bir sorun gibi dururdu (ticket 21 §7.6).
    var skipped by remember { mutableStateOf(PlaybackRuntime.consumeSkip()) }
    DisposableEffect(Unit) {
        val listener: (PlaybackRuntime.SkippedItem) -> Unit = { skipped = it }
        PlaybackRuntime.addSkipListener(listener)
        onDispose { PlaybackRuntime.removeSkipListener(listener) }
    }
    // Şerit bloklamaz ve ~4 sn sonra kendiliğinden gider: oynatma durmaz, kart değildir.
    LaunchedEffect(skipped) {
        if (skipped == null) return@LaunchedEffect
        delay(SKIP_NOTICE_MS)
        skipped = null
    }

    // ------------------------------------------------------------------ listeye ekle
    // Kanal kimliği bu ekranda **yok** (bilerek: burada adres/kaynak bilgisi tutulmuyor).
    // Künye oynatma katmanından gelir — `PlaybackRuntime.nowPlaying`, adres taşımaz.
    var addToPlaylist by remember { mutableStateOf(false) }
    val nowPlaying = PlaybackRuntime.nowPlaying

    // Kalite listesi **hazırlanan** öğe için: kuyrukta sıradaki video açıldığında liste de
    // onunla değişir (medya öğesi kimliği anahtardır, ekrandaki `videoId` değil).
    val qualityOfPlayingItem =
        preparedQuality?.takeIf { quality -> quality.videoId == currentMediaId() }
    val isLiveNow = playingIsLive
    val stateLabel =
        when {
            isPlaying -> "Oynatılıyor"
            playbackState == Player.STATE_BUFFERING -> "Tamponlanıyor"
            playbackState == Player.STATE_READY -> "Hazır (duraklatıldı)"
            playbackState == Player.STATE_ENDED -> "Bitti"
            playbackState == Player.STATE_IDLE -> "Boşta"
            else -> "Bilinmiyor"
        }
    val selectedQualityOption =
        qualityOfPlayingItem?.selectedOption?.let { id ->
            qualityOfPlayingItem.options.firstOrNull { it.id == id }
        }
    val selectedVideoFormat = remember(tracks) { selectedFormatOf(tracks, C.TRACK_TYPE_VIDEO) }
    val selectedAudioFormat = remember(tracks) { selectedFormatOf(tracks, C.TRACK_TYPE_AUDIO) }
    val statsSnapshot =
        PlayerStatsSnapshot(
            sourcePath = (outcome as? PlaybackOutcome.Prepared)?.sourcePath,
            qualityOption =
                selectedQualityOption?.let { option ->
                    buildString {
                        append(option.id)
                        if (option.height > 0) append(" · ${option.height}p")
                        if (option.codec.isNotBlank()) append(" · ${option.codec}")
                        if (option.bitrate > 0) append(" · ${option.bitrate / 1000} kbps")
                    }
                },
            qualityOptionsCount = qualityOfPlayingItem?.options?.size ?: 0,
            videoWidth = selectedVideoFormat?.width ?: 0,
            videoHeight = selectedVideoFormat?.height ?: 0,
            videoFps = selectedVideoFormat?.frameRate ?: 0f,
            videoCodec = selectedVideoFormat?.codecs,
            videoMime =
                selectedVideoFormat?.sampleMimeType ?: selectedVideoFormat?.containerMimeType,
            videoBitrate = selectedVideoFormat?.bitrate ?: 0,
            videoDecoder = runtimeMetrics.videoDecoder,
            videoRenderedFrames = runtimeMetrics.videoRenderedFrames,
            videoDroppedFrames = runtimeMetrics.videoDroppedFrames,
            audioCodec = selectedAudioFormat?.codecs,
            audioMime =
                selectedAudioFormat?.sampleMimeType ?: selectedAudioFormat?.containerMimeType,
            audioBitrate = selectedAudioFormat?.bitrate ?: 0,
            audioSampleRate = selectedAudioFormat?.sampleRate ?: 0,
            audioChannels = selectedAudioFormat?.channelCount ?: 0,
            audioLanguage = selectedAudioFormat?.language,
            audioDecoder = runtimeMetrics.audioDecoder,
            bandwidthEstimateBps = runtimeMetrics.bandwidthEstimateBps,
            stateLabel = stateLabel,
            isPlaying = isPlaying,
            isLoading = isLoadingNow,
            isLive = isLiveNow,
            liveOffsetMs = liveOffsetMs,
            positionMs = positionMs,
            durationMs = durationMs,
            bufferedPositionMs = bufferedPositionMs,
            bufferAheadMs = (bufferedPositionMs - positionMs).coerceAtLeast(0L),
            playbackSpeed = speed,
        )
    val settingsState =
        PlayerSettingsState.from(
            tracks = tracks ?: Tracks.EMPTY,
            playbackSpeed = speed,
            isLooping = isLooping,
            isSkipSilenceEnabled = skipSilence,
            videoOptions = qualityOfPlayingItem?.options.orEmpty(),
            selectedVideoOption = qualityOfPlayingItem?.selectedOption,
            // Hız satırı/hapı canlıda **hiç** çizilmiyor (ticket 37).
            isLive = isLiveNow,
            statistics = statsSnapshot,
            fastStartEnabled = fastStartEnabled,
        )
    val subtitlesEnabled = settingsState.selectedSubtitleIndex != null

    val actions =
        PlayerControlActions(
            // Bitişte "baştan oynat" dalı dahil tek karar yeri (`PlayerSeekPolicy`).
            onPlayPause = { playOrReplay() },
            onSkipBack = { seekBy(-SKIP_MS) },
            onSkipForward = { seekBy(SKIP_MS) },
            onBack = onBack,
            onSettingsClick = {
                settingsOpen = true
                interactionTick++
            },
            onQualityClick = {
                settingsOpen = true
                interactionTick++
            },
            onSpeedClick = {
                settingsOpen = true
                interactionTick++
            },
            onFullscreenClick = {
                // Ürünümüzde ekran zaten tam ekran: Flow'un "resize" davranışı (harflendirme ↔
                // doldur) tek karşılığı. `PlayerView` interop kuralı bozulmuyor — yalnız mod.
                zoomed = !zoomed
                interactionTick++
            },
            onSubtitleClick = {
                setSubtitlesEnabled(!subtitlesEnabled)
                interactionTick++
            },
            onToggleRemainingTime = {
                showRemaining = !showRemaining
                interactionTick++
            },
            onAddToPlaylist = { addToPlaylist = true },
        )

    Box(modifier = Modifier.fillMaxSize().background(EytbMetrics.PlayerSurface)) {
        // Interop kuralı (bu dosyanın en riskli yeri): `PlayerView` **bir kez** kurulur,
        // `update` yalnızca `player` ve çözünürlük modunu bağlar, `onDispose` oynatmayı
        // **durdurmaz**.
        val playerView =
            remember {
                PlayerView(context).apply {
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    // Hızlı başlangıç → tercih geçişinde (ve yeni kaynak hazırlığında) son kare
                    // siyah shutter ile kesilmesin; yeni kare gelene kadar eski kare kalsın.
                    // Media3 PlayerView KDoc'u: "transitioning from playing one piece of media
                    // to another ... without clearing the view's content".
                    setKeepContentOnPlayerReset(true)
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { playerView },
            update = { view ->
                view.player = controller
                view.resizeMode =
                    if (zoomed) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
            },
        )

        // Flow'un `videoPlayerControls` zinciri: **önce** dokunuş, **sonra** sürükleme.
        val currentPositionState =
            rememberUpdatedState<() -> Long>(
                // **Canlı konum** (denetim `player-ui.md` #5): sürüklemenin tabanı 250 ms'lik
                // yoklamadan değil, oynatıcının o andaki konumundan okunur; yoklama yalnız
                // oynatıcı yokken devreye girer.
                PlayerPosition(
                    playerPosition = { controller?.currentPosition },
                    polledPosition = { positionMs },
                ),
            )
        val durationState = rememberUpdatedState(durationMs)
        val brightnessState = rememberUpdatedState<(Float) -> Unit> { level ->
            // Ham seviye saklanır: -1 "otomatik" demek ve `BrightnessOverlay` bunu öyle okuyor.
            // Jestin kendisi otomatikten çıkışı `AUTO_BRIGHTNESS_SEED` ile yapıyor.
            brightnessLevel = level
            hudTick++
        }
        val showBrightnessState =
            rememberUpdatedState<(Boolean) -> Unit> { visible ->
                showBrightness = visible
                if (visible) hudTick++
            }
        // Ses seviyesini **jest** uygular (`applyVolumeDrag` → `setStreamVolume`); burada yalnız
        // okunuş güncellenir, yoksa her karede iki kez yazılırdı.
        val volumeState =
            rememberUpdatedState<(Float) -> Unit> { level ->
                volumeLevel = level
                hudTick++
            }
        val showVolumeState =
            rememberUpdatedState<(Boolean) -> Unit> { visible ->
                showVolume = visible
                if (visible) hudTick++
            }
        val seekDragState = rememberUpdatedState<(Boolean) -> Unit> { dragging ->
            scrubbing = dragging
            if (dragging) controlsVisible = true
        }
        val seekAllowedState = rememberUpdatedState(!playingIsLive)
        val seekUpdateState = rememberUpdatedState<(Long, Long) -> Unit> { target, _ -> positionMs = target }
        val seekCancelState = rememberUpdatedState<(Boolean) -> Unit> { }
        val seekCommitState = rememberUpdatedState<(Long) -> Unit> { target -> seekTo(target) }
        val brightnessProviderState = rememberUpdatedState<() -> Float> { windowBrightness.read() }
        val volumeProviderState = rememberUpdatedState<() -> Float> { volumeLevel }
        val maxVolumeState = rememberUpdatedState(maxVolume)
        val audioManagerState = rememberUpdatedState(audioManager)
        val windowBrightnessState = rememberUpdatedState<WindowBrightness>(windowBrightness)
        val sideEdgeState = rememberUpdatedState(sideEdgeIgnorePx)

        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .pointerInput(durationMs) {
                        // `TapZone` birikimi (parity #18, `player-ui.md` #9): pencere 800 ms
                        // açıkken dokunuşlar **ilk** dokunuşun bölgesinde sayılır. Eskiden iki
                        // yan yana bölge vardı ve sınırın üstüne düşen ikinci dokunuş 
                        // kendi bölgesine gidiyordu: aynı yere iki kez dokunan çocuk bir geri
                        // bir ileri sarıyordu.
                        val tapZones = SeekTapAccumulator()
                        detectTapGestures(
                            onTap = {
                                controlsVisible = !controlsVisible
                                interactionTick++
                            },
                            onDoubleTap = { offset ->
                                val zone =
                                    tapZones.tap(
                                        x = offset.x,
                                        width = size.width.toFloat(),
                                        nowMs = android.os.SystemClock.uptimeMillis(),
                                    )
                                // Canlıda çift dokunmanın yanları **sarmaz**: iki yanda da
                                // oynat/duraklat. Sessizce yutulan bir sarma jesti, "bozuk"
                                // hissinden başka bir şey üretmez.
                                when {
                                    playingIsLive -> playOrReplay()
                                    zone == SeekTapZone.BACK -> seekBy(-SKIP_MS)
                                    zone == SeekTapZone.FORWARD -> seekBy(SKIP_MS)
                                    else -> playOrReplay()
                                }
                            },
                        )
                    }
                    .playerDragGestures(
                        currentPosition = currentPositionState,
                        duration = durationState,
                        onBrightnessChange = brightnessState,
                        onShowBrightnessChange = showBrightnessState,
                        onVolumeChange = volumeState,
                        onShowVolumeChange = showVolumeState,
                        onSeekDragChange = seekDragState,
                        onSeekDragUpdate = seekUpdateState,
                        onSeekCancelArmed = seekCancelState,
                        onSeekCommit = seekCommitState,
                        brightnessLevel = brightnessProviderState,
                        volumeLevel = volumeProviderState,
                        maxVolume = maxVolumeState,
                        audioManager = audioManagerState,
                        windowBrightness = windowBrightnessState,
                        sideEdgeIgnorePx = sideEdgeState,
                        haptics = haptics,
                        lastBrightnessApplied = remember { floatArrayOf(-2f) },
                        lastBrightnessAppliedAt = remember { longArrayOf(0L) },
                        seekAllowed = seekAllowedState,
                    ),
        )

        if (buffering) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center).padding(0.dp),
                color = PlayerScrimContent,
                strokeWidth = 2.dp,
            )
        }

        BrightnessOverlay(
            isVisible = showBrightness,
            brightnessLevel = { brightnessLevel },
            modifier = Modifier.align(Alignment.TopCenter).systemBarsPadding().padding(top = 64.dp),
        )
        VolumeOverlay(
            isVisible = showVolume,
            volumeLevel = { volumeLevel },
            modifier = Modifier.align(Alignment.TopCenter).systemBarsPadding().padding(top = 64.dp),
        )

        AnimatedVisibility(
            visible = controlsVisible && !settingsOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                VideoPlayerTopBar(
                    isFullscreen = true,
                    videoTitle = title,
                    channelName = null,
                    isSubtitlesEnabled = subtitlesEnabled,
                    showsSubtitlesToggle = settingsState.showsSubtitleControls,
                    topPadding = 0.dp,
                    horizontalPadding = { 4.dp },
                    verticalPadding = 4.dp,
                    rowMinHeight = 48.dp,
                    pillHeight = 32.dp,
                    actionButtonSize = 48.dp,
                    actionIconSize = 24.dp,
                    actionSpacing = 4.dp,
                    actions = actions,
                    modifier = Modifier.align(Alignment.TopCenter).systemBarsPadding(),
                )

                // **Arka planda oynat** — üst barın hemen altında, sol üstte (ticket 84).
                BackgroundAudioButton(
                    active = backgroundAudio,
                    onToggle = { toggleBackgroundAudio() },
                    modifier =
                        Modifier
                            .align(Alignment.TopStart)
                            .systemBarsPadding()
                            .padding(top = 56.dp, start = 12.dp),
                )

                PlayerTransportControls(
                    isPlaying = isPlaying,
                    hasEnded =
                        PlayerSeekPolicy.ended(
                            playbackState = playbackState,
                            isPlaying = isPlaying,
                            positionMs = positionMs,
                            durationMs = durationMs,
                        ),
                    showBufferingSpinner = buffering,
                    actions = actions,
                    modifier = Modifier.align(Alignment.Center),
                    isLayerVisible = { controlsVisible },
                    // Canlı yayında ±10 sn düğmeleri **çizilmez** (ticket 37).
                    isLive = playingIsLive,
                )

                PlayerBottomBar(
                    positionProvider = { positionMs },
                    duration = durationMs,
                    isFullscreen = zoomed,
                    showRemainingTime = showRemaining,
                    compactQualityLabel =
                        settingsState.effectiveQuality
                            .takeIf { it > 0 }
                            ?.let { height -> playerQualityBadgeLabel(compactPlayerQualityBadge("${height}p")) },
                    // Canlıda hız hapı **yok**: `showsSpeedControls` zaten `false`, ama
                    // hapın kendi kuralı da aynı bayrağa bakıyor (tek karar, iki yüzey).
                    speedIndicatorLabel =
                        speed
                            .takeIf { settingsState.showsSpeedControls && it != 1f }
                            ?.let { PlayerSessionSpeed.label() },
                    metrics = PlayerBottomBarMetrics(
                        // Görsel hap 32 dp kalır; **satır** en az dokunma hedefi kadar (48 dp)
                        // yüksek ki 48 dp'lik hedefler şeride taşıp jesti çalmasın (ticket 39).
                        pillHeight = 32.dp,
                        pillsRowMinHeight = PlayerTouchTargetSize,
                        actionSpacing = 8.dp,
                        horizontalPadding = { 12.dp },
                        seekbarHorizontalPadding = { 12.dp },
                        seekbarBottomPadding = { 8.dp },
                        expandIconSize = 20.dp,
                    ),
                    actions = actions,
                    onScrubProgress = { fraction ->
                        // Süre bilinmiyorken şerit belirsiz çiziliyor (`PlayerBottomBar`)
                        // ve sürüklenemiyor; yine de savunma: `fraction * 0 = 0` yazıp
                        // konumu başa almayalım.
                        if (durationMs > 0L) {
                            scrubbing = true
                            positionMs = (fraction * durationMs).toLong()
                        }
                    },
                    onScrubFinished = {
                        scrubbing = false
                        seekTo(positionMs)
                        interactionTick++
                    },
                    isLive = playingIsLive,
                    // Geride miyim? Ölçü `Player.getCurrentLiveOffset()`; eşik politikada.
                    showReturnToLive =
                        PlayerSeekPolicy.showsReturnToLive(playingIsLive, liveOffsetMs),
                    onReturnToLive = {
                        // Canlı uç Media3'ün kararı (`seekToDefaultPosition`): pencere
                        // kayıyor, hedefi oynatıcı biliyor. "Sarıyormuş gibi" bir konum
                        // hesabı iki saniye sonra yanlış olurdu.
                        controller?.seekToDefaultPosition()
                        interactionTick++
                    },
                    modifier = Modifier.align(Alignment.BottomCenter).systemBarsPadding(),
                    // **Kalan bütçe rozeti** — Flow'da yok, bizim ürünümüz.
                    trailingContent = {
                        EytbBudgetChip(remainingMinutes = remainingMinutes, onPlayer = true)
                    },
                )
            }
        }

        if (settingsOpen) {
            SettingsMenuDialog(
                playerState = settingsState,
                subtitlesEnabled = subtitlesEnabled,
                onDismiss = { settingsOpen = false },
                onSpeedSelected = { applySpeed(it) },
                onLoopToggle = { toggleLoop(it) },
                onSkipSilenceToggle = { enabled ->
                    skipSilence = enabled
                    container.store.saveSkipSilence(enabled)
                    controller?.let { Playback.setSkipSilence(it, enabled) }
                },
                onFastStartToggle = { enabled ->
                    fastStartEnabled = enabled
                    container.store.savePreferAutoQuality(enabled)
                    PlaybackRuntime.fastStartEnabled = enabled
                },
                onQualitySelected = { option -> chooseQuality(option) },
                onAudioTrackSelected = { index -> chooseAudioTrack(audioTracks.getOrNull(index)) },
                onSubtitleSelected = { index -> chooseSubtitle(subtitleTracks.getOrNull(index)) },
                onDisableSubtitles = { chooseSubtitle(null) },
            )
        }

        // **Atlandı şeridi** — kuyrukta izin verilmeyen öğe sessizce geçilmiyor (ticket 21).
        // Metin tek kaynaktan: sıra numarası + `refusalText`.
        skipped?.let { item ->
            SkippedNotice(
                item = item,
                modifier = Modifier.align(Alignment.TopCenter).systemBarsPadding().padding(top = 64.dp),
            )
        }

        // **"Yayın sona erdi"** (ticket 37) — tek satır, düğme yok. Servis oynatmayı zaten
        // durdurdu; buradaki cümle sessiz donmanın yerine geçiyor (ticket'ın tek kabulü).
        liveEnded?.let {
            Box(
                modifier = Modifier.fillMaxSize().background(Color(0xCC000000)).padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xF21A1712),
                    contentColor = PlayerScrimContent,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Yayın sona erdi",
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(20.dp),
                    )
                }
            }
        }

        if (addToPlaylist) {
            val info = nowPlaying?.takeIf { it.videoId == videoId }
            if (info != null) {
                AddToPlaylistSheet(
                    container = container,
                    videoId = dev.eytb.policy.VideoId(info.videoId),
                    channelId = info.channelId,
                    title = info.title,
                    durationSeconds = info.durationMs / 1000L,
                    thumbnailUrl = watchThumbnailUrl(info.videoId),
                    onDismiss = { addToPlaylist = false },
                )
            } else {
                // Künye henüz gelmedi (kaynak çözülüyor): yüzeyi açmıyoruz, sessizce kapatıyoruz.
                // Yanlış bir kanal kimliğiyle yazmak, listeyi yanlış yere koymak olurdu.
                addToPlaylist = false
            }
        }

        // ------------------------------------------------------------------ sonuç katmanı
        //
        // **İki ayrı kart, iki ayrı dil** (ticket 40):
        //  - Ret kartı: kapı "bu içerik izinli değil" dedi. Tek düğme: "Tamam".
        //  - Hata kartı ([PlayerFailureCard]): oynatma **başarısız oldu**. Türkçe tek cümle
        //    + çalışan tek düğme.
        // Karışırlarsa ebeveyn kapının çalıştığını sanır, çocuk "yasak" sanır. Bu yüzden
        // ayrı bileşen, ayrı başlık, ayrı etiket: `PlayerFailures.LABEL` yalnız bu kartta var.
        val current = outcome
        val refusal = (current as? PlaybackOutcome.Refused)?.reason
        // Çevrimdışı ipucunun tek girdisi: indirilmiş video var mı? (bir kez okunur)
        val hasDownloads = remember {
            runCatching {
                container.downloadCount(container.store.activeProfileId()) > 0
            }.getOrDefault(false)
        }
        // "Bir alt kalite" adayı menüden okunuyor: liste hazırlamada üretildi, ikinci bir
        // extraction yapılmıyor ve adres taşımıyor (yalnız seçenek kimliği).
        val failureQuality = PlaybackRuntime.qualityOf(currentMediaId())
        val lowerQuality = remember(failureQuality) {
            PlayerFailures.nextLowerOption(
                options = failureQuality?.options.orEmpty(),
                selectedOption = failureQuality?.selectedOption,
            )
        }
        // Arıza üç kaynaktan gelir: oynatıcı (servis yayınlar), oturum bağlantısı, hazırlama
        // sonucu. Üçü de **aynı** karta düşer; ham metin ekranda görünmez.
        val failure = playerFailure
            ?: connectionError?.let { PlayerFailures.connectionFailed(it) }
            ?: PlayerFailures.ofOutcome(current, lowerOption = lowerQuality, hasDownloads = hasDownloads)

        if (current is PlaybackOutcome.Unavailable) {
            Log.w(TAG, "oynatılamıyor: ${LogRef.redact(current.detail)}")
        }
        if (connectionError != null) {
            Log.w(TAG, "oturum bağlantısı kurulamadı: ${LogRef.redact(connectionError.orEmpty())}")
        }

        if (refusal != null) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color(0xCC000000)).padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xF21A1712),
                    contentColor = PlayerScrimContent,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = refusalText(refusal, container.window()),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        OutlinedButton(
                            onClick = {
                                // Kapı yeniden karar verir: kanal bu arada listeden çıkarıldıysa
                                // burada "izin yok" görünür, "teknik hata" değil.
                                outcome = null
                                connectionError = null
                                attempt++
                            },
                        ) { Text("Tamam") }
                    }
                }
            }
        }

        // Ret her zaman kazanır: kapı reddi varken hata kartı çizilmez.
        if (refusal == null && failure != null) {
            PlayerFailureCard(
                failure = failure,
                onPrimary = {
                    // **Gerçek yeniden hazırlama**: oynatıcı yeniden KURULMAZ (aynı
                    // `MediaController`, aynı oturum); servis `PrepareGeneration.begin()`
                    // ile yeni nesil açar, bayat sonuç düşer.
                    retryOption = (failure.action as? FailureAction.TryLowerQuality)?.option?.id
                    retryFromMs =
                        if (positionMs > 0L) positionMs else Playback.START_FROM_RESUME
                    playerFailure = null
                    outcome = null
                    connectionError = null
                    attempt++
                },
            )
        }
    }
}

/**
 * **Oynatma hatası kartı** (ticket 40) — ret kartından **ayrı** bileşen.
 *
 * Ret kartıyla (`Screen.Gate` / `refusalText`) karışmaması gereken üç somut fark:
 *
 * | | Ret kartı | Bu kart |
 * |---|---|---|
 * | Söylediği | "Bu video izinli kanallarda yok" | "Bu cihaz bu videoyu oynatamıyor" |
 * | Etiket | yok | "Oynatma sorunu" |
 * | Yüzey | ortada yuvarlak `Surface` (0xF2) | kart yok, doğrudan koyu zemin |
 * | Düğme | `OutlinedButton` "Tamam" | dolu `Button` "Tekrar dene" |
 *
 * Bileşen ayrı olmasının sebebi bir hata sınıfı değil: bu ekran **teknik arıza** anlatır,
 * orada **politika** konuşur. İkisini tek bileşende birleştirmek, iki ayrı gerekçeyi aynı
 * görsel dile mahkûm etmek olurdu (`PlayerFailure` KDoc'u).
 *
 * Renk uydurulmadı: oynatıcının mevcut scrim/metin renkleri (`PlayerScrimContent`).
 */
@Composable
private fun PlayerFailureCard(
    failure: PlayerFailure,
    onPrimary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            // Oynatıcıyı kapatır (ret kartından daha koyu): arkada oynayan bir şey yok.
            .background(Color(0xE6000000))
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = PlayerFailures.LABEL,
                style = MaterialTheme.typography.labelMedium,
                color = PlayerScrimContent.copy(alpha = 0.7f),
            )
            Text(
                text = failure.title,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium,
                color = PlayerScrimContent,
            )
            failure.hint?.let { hint ->
                Text(
                    text = hint,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PlayerScrimContent.copy(alpha = 0.8f),
                )
            }
            Button(onClick = onPrimary, modifier = Modifier.padding(top = 6.dp)) {
                Text(PlayerFailures.label(failure.action))
            }
        }
    }
}

/**
 * **Atlandı şeridi** — kuyrukta izin verilmeyen öğe sessizce geçilmediğinde.
 *
 * Metin **tek kaynaktan**: `"${'$'}{sıra}. video atlandı. "` + [refusalText]. Ayrı bir cümle
 * yazmak, aynı gerekçeyi iki farklı kelimeyle söylemek olurdu (`DenyTexts.kt` KDoc'u).
 *
 * Neden kart değil: kart oynatmayı durdurur ve tek düğme ister. Burada yapılacak bir şey
 * yok — sıradaki video zaten oynuyor. Bilgi verilir, engellenmez.
 */
@Composable
private fun SkippedNotice(
    item: PlaybackRuntime.SkippedItem,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.padding(horizontal = 16.dp),
        shape = RoundedCornerShape(12.dp),
        // Alt bar scrim'iyle aynı dil: oynatıcı yüzeyinde %72 siyah.
        color = Color(0xB8000000),
        contentColor = PlayerScrimContent,
    ) {
        Text(
            text = "${item.index + 1}. video atlandı. " + refusalText(item.reason),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

/**
 * Oynatıcının bildirdiği **metin izi**. Düz liste sırası `PlayerSettingsState`'in
 * `SubtitleOption.index`'i ile aynıdır: ikisi de `Tracks.groups`'u aynı şekilde düzleştirir,
 * yoksa seçicideki satıra dokunmak başka bir parçayı seçerdi.
 *
 * `isAutoGenerated` neden rol bayrağından: Media3'ün `Format`'ında "otomatik" alanı yok;
 * parçayı `:playback` kurarken `ROLE_FLAG_TRANSCRIBES_DIALOG` ile işaretliyoruz.
 */
private data class TextTrackRef(
    val group: Tracks.Group,
    val trackIndex: Int,
    val languageTag: String?,
    val isAutoGenerated: Boolean,
)

private fun textTracksOf(tracks: Tracks?): List<TextTrackRef> =
    tracks?.groups
        ?.filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }
        ?.flatMap { group ->
            (0 until group.length).map { index ->
                val format = group.getTrackFormat(index)
                TextTrackRef(
                    group = group,
                    trackIndex = index,
                    languageTag = format.language,
                    isAutoGenerated = (format.roleFlags and C.ROLE_FLAG_TRANSCRIBES_DIALOG) != 0,
                )
            }
        }
        .orEmpty()

/** Seçili video/ses izinin `Format`'ı — "İstatistikler" sayfası için (yoksa `null`). */
private fun selectedFormatOf(tracks: Tracks?, type: Int): Format? {
    val groups = tracks?.groups ?: return null
    for (group in groups) {
        if (group.type != type) continue
        for (index in 0 until group.length) {
            if (group.isTrackSelected(index)) return group.getTrackFormat(index)
        }
    }
    return null
}

/** Oynatıcının bildirdiği **ses izi**. Düz liste sırası `PlayerSettingsState`'in
 * `availableAudioTracks`'i ile aynıdır: ikisi de `Tracks.groups`'u aynı şekilde düzleştirir.
 * Kimlik `PlayerAudioChoice`'a verilir; seçim oynatma anında **canlı** grupla doğrulanır. */
private data class AudioTrackRef(
    val group: Tracks.Group,
    val trackIndex: Int,
    val languageTag: String?,
)

private fun audioTracksOf(tracks: Tracks?): List<AudioTrackRef> =
    tracks?.groups
        ?.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }
        ?.flatMap { group ->
            (0 until group.length).map { index ->
                AudioTrackRef(
                    group = group,
                    trackIndex = index,
                    languageTag = group.getTrackFormat(index).language,
                )
            }
        }
        .orEmpty()

private fun audioLanguagesOf(group: Tracks.Group): List<String?> =
    (0 until group.length).map { group.getTrackFormat(it).language }

@OptIn(UnstableApi::class)
private fun audioIdentityOf(group: Tracks.Group): String =
    PlayerAudioChoice.identityOf(
        groupId = group.mediaTrackGroup.id,
        languages = audioLanguagesOf(group),
        trackCount = group.length,
    )

/**
 * Immersive: sistem çubuklarını gizler, **oynarken** ekranın kapanmasını engeller, çıkarken
 * geri alır.
 *
 * Ekran açık tutma bilinçli olarak **koşullu** (`keepScreenOn`): ticket 16 "yalnızca oynatırken".
 * Koşulsuz bayrak, duraklatılmış bir oynatıcıda ekranı süresiz açık tutar — bütçeyi harcayan
 * çocuk için "cihazı bıraktım, açık kaldı" demek. Çağıran `isPlaying || buffering` veriyor.
 *
 * `androidx.core` `WindowCompat` yerine düz platform API'leri: proje yalnızca Compose
 * bağımlılıkları taşıyor, o yardımcı için yeni bir bağımlılık eklemek gereksiz.
 */
@Composable
private fun KeepScreenOnImmersive(keepScreenOn: Boolean) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() } ?: return
    val window = activity.window

    DisposableEffect(window) {
        val decor = window.decorView
        val previousVisibility = decor.systemUiVisibility

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            window.insetsController?.let { controller ->
                controller.hide(android.view.WindowInsets.Type.systemBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            decor.systemUiVisibility =
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }

        onDispose {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                window.insetsController?.show(android.view.WindowInsets.Type.systemBars())
            } else {
                @Suppress("DEPRECATION")
                decor.systemUiVisibility = previousVisibility
            }
        }
    }

    // Bayrak **ayrı** efektte: immersive ayarı ekran ömrü boyunca sabit, ekran açık tutma
    // oynatma durumuna bağlı. Birleştirmek, duraklatınca çubukların geri gelmesi demekti.
    DisposableEffect(window, keepScreenOn) {
        if (keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

private fun Context.findActivity(): android.app.Activity? {
    var current: Context? = this
    while (current is android.content.ContextWrapper) {
        if (current is android.app.Activity) return current
        current = current.baseContext
    }
    return null
}
