/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/videoplayer/controls/PlayerTransportControls.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.controls

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.eytb.ui.flow.ui.components.shared.FlowSpinner
import dev.eytb.ui.flow.ui.components.shared.pressScale
import dev.eytb.ui.flow.ui.theme.PlayerScrimAffordance
import dev.eytb.ui.flow.ui.theme.PlayerScrimContent

/*
 * Özellik çıkarımı:
 * - `material-icons` bağımlılığı **yok**: Flow'un `Icons.Rounded.PlayArrow/Pause/Replay/SkipNext`
 *   yerine aynı geometriyi çizen küçük `Canvas` ikonları (`PlayerIcons.kt`).
 * - Önceki/sonraki video, kare kare ilerleme, kuyruk ve canlı yayın ikonları çıkarıldı.
 * - `MaterialTheme.motionScheme` (M3 Expressive deneysel) yerine `tween`.
 * - Flow'un ±10 sn'si yoktu; **bizim sapmamız** (ürün sahibi istedi): görünür 10 sn geri/ileri
 *   düğmeleri. Ölçüler Flow'un kendi düğmelerinden: 48 dp düğme, 36 dp ikon.
 */

private val PlayPauseButtonSize = 62.dp
private val PlayPauseIconSize = 54.dp
private val BufferingIndicatorSlot = 48.dp
private val SkipButtonSize = 48.dp
private val SkipIconSize = 36.dp
private val TransportEdgeInset = 8.dp
private val TransportSpacing = 20.dp

private enum class TransportIcon { Buffering, Replay, Pause, Play }

/**
 * ±10 sn / play-pause / ±10 sn.
 *
 * Flow'un taşıma çubuğu; ±10 sn düğmeleri bizim sapmamız (çocuk jesti keşfetmeyebilir,
 * çift dokunma **tek yol olmamalı**). Çift dokunma yine de var: `EytbPlayerScreen`.
 *
 * [isLayerVisible] gates the buffering indicator: the controls stay composed behind the video
 * while hidden, and an indicator nobody can see still costs a frame every frame.
 */
@Composable
fun PlayerTransportControls(
    isPlaying: Boolean,
    hasEnded: Boolean,
    showBufferingSpinner: Boolean,
    actions: PlayerControlActions,
    modifier: Modifier = Modifier,
    isLayerVisible: () -> Boolean = { true },
    /**
     * **Canlı yayın** (ticket 37): ±10 sn düğmeleri **çizilmez**.
     *
     * Gizlemek değil, olmamak: canlıda geri sarmak diye bir eylem yok (geçmiş pencereye
     * atlama "Canlıya dön"ün tersi bir niyet) ve ileri sarmak canlı uçtan ileri gidemez.
     * Basıldığında hiçbir şey yapmayan bir düğme, bozuk bir düğmedir.
     */
    isLive: Boolean = false,
) {
    val showIndicator = showBufferingSpinner && isLayerVisible()
    val haptics = LocalHapticFeedback.current

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        // Flow shrinks the row when it cannot fit; three buttons fit on any phone, but the
        // scale is kept so a huge font or a narrow screen cannot push the outer buttons off.
        val available = maxWidth - TransportEdgeInset * 2
        val needed = PlayPauseButtonSize + SkipButtonSize * 2 + TransportSpacing * 2
        val scale = if (available < needed) (available / needed).toFloat() else 1f

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TransportSpacing),
            modifier =
                Modifier
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
        ) {
            if (!isLive) {
                SkipSecondsButton(
                    seconds = 10,
                    forward = false,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        actions.onSkipBack()
                    },
                )
            }

            val interaction = remember { MutableInteractionSource() }
            // Ad, çizilen simgeyle **aynı** bayraklardan geliyor (`playPauseLabel`): dört
            // durumun dördü de adını söyler (parity #18).
            val icon =
                when {
                    showIndicator -> TransportIcon.Buffering
                    hasEnded -> TransportIcon.Replay
                    isPlaying -> TransportIcon.Pause
                    else -> TransportIcon.Play
                }
            Box(
                modifier =
                    Modifier
                        .size(PlayPauseButtonSize)
                        .pressScale(interaction, pressedScale = 0.88f)
                        .background(PlayerScrimAffordance, CircleShape)
                        .semantics {
                            role = transportRole()
                            contentDescription = playPauseLabel(showIndicator, hasEnded, isPlaying)
                        }
                        .clickable(interactionSource = interaction, indication = null) {
                            haptics.performHapticFeedback(
                                if (isPlaying) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn,
                            )
                            actions.onPlayPause()
                        },
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = icon,
                    transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(120)) },
                    label = "transportIcon",
                ) { current ->
                    when (current) {
                        TransportIcon.Buffering ->
                            FlowSpinner(
                                modifier = Modifier.size(BufferingIndicatorSlot),
                                color = PlayerScrimContent,
                            )

                        TransportIcon.Replay ->
                            PlayerIcon(kind = PlayerIconKind.Replay, size = PlayPauseIconSize)

                        TransportIcon.Pause ->
                            PlayerIcon(kind = PlayerIconKind.Pause, size = PlayPauseIconSize)

                        TransportIcon.Play ->
                            PlayerIcon(kind = PlayerIconKind.Play, size = PlayPauseIconSize)
                    }
                }
            }

            if (!isLive) {
                SkipSecondsButton(
                    seconds = 10,
                    forward = true,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        actions.onSkipForward()
                    },
                )
            }
        }
    }
}

/** What the transport row and the seek bar can ask the player to do. */
data class PlayerControlActions(
    val onPlayPause: () -> Unit,
    val onSkipBack: () -> Unit,
    val onSkipForward: () -> Unit,
    // Flow'un `PlayerControlActions`'ından gelenler: üst bar (`onBack`, `onSettingsClick`,
    // `onSubtitleClick`) ve alt bar (`onQualityClick`, `onSpeedClick`, `onFullscreenClick`,
    // `onToggleRemainingTime`). Çıkarılan eylemler (cast, PiP, yorum, bölüm, SponsorBlock, canlı,
    // oto oynatma, uyku, kuyruk, ses-only) burada yok — gemide olmayan bir düğmenin eylemi de yok.
    val onBack: () -> Unit = {},
    val onSettingsClick: () -> Unit = {},
    val onQualityClick: () -> Unit = {},
    val onSpeedClick: () -> Unit = {},
    val onFullscreenClick: () -> Unit = {},
    val onSubtitleClick: () -> Unit = {},
    val onToggleRemainingTime: () -> Unit = {},

    /**
     * **Listeye ekle** (ticket 21) — üst barda. Flow'da bu eylem uzun basma menüsündeydi;
     * bizde görünür bir düğme: gizli el hareketi, çocuğun keşfedemeyeceği bir yol olurdu
     * (aynı gerekçe: sürükleme yerine yukarı/aşağı okları).
     */
    val onAddToPlaylist: (() -> Unit)? = null,
)

/**
 * A visible ±10 s button: the arc, the number, the 48 dp target.
 *
 * Flow's own skip buttons are icon-only and grey out at the ends of a queue. Ours are always
 * enabled — a child who taps "10 sn geri" at 0:04 gets 0:00, not a dead control.
 */
@Composable
private fun SkipSecondsButton(
    seconds: Int,
    forward: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier =
            Modifier
                .size(SkipButtonSize)
                .pressScale(interaction, pressedScale = 0.82f)
                .background(PlayerScrimAffordance, CircleShape)
                .semantics {
                    role = transportRole()
                    contentDescription = skipLabel(seconds, forward)
                }
                .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(SkipIconSize)) {
            val stroke = 2.dp.toPx()
            val inset = 3.dp.toPx()
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            val topLeft = Offset(inset, inset)
            // A 280° arc leaves the gap at the top; the arrowhead closes it on the right for
            // "forward" and on the left for "back".
            val start = if (forward) 220f else 260f
            drawArc(
                color = PlayerScrimContent,
                startAngle = start,
                sweepAngle = 280f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            val tipY = topLeft.y + 1.dp.toPx()
            val tipX = if (forward) topLeft.x + arcSize.width else topLeft.x
            val arrow = Path().apply {
                moveTo(tipX, tipY)
                if (forward) {
                    lineTo(tipX - 6.dp.toPx(), tipY - 1.dp.toPx())
                    lineTo(tipX - 1.dp.toPx(), tipY + 6.dp.toPx())
                } else {
                    lineTo(tipX + 6.dp.toPx(), tipY - 1.dp.toPx())
                    lineTo(tipX + 1.dp.toPx(), tipY + 6.dp.toPx())
                }
                close()
            }
            drawPath(path = arrow, color = PlayerScrimContent)
        }
        Text(
            text = seconds.toString(),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 10.sp),
            fontWeight = FontWeight.Bold,
            color = PlayerScrimContent,
            // Çıplak "10" okunmasın: adı düğme söylüyor ("10 saniye geri").
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}

/** The three marks the transport row draws, in the same 24 dp box Flow's vector icons use. */
private enum class PlayerIconKind { Play, Pause, Replay }

/** The three marks the transport row draws, in the same 24 dp box Flow's vector icons use. */
@Composable
private fun PlayerIcon(kind: PlayerIconKind, size: androidx.compose.ui.unit.Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val color: Color = PlayerScrimContent
        when (kind) {
            PlayerIconKind.Play -> {
                val path =
                    Path().apply {
                        moveTo(this@Canvas.size.width * 0.30f, this@Canvas.size.height * 0.16f)
                        lineTo(this@Canvas.size.width * 0.84f, this@Canvas.size.height * 0.50f)
                        lineTo(this@Canvas.size.width * 0.30f, this@Canvas.size.height * 0.84f)
                        close()
                    }
                drawPath(path, color)
            }

            PlayerIconKind.Pause -> {
                val barWidth = this@Canvas.size.width * 0.18f
                drawRect(
                    color = color,
                    topLeft = Offset(this@Canvas.size.width * 0.27f, this@Canvas.size.height * 0.18f),
                    size = Size(barWidth, this@Canvas.size.height * 0.64f),
                )
                drawRect(
                    color = color,
                    topLeft = Offset(this@Canvas.size.width * 0.55f, this@Canvas.size.height * 0.18f),
                    size = Size(barWidth, this@Canvas.size.height * 0.64f),
                )
            }

            PlayerIconKind.Replay -> {
                val stroke = 3.dp.toPx()
                val inset = 6.dp.toPx()
                drawArc(
                    color = color,
                    startAngle = 260f,
                    sweepAngle = 280f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(this@Canvas.size.width - inset * 2, this@Canvas.size.height - inset * 2),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
                val tipX = inset
                val tipY = inset + 2.dp.toPx()
                val arrow =
                    Path().apply {
                        moveTo(tipX, tipY)
                        lineTo(tipX + 7.dp.toPx(), tipY - 1.dp.toPx())
                        lineTo(tipX + 1.dp.toPx(), tipY + 7.dp.toPx())
                        close()
                    }
                drawPath(arrow, color)
            }
        }
    }
}
