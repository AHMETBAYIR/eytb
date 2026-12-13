/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/shared/FlowInteractionModifiers.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.EaseInCubic
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import dev.eytb.ui.flow.ui.theme.ArtworkScrim

/*
 * Özellik çıkarımı: Flow'un bottom-sheet durumu, klavye kapatan pointer yardımcısı ve
 * ızgara varyantı çıkarıldı (eytb'de ne sheet ne ızgara var). Yay eğrisi
 * `MaterialTheme.motionScheme` (M3 Expressive deneysel API) yerine standart
 * `spring()`; hareket aynı, bağımlılık deneysel değil.
 */

/** The spring a press-scale runs on: fast, barely overshooting. */
private val PressScaleSpec = spring<Float>(
    dampingRatio = 0.72f,
    stiffness = Spring.StiffnessMediumLow,
)

private const val ITEM_FADE_IN_MILLIS = 180
private const val ITEM_FADE_OUT_MILLIS = 120
private const val ITEM_PLACEMENT_DAMPING = 0.9f

/**
 * Adds a subtle press-scale animation to any composable.
 * When the user presses down, the element shrinks to [pressedScale] on a fast spring,
 * giving tactile depth feedback without any layout shift.
 *
 * Usage: Modifier.pressScale(interactionSource)
 * The interactionSource should be the same one passed to clickable/combinedClickable.
 *
 * Composable rather than `composed {}`: the latter is opaque to Modifier equality, so every card
 * in a list re-materialised its whole chain on each recomposition. The spring is read inside the
 * [graphicsLayer] block instead of the composition, which keeps its per-frame updates off the
 * composition and layout phases entirely — only the layer block re-runs.
 */
@Composable
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.97f,
): Modifier {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale =
        animateFloatAsState(
            targetValue = if (isPressed) pressedScale else 1f,
            animationSpec = PressScaleSpec,
            label = "pressScale",
        )
    return this.graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/**
 * Scrim over the bottom of a thumbnail so the duration pill stays legible on light frames.
 *
 * Built in [drawWithCache] because the brush depends only on the layout size: created per draw it
 * allocated a Brush and its colour list for every visible card on every frame of a scroll.
 */
fun Modifier.thumbnailGradientOverlay(
    color: Color = ArtworkScrim,
    alpha: Float = 0.25f,
    startFraction: Float = 0.6f,
): Modifier =
    this.drawWithCache {
        val brush =
            Brush.verticalGradient(
                colors =
                    listOf(
                        Color.Transparent,
                        color.copy(alpha = alpha),
                    ),
                startY = size.height * startFraction,
                endY = size.height,
            )
        onDrawWithContent {
            drawContent()
            drawRect(brush = brush)
        }
    }

fun LazyItemScope.animateMediaListItem(): Modifier =
    Modifier.animateItem(
        fadeInSpec = tween(ITEM_FADE_IN_MILLIS, easing = EaseOutCubic),
        fadeOutSpec = tween(ITEM_FADE_OUT_MILLIS, easing = EaseInCubic),
        placementSpec = spring(dampingRatio = ITEM_PLACEMENT_DAMPING, stiffness = Spring.StiffnessLow),
    )

/**
 * Aynı animasyon, **ızgara** öğesi için (ticket 34).
 *
 * Flow'un dosyasında bu varyant çıkarılmıştı, çünkü eytb'de ızgara yoktu; dikey feed artık tek
 * bir `LazyVerticalGrid` olduğu için aynı üç sayı [LazyGridItemScope] alıcısıyla tekrar
 * yazılıyor. Ayrı bir `LazyColumn` kalsaydı liste ile ızgara farklı animasyon eğrileri
 * kullanırdı.
 */
fun LazyGridItemScope.animateMediaListItem(): Modifier =
    Modifier.animateItem(
        fadeInSpec = tween(ITEM_FADE_IN_MILLIS, easing = EaseOutCubic),
        fadeOutSpec = tween(ITEM_FADE_OUT_MILLIS, easing = EaseInCubic),
        placementSpec = spring(dampingRatio = ITEM_PLACEMENT_DAMPING, stiffness = Spring.StiffnessLow),
    )
