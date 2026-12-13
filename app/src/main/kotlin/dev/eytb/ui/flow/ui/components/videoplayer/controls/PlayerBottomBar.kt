/*
 * Kaynak: Flow (GPL-3.0), ui/components/videoplayer/controls/PlayerBottomBar.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.controls

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.eytb.ui.flow.ui.components.shared.FlowGlyphs
import dev.eytb.ui.flow.ui.components.shared.MediaSeekBar
import dev.eytb.ui.flow.ui.theme.PlayerScrim
import dev.eytb.ui.flow.ui.theme.PlayerScrimAffordance
import dev.eytb.ui.flow.ui.theme.PlayerScrimContent

/*
 * Özellik çıkarımı — hedef ekran `docs/design/reference/flow-player-settings.png`, alt şerit:
 * `00:07 / 22:37 · (başlık çipi) · FHD · ⛶`.
 *
 * Çıkarılanlar:
 * - **Yorum düğmesi** (`showCommentsButton`, `onCommentsClick`) ve yorum paneli durumu.
 * - **Bölüm çipi** (`VideoChapter`, `onChapterClick`): extractor bölüm bilgisi vermiyor.
 * - **Canlı yayın** (`isLive`, `PlayerLiveIndicator`, `ScrollAwayStatusBarStrip`).
 * - **`PlayerSeekbarRow`/`SeekPreview*`/`ScrubOverlay`/ısı haritası/storyboard/SponsorBlock
 *   katmanları**: hepsi extractor'ın vermediği verilere dayanıyor. Yerine Flow'un kendi
 *   `MediaSeekBar`'ı (zaten kopyalandı) konuyor; scrub sırasında **zaman baloncuğu** bizde
 *   `PlayerTimePill`'in canlı okunuşuyla geliyor.
 * - `portrait fullscreen`, `hangBelowVideo`, `onFineScrub`.
 *
 * **Bizim eklememiz:** `trailingContent` yuvası — alt sağda **kalan bütçe rozeti** (`78 dk`).
 * Flow'da böyle bir şey yok; ürünün kendi bilgisi olduğu için çip olarak buraya giriyor.
 */

/** A tappable text pill on video: the playback speed and the current quality. */
@Composable
private fun PlayerLabelPill(
    label: String,
    onClick: () -> Unit,
    height: Dp,
) {
    val haptics = LocalHapticFeedback.current
    Surface(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            onClick()
        },
        color = PlayerScrimAffordance,
        shape = CircleShape,
        modifier =
            Modifier
                .height(height)
                .widthIn(min = height),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp),
        ) {
            Text(
                text = label,
                color = PlayerScrimContent,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

/** Sizing shared by the pill row and the seek bar beneath it. */
data class PlayerBottomBarMetrics(
    val pillHeight: Dp,
    val pillsRowMinHeight: Dp,
    val actionSpacing: Dp,
    val horizontalPadding: () -> Dp,
    val seekbarHorizontalPadding: () -> Dp,
    val seekbarBottomPadding: () -> Dp,
    val expandIconSize: Dp,
)

/**
 * The pill row — elapsed time, speed, quality, fullscreen — sitting above the seek bar.
 */
@Composable
internal fun PlayerBottomBar(
    positionProvider: () -> Long,
    duration: Long,
    isFullscreen: Boolean,
    showRemainingTime: Boolean,
    compactQualityLabel: String?,
    speedIndicatorLabel: String?,
    metrics: PlayerBottomBarMetrics,
    actions: PlayerControlActions,
    onScrubProgress: (fraction: Float) -> Unit,
    onScrubFinished: () -> Unit,
    modifier: Modifier = Modifier,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .playerEdgeScrim(ScrimEdge.Bottom, PlayerScrim.copy(alpha = BOTTOM_BAR_SCRIM_ALPHA))
                .insetPadding(bottom = metrics.seekbarBottomPadding),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = metrics.pillsRowMinHeight)
                    .zIndex(1f)
                    .insetPadding(metrics.horizontalPadding)
                    .padding(top = if (isFullscreen) 4.dp else 0.dp),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.actionSpacing),
                modifier = Modifier.weight(1f),
            ) {
                PlayerTimePill(
                    positionProvider = positionProvider,
                    duration = duration,
                    showRemainingTime = showRemainingTime,
                    onClick = actions.onToggleRemainingTime,
                    modifier = Modifier.height(metrics.pillHeight),
                    containerColor = PlayerScrimAffordance,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.actionSpacing),
            ) {
                trailingContent?.invoke()

                if (speedIndicatorLabel != null) {
                    PlayerLabelPill(
                        label = speedIndicatorLabel,
                        onClick = actions.onSpeedClick,
                        height = metrics.pillHeight,
                    )
                }

                if (compactQualityLabel != null) {
                    PlayerLabelPill(
                        label = compactQualityLabel,
                        onClick = actions.onQualityClick,
                        height = metrics.pillHeight,
                    )
                }

                PlayerPillIconButton(
                    onClick = actions.onFullscreenClick,
                    icon = if (isFullscreen) FlowGlyphs.CloseFullscreen else FlowGlyphs.OpenInFull,
                    contentDescription = "Tam ekran",
                    buttonSize = metrics.pillHeight,
                    iconSize = metrics.expandIconSize,
                )
            }
        }

        // Süre bilinmiyorken şerit **belirsiz**: ray çizilir, başparmak ve dolgu yok, jest
        // yutulur. `0f` göstermek "video başında" iddiası olurdu (`PlayerSeekPolicy`).
        val seekable = duration > 0L
        MediaSeekBar(
            value = {
                if (duration > 0L) {
                    (positionProvider().toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
            },
            onValueChange = onScrubProgress,
            onValueChangeFinished = onScrubFinished,
            enabled = seekable,
            indeterminate = !seekable,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .insetPadding(metrics.seekbarHorizontalPadding)
                    .zIndex(2f),
        )
    }
}
