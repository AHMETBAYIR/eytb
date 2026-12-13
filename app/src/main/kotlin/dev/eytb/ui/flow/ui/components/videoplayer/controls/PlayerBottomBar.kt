/*
 * Kaynak: Flow (GPL-3.0), ui/components/videoplayer/controls/PlayerBottomBar.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.controls

import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
 * - Flow'un **canlı yayın göstergesi** (`PlayerLiveIndicator`, `ScrollAwayStatusBarStrip`):
 *   ticket 37 canlıyı **açtı** ama Flow'un animasyonlu göstergesi kopyalanmadı; sürenin
 *   yerine `CANLI` rozeti ve gerekirse **"Canlıya dön"** düğmesi var (aynı işi yapan daha
 *   sade yüzey).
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
    val source = remember { MutableInteractionSource() }
    // Yerleşim görsel hap kadar (32 dp), dokunma hedefi 48 dp: metin yerinde kalır, hedef büyür.
    PlayerTouchTarget(
        modifier = Modifier.height(height),
        interactionSource = source,
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            onClick()
        },
    ) {
        Surface(
            color = PlayerScrimAffordance,
            shape = CircleShape,
            modifier =
                Modifier
                    .height(height)
                    .widthIn(min = height),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .clip(CircleShape)
                        .indication(source, ripple(color = PlayerScrimContent))
                        .padding(horizontal = 12.dp),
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
    /**
     * Hız hapı. **Canlı yayında her zaman `null`**: hız kontrolü canlıda yok (GLOSSARY),
     * yani "1×" yazan bir hap bile sunulmaz — basınca açılacak bir hız sayfası olmadığı
     * hâlde düğme göstermek, çalışmayan bir yüzey olurdu.
     */
    speedIndicatorLabel: String?,
    metrics: PlayerBottomBarMetrics,
    actions: PlayerControlActions,
    onScrubProgress: (fraction: Float) -> Unit,
    onScrubFinished: () -> Unit,
    modifier: Modifier = Modifier,
    trailingContent: (@Composable () -> Unit)? = null,
    /**
     * **Canlı yayın** (ticket 37): süre yerine `CANLI` rozeti, şerit **hiç çizilmez**.
     *
     * Şeridi "görünür ama ölü" bırakmak bu projede yasak desen: çalışmayan bir kontrol,
     * bozuk bir kontrol gibi okunur (`player-ui.md` #1'in ruhu). Canlıda kaydırma diye bir
     * şey olmadığı için ray da, başparmak da yok.
     */
    isLive: Boolean = false,
    /**
     * **"Canlıya dön"** — yalnızca canlı **ve** canlı uçtan belirgin şekilde gerideyken
     * `true` (`PlayerSeekPolicy.showsReturnToLive`). Karar politikanın, çizim burada.
     */
    showReturnToLive: Boolean = false,
    onReturnToLive: () -> Unit = {},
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
                    // Şeritten **yukarı** (`zIndex(2f)`): şeridin 48 dp'lik jest alanı satıra
                    // taşıyor; çizim sırasını değil yalnız dokunma önceliğini belirliyor —
                    // satırın kendi çizdiği hiçbir şey şeritle çakışmıyor.
                    .zIndex(3f)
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
                    isLive = isLive,
                    // Canlıda hap **düğme değil**: "geçen ↔ kalan" arasında çevrilecek bir
                    // süre yok, dokunuşun hiçbir görünür etkisi olmazdı.
                    onClick = if (isLive) null else actions.onToggleRemainingTime,
                    modifier = Modifier.height(metrics.pillHeight),
                    containerColor = PlayerScrimAffordance,
                )

                // **Canlıya dön** — geride kalan çocuğun tek dokunuşla canlı uca atlaması.
                // Kaydırma yok (canlıda seek yok), o yüzden bu düğme geri dönüşün **tek**
                // görünür yolu; jestin arkasına saklanmış bir özellik olmamalı.
                if (showReturnToLive) {
                    PlayerLabelPill(
                        label = "Canlıya dön",
                        onClick = onReturnToLive,
                        height = metrics.pillHeight,
                    )
                }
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

        // Canlı yayında **şerit yok** (ticket 37): konum bir sahne değil, canlı ucun
        // gerisindeki gecikme. Kaydırılabilir bir ray, olmayan bir seçim sunardı.
        if (isLive) return@Column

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
