/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/GestureLevelOverlays.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.theme.PlayerScrimAffordance
import dev.eytb.ui.flow.ui.theme.PlayerScrimContent
import dev.eytb.ui.flow.ui.theme.PlayerScrimGestureHud

/*
 * Özellik çıkarımı:
 * - **Dört yerleşim stili** (`GestureOverlayStyle`: CIRCULAR/VERTICAL/HORIZONTAL/MINIMAL) ve
 *   stili seçen ayar ekranı (`GestureLevelHudPreview`): tercih deposu yok, tek stil kaldı —
 *   Flow'un **yatay** okunuşu (üst barın altında, ikon · çubuk · yüzde).
 * - `SpeedSwipeOverlay` çıkarıldı: iki parmakla hız jesti bizde yok.
 * - `LinearWavyProgressIndicator` (M3 Expressive) yerine `LinearProgressIndicator`: bu sürümde
 *   dalgalı gösterge yok; çubuk aynı yerde, aynı kalınlıkta, animasyonsuz.
 * - `MaterialTheme.motionScheme` (Expressive) yerine `tween`.
 * - `stringResource(R.string.*)` → Türkçe metin; `Icons.*` → `FlowGlyphs.*`.
 */

private val HudIconSize = 22.dp
private val HorizontalTrackLength = 96.dp

/**
 * The brightness read-out shown mid-swipe.
 *
 * The level is read inside the `AnimatedVisibility` content, so the swipe recomposes the read-out
 * and nothing above it, and the whole thing — including the animation that chases the level —
 * stops existing the moment the gesture ends.
 */
@Composable
fun BrightnessOverlay(
    isVisible: Boolean,
    brightnessLevel: () -> Float,
    modifier: Modifier = Modifier,
) {
    GestureLevelHud(isVisible = isVisible, modifier = modifier) {
        val level = brightnessLevel()
        val isAuto = level < 0f
        val animatedBrightness by animateFloatAsState(
            targetValue = if (isAuto) 0f else level.coerceIn(0f, 1f),
            animationSpec = tween(durationMillis = 120),
            label = "brightness",
        )

        GestureLevelHudContent(
            icon = FlowGlyphs.Brightness,
            valueLabel = if (isAuto) "Otomatik" else "%${(level.coerceIn(0f, 1f) * 100).toInt()}",
            progress = { animatedBrightness },
            indicatorColor = MaterialTheme.colorScheme.primary,
        )
    }
}

/** The volume read-out shown mid-swipe. */
@Composable
fun VolumeOverlay(
    isVisible: Boolean,
    volumeLevel: () -> Float,
    modifier: Modifier = Modifier,
) {
    GestureLevelHud(isVisible = isVisible, modifier = modifier) {
        val level = volumeLevel()
        val animatedVolume by animateFloatAsState(
            targetValue = level.coerceIn(0f, 1f),
            animationSpec = tween(durationMillis = 120),
            label = "volume",
        )

        GestureLevelHudContent(
            icon = if (level > 0.02f) FlowGlyphs.VolumeUp else FlowGlyphs.VolumeMute,
            valueLabel = "%${(level.coerceIn(0f, 1f) * 100).toInt()}",
            progress = { animatedVolume },
            indicatorColor = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun GestureLevelHud(
    isVisible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn(tween(120)) + scaleIn(tween(160), initialScale = 0.86f),
        exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.92f),
        modifier = modifier,
        content = { content() },
    )
}

/**
 * Icon, track and value in a row, sitting under the top bar like the speed badge.
 *
 * The icon sits outside the track rather than on top of it: an icon over the filled part of a bar
 * loses its contrast the moment the level passes it. The fraction arrives as a provider, so the
 * animation driving it repaints the indicator without recomposing the HUD around it.
 */
@Composable
private fun GestureLevelHudContent(
    icon: ImageVector,
    valueLabel: String,
    progress: () -> Float,
    indicatorColor: Color,
) {
    HudSurface(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = PlayerScrimContent,
                modifier = Modifier.size(HudIconSize),
            )
            LinearProgressIndicator(
                progress = { progress() },
                color = indicatorColor,
                trackColor = PlayerScrimAffordance,
                modifier = Modifier.width(HorizontalTrackLength),
            )
            LevelValue(valueLabel)
        }
    }
}

@Composable
private fun HudSurface(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        color = PlayerScrimGestureHud,
        shape = MaterialTheme.shapes.large,
        modifier = modifier,
    ) {
        Box(modifier = Modifier.padding(contentPadding)) {
            content()
        }
    }
}

@Composable
private fun LevelValue(valueLabel: String) {
    Text(
        text = valueLabel,
        color = PlayerScrimContent,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
    )
}
