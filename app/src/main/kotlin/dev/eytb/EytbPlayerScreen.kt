package dev.eytb

import android.graphics.Color as AndroidColor
import android.util.Log
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.ui.PlayerView
import dev.eytb.playback.Playback
import dev.eytb.playback.PlaybackOutcome
import dev.eytb.ui.flow.ui.components.shared.MediaSeekBar
import dev.eytb.ui.flow.ui.components.shared.pressScale
import dev.eytb.ui.flow.ui.components.videoplayer.controls.PlayerControlActions
import dev.eytb.ui.flow.ui.components.videoplayer.controls.PlayerTimePill
import dev.eytb.ui.flow.ui.components.videoplayer.controls.PlayerTransportControls
import dev.eytb.ui.flow.ui.theme.PlayerScrimContent
import kotlinx.coroutines.delay

private const val TAG = "EytbPlayer"

/** Oynatıcıda double tap / ±10 sn düğmesinin adımı. */
private const val SKIP_MS = 10_000L

/**
 * Hız **oturum boyunca** kalır: oynatıcıdan çıkıp başka video açıldığında korunur, süreç
 * ölünce sıfırlanır. Ürün sahibi kararı: görünür `1×` hapı, jest değil.
 */
internal object PlayerSessionSpeed {
    var value: Float = 1f
        private set

    /** 1× → 1,25× → 1,5× → 2× → 1×. */
    fun cycle(): Float {
        value =
            when (value) {
                1f -> 1.25f
                1.25f -> 1.5f
                1.5f -> 2f
                else -> 1f
            }
        return value
    }

    fun label(): String =
        when (value) {
            1f -> "1×"
            1.25f -> "1,25×"
            1.5f -> "1,5×"
            else -> "2×"
        }
}

/**
 * Oynatıcı ekranı — üslup D (Flow).
 *
 * | Kural | Kaynak |
 * |---|---|
 * | Siyah yüzey, immersive, 16:9 letterbox | `docs/design/v1-screens.md` Ek |
 * | Yüzen hap: oynat 62/54 dp, ±10 sn 48/36 dp | kopya: `PlayerTransportControls.kt:49-53` |
 * | Scrub 3 dp / 2 dp köşe | kopya: `MediaSeekTrackDrawing.kt` (tasarım token'ı) |
 * | Süre 11 sp, dokununca geçen ↔ kalan | kopya: `PlayerTimePill.kt` |
 * | 3 sn'de kaybolan katman | `EytbMetrics.ControlsAutoHideMs` |
 * | Alt bar %72 scrim | `PlayerScrimColors.kt` ailesi |
 *
 * **Kaldırılanlar:** `"kaynak: DASH …"` tanı metni, serbest duran `Geri`/`Yenile`
 * düğmeleri, varsayılan ExoPlayer kontrolü (`useController = false`).
 *
 * **Flow'dan üç bilinçli sapma:** görünür `1×` hız hapı, görünür ±10 sn düğmeleri ve
 * kalan bütçe rozeti (`11 dk`, scrub'ın sağında). Çift dokunma **ayrıca** var: sol üçte
 * bir −10 sn, sağ üçte bir +10 sn, orta oynat/duraklat.
 */
@Composable
internal fun EytbPlayerScreen(
    container: AppContainer,
    videoId: String,
    title: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current

    var controller by remember { mutableStateOf<MediaController?>(null) }
    var connectionError by remember { mutableStateOf<String?>(null) }
    var outcome by remember { mutableStateOf<PlaybackOutcome?>(null) }

    /** "Tekrar dene": kaynağı **yeniden** çözer, yani kapı yeniden karar verir. */
    var attempt by remember { mutableIntStateOf(0) }

    // Bağlantı bir kez kurulur, ekran kapanınca bırakılır. **Oynatma durdurulmaz**:
    // oynatıcı serviste yaşar (ticket-07 §3.3).
    DisposableEffect(Unit) {
        val connection =
            Playback.connect(
                context = context,
                onReady = { controller = it },
                onError = { connectionError = "${it.javaClass.simpleName}: ${it.message}" },
                // Oynatma **sürerken** verilen durdurma kararı (bütçe bitti, kanal listeden
                // çıkarıldı): aynı `PlaybackOutcome` ailesi, aynı kart metni.
                onEnforced = { outcome = it },
            )
        onDispose { connection.release(context) }
    }

    // Kaynağı **servis** kurar: burada yalnızca video kimliği gidiyor (URL değil).
    LaunchedEffect(controller, videoId, attempt) {
        val ready = controller ?: return@LaunchedEffect
        Playback.prepare(
            controller = ready,
            videoId = videoId,
            startPositionMs = Playback.START_FROM_RESUME,
            onOutcome = { outcome = it },
        )
    }

    // Immersive: sistem çubukları gizli, ekran açık kalsın. Çıkarken hepsi geri gelir.
    KeepScreenOnImmersive()

    // Sistem "geri" oynatıcıyı kapatır, uygulamayı değil: oynatma serviste sürer, rotayı
    // `onBack` belirler. `BackHandler` olmadan geri tuşu etkinliği bitirip uygulamayı kapatırdı.
    BackHandler { onBack() }

    // Hız oturum boyunca korunur ve gerçekten uygulanır.
    var speed by remember { mutableFloatStateOf(PlayerSessionSpeed.value) }
    LaunchedEffect(controller, speed) {
        val ready = controller ?: return@LaunchedEffect
        runCatching { ready.setPlaybackSpeed(speed) }
            .onFailure { Log.w(TAG, "oynatma hızı uygulanamadı", it) }
    }

    // Oynatıcı durumu: `MediaController` snapshot değil, 250 ms'de bir okunuyor.
    var isPlaying by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }

    var controlsVisible by remember { mutableStateOf(true) }
    var showRemaining by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var scrubbing by remember { mutableStateOf(false) }
    var hud by remember { mutableStateOf<GestureHud?>(null) }

    LaunchedEffect(controller) {
        val player = controller ?: return@LaunchedEffect
        while (true) {
            isPlaying = player.isPlaying
            val state = player.playbackState
            buffering = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
            durationMs = player.duration.coerceAtLeast(0L)
            if (!scrubbing) positionMs = player.currentPosition.coerceAtLeast(0L)
            delay(250L)
        }
    }

    // 3 sn dokunulmazsa katman kapanır. Duraklatılmışken ya da scrub sırasında kapanmaz:
    // orada katmanı gizlemek, kullanıcıyı yeniden açmaya zorlamak olurdu.
    LaunchedEffect(controlsVisible, interactionTick, isPlaying, scrubbing) {
        if (!controlsVisible) return@LaunchedEffect
        if (!isPlaying || scrubbing) return@LaunchedEffect
        delay(EytbMetrics.ControlsAutoHideMs)
        controlsVisible = false
    }

    LaunchedEffect(hud) {
        if (hud == null) return@LaunchedEffect
        delay(700L)
        hud = null
    }

    fun seekBy(deltaMs: Long) {
        val player = controller ?: return
        val target = (player.currentPosition + deltaMs).coerceIn(0L, durationMs.coerceAtLeast(0L))
        player.seekTo(target)
        positionMs = target
        interactionTick++
    }

    var remainingMinutes by remember { mutableStateOf(container.usageToday().remaining?.value) }
    LaunchedEffect(Unit) {
        while (true) {
            remainingMinutes = container.usageToday().remaining?.value
            delay(10_000L)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(EytbMetrics.PlayerSurface)) {
        // Interop kuralı (bu dosyanın en riskli yeri): `PlayerView` **bir kez** kurulur,
        // `update` yalnızca `player` bağlar, `onDispose` oynatmayı **durdurmaz**.
        val playerView =
            remember {
                PlayerView(context).apply {
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    setShutterBackgroundColor(AndroidColor.BLACK)
                    resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { playerView },
            update = { view -> view.player = controller },
        )

        // Dokunma yüzeyi: tek dokunuş katmanı açar/kapatır; çift dokunuş ±10 sn ya da oynat.
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .pointerInput(durationMs) {
                        detectTapGestures(
                            onTap = {
                                controlsVisible = !controlsVisible
                                interactionTick++
                            },
                            onDoubleTap = { offset ->
                                val third = size.width / 3f
                                when {
                                    offset.x < third -> {
                                        seekBy(-SKIP_MS)
                                        hud = GestureHud.Back
                                    }

                                    offset.x > third * 2 -> {
                                        seekBy(SKIP_MS)
                                        hud = GestureHud.Forward
                                    }

                                    else -> {
                                        controller?.let { player ->
                                            if (player.isPlaying) player.pause() else player.play()
                                        }
                                        hud = if (isPlaying) GestureHud.Pause else GestureHud.Play
                                        interactionTick++
                                    }
                                }
                            },
                        )
                    },
        )

        // Ortadaki halka: hazırlanırken/tamponda. Katman kapalıyken de görünür.
        if (buffering) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center).size(40.dp),
                color = PlayerScrimContent,
                strokeWidth = 2.dp,
            )
        }

        // Jest göstergesi: kısa, kenarda, geri bildirim için.
        hud?.let { current ->
            GestureIndicator(
                hud = current,
                modifier =
                    Modifier
                        .align(
                            when (current) {
                                GestureHud.Back -> Alignment.CenterStart
                                GestureHud.Forward -> Alignment.CenterEnd
                                else -> Alignment.Center
                            },
                        )
                        .padding(horizontal = 24.dp),
            )
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Üst: geri + tek satır başlık, gradyan scrim üstünde.
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xCC000000), Color(0x00000000)),
                                ),
                            )
                            .padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayerBackButton(onBack = onBack)
                    Text(
                        text = title,
                        color = PlayerScrimContent,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }

                // Orta: ±10 sn + oynat/duraklat (kopyalanan Flow bileşeni).
                PlayerTransportControls(
                    isPlaying = isPlaying,
                    hasEnded = !isPlaying && durationMs > 0L && positionMs >= durationMs - 1_000L,
                    showBufferingSpinner = buffering,
                    actions =
                        PlayerControlActions(
                            onPlayPause = {
                                controller?.let { player -> if (player.isPlaying) player.pause() else player.play() }
                                interactionTick++
                            },
                            onSkipBack = { seekBy(-SKIP_MS) },
                            onSkipForward = { seekBy(SKIP_MS) },
                        ),
                    modifier = Modifier.align(Alignment.Center),
                    isLayerVisible = { controlsVisible },
                )

                // Alt: hız hapı + (süre | scrub | kalan bütçe) — %72 scrim üzerinde.
                Column(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        SpeedPill(
                            label = PlayerSessionSpeed.label(),
                            onClick = {
                                speed = PlayerSessionSpeed.cycle()
                                interactionTick++
                            },
                        )
                    }

                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .background(Color(0xB8000000))
                                .systemBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PlayerTimePill(
                            positionProvider = { positionMs },
                            duration = durationMs,
                            showRemainingTime = showRemaining,
                            onClick = {
                                showRemaining = !showRemaining
                                interactionTick++
                            },
                            containerColor = Color(0x33FFFFFF),
                        )

                        MediaSeekBar(
                            value = {
                                if (durationMs > 0L) {
                                    (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                            },
                            onValueChange = { fraction ->
                                scrubbing = true
                                positionMs = (fraction * durationMs).toLong()
                            },
                            onValueChangeFinished = {
                                scrubbing = false
                                controller?.seekTo(positionMs)
                                interactionTick++
                            },
                            modifier = Modifier.weight(1f),
                        )

                        // **Kalan bütçe rozeti** — Flow'da yok, bizim ürünümüz.
                        EytbBudgetChip(remainingMinutes = remainingMinutes, onPlayer = true)
                    }
                }
            }
        }

        // Sonuç katmanı: iki durum, iki ayrı metin ama **tek** düğme. Ham hata metni
        // ekranda yok; gerekçe logcat'e. "İzin yok" ile "oynatılamıyor" asla aynı görünmez.
        val current = outcome
        val refusal = (current as? PlaybackOutcome.Refused)?.reason
        val message =
            connectionError ?: when (current) {
                is PlaybackOutcome.Refused -> refusalText(current.reason, container.window())
                is PlaybackOutcome.Unavailable -> "Video şu an oynatılamıyor — tekrar dene"
                PlaybackOutcome.NetworkUnavailable -> "İnternet yok — bağlantı gelince tekrar dene"
                is PlaybackOutcome.Prepared -> null
                null -> null
            }
        if (current is PlaybackOutcome.Unavailable) {
            Log.w(TAG, "oynatılamıyor: ${current.detail}")
        }

        if (message != null) {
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
                            text = message,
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
                        ) { Text(if (refusal != null) "Tamam" else "Tekrar dene") }
                    }
                }
            }
        }
    }
}

/** The brief mark a double tap leaves: back, forward, play or pause. */
private enum class GestureHud { Back, Forward, Play, Pause }

@Composable
private fun GestureIndicator(hud: GestureHud, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = Color(0x8C000000),
        contentColor = PlayerScrimContent,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Canvas(modifier = Modifier.size(28.dp)) {
                val color = Color.White
                when (hud) {
                    GestureHud.Back, GestureHud.Forward -> {
                        val forward = hud == GestureHud.Forward
                        val arrow =
                            Path().apply {
                                val baseline = size.height * 0.55f
                                if (forward) {
                                    moveTo(size.width * 0.15f, baseline)
                                    lineTo(size.width * 0.85f, baseline)
                                    lineTo(size.width * 0.60f, baseline - size.height * 0.25f)
                                    moveTo(size.width * 0.85f, baseline)
                                    lineTo(size.width * 0.60f, baseline + size.height * 0.25f)
                                } else {
                                    moveTo(size.width * 0.85f, baseline)
                                    lineTo(size.width * 0.15f, baseline)
                                    lineTo(size.width * 0.40f, baseline - size.height * 0.25f)
                                    moveTo(size.width * 0.15f, baseline)
                                    lineTo(size.width * 0.40f, baseline + size.height * 0.25f)
                                }
                            }
                        drawPath(
                            path = arrow,
                            color = color,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(
                                width = 2.5.dp.toPx(),
                                cap = androidx.compose.ui.graphics.StrokeCap.Round,
                            ),
                        )
                    }

                    GestureHud.Play -> {
                        val path =
                            Path().apply {
                                moveTo(size.width * 0.30f, size.height * 0.15f)
                                lineTo(size.width * 0.85f, size.height * 0.50f)
                                lineTo(size.width * 0.30f, size.height * 0.85f)
                                close()
                            }
                        drawPath(path, color)
                    }

                    GestureHud.Pause -> {
                        val bar = size.width * 0.16f
                        drawRect(
                            color,
                            topLeft = Offset(size.width * 0.28f, size.height * 0.18f),
                            size = androidx.compose.ui.geometry.Size(bar, size.height * 0.64f),
                        )
                        drawRect(
                            color,
                            topLeft = Offset(size.width * 0.56f, size.height * 0.18f),
                            size = androidx.compose.ui.geometry.Size(bar, size.height * 0.64f),
                        )
                    }
                }
            }
            Text(
                text =
                    when (hud) {
                        GestureHud.Back -> "10 sn geri"
                        GestureHud.Forward -> "10 sn ileri"
                        GestureHud.Play -> "Oynat"
                        GestureHud.Pause -> "Duraklat"
                    },
                style = MaterialTheme.typography.labelSmall,
                color = PlayerScrimContent,
            )
        }
    }
}

/** Geri düğmesi: 48 dp hedef, ok çizimi (vektör seti bağımlılığı yok). */
@Composable
private fun PlayerBackButton(onBack: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier =
            Modifier
                .size(EytbMetrics.TouchTarget)
                .pressScale(interaction, pressedScale = 0.9f)
                .clickable(interactionSource = interaction, indication = null, onClick = onBack),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(24.dp)) {
            val path =
                Path().apply {
                    moveTo(size.width * 0.62f, size.height * 0.15f)
                    lineTo(size.width * 0.30f, size.height * 0.50f)
                    lineTo(size.width * 0.62f, size.height * 0.85f)
                }
            drawPath(
                path = path,
                color = Color.White,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 2.5.dp.toPx(),
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                ),
            )
        }
    }
}

/** `1×` hapı: tek dokunuş hızı döndürür. Görünür, çünkü jest çocuk için tek yol olmamalı. */
@Composable
private fun SpeedPill(label: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        shape = RoundedCornerShape(50),
        color = Color(0x66000000),
        contentColor = PlayerScrimContent,
        modifier =
            Modifier
                .height(EytbMetrics.TouchTarget)
                .pressScale(interaction, pressedScale = 0.92f)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick),
    ) {
        Box(modifier = Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

/**
 * Immersive: sistem çubuklarını gizler, ekranın kapanmasını engeller, çıkarken geri alır.
 *
 * `androidx.core` `WindowCompat` yerine düz platform API'leri: proje yalnızca Compose
 * bağımlılıkları taşıyor, o yardımcı için yeni bir bağımlılık eklemek gereksiz.
 */
@Composable
private fun KeepScreenOnImmersive() {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() } ?: return

    DisposableEffect(activity) {
        val window = activity.window
        val decor = window.decorView
        val previousVisibility = decor.systemUiVisibility

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.systemBars())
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
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        onDispose {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                window.insetsController?.show(WindowInsets.Type.systemBars())
            } else {
                @Suppress("DEPRECATION")
                decor.systemUiVisibility = previousVisibility
            }
        }
    }
}

private fun android.content.Context.findActivity(): android.app.Activity? {
    var current: android.content.Context? = this
    while (current is android.content.ContextWrapper) {
        if (current is android.app.Activity) return current
        current = current.baseContext
    }
    return null
}
