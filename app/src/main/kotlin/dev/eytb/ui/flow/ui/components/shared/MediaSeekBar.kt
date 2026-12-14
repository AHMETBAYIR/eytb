/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/shared/MediaSeekBar.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.theme.PlayerScrimContent

/*
 * Özellik çıkarımı: bölümler, SponsorBlock, yorum işaretleri, tampon yüzdesi dışındaki katmanlar,
 * "edge-aligned" şerit varyantı (kontroller gizliyken ince bar) ve fine-scrub jesti çıkarıldı.
 * Kalan: oynatıcı kontrol katmanındaki **gerçek `Slider`**, kendi çizilmiş rayı ve başlığıyla.
 * Fluid davranış (sürüklerken değeri göster, bırakınca oynatıcıya bırak) Flow'un kendi mantığı.
 */

private val ExpandedRowHeight = 32.dp
private val ThumbSize = 14.dp

/**
 * Seek bar with buffered progress painted over the track.
 *
 * A real [Slider]: its custom look lives in the `track` slot, so Material owns dragging,
 * press-to-position, keyboard and accessibility.
 *
 * The playhead is **not** held in a [androidx.compose.material3.SliderState]: the `Slider(state =…,`
 * overload of material3 1.4.0 takes no `onValueChange`, and this bar must push every drag out
 * to the player (a scrub is a seek, not a local float). So the value-based overload is used and
 * [value] is read once per recomposition — 250 ms ticks are cheap on a 3 dp track. Flow keeps a
 * `SliderState` here; that difference is deliberate, and turning this file into a state-based
 * slider needs an `onValueChange` bridge first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaSeekBar(
    /**
     * Progress provider rather than a value: the playhead is written several times a second, and
     * reading it — here or at the call site — subscribes a composable to that tick. It is collected
     * into [SliderState] instead, so nothing recomposes between drags.
     */
    value: () -> Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    bufferedValue: Float = 0f,
    /**
     * Süre bilinmiyor (canlı yayın, henüz hazırlanmamış akış): ray çizilir, **başparmak ve
     * dolgu çizilmez** ve jestler yutulur. `value()` yok sayılır.
     *
     * Neden ayrı bayrak: `value = 0f` ile göstermek "video başında" demek olurdu; süre
     * bilinmiyorken oynatıcı tampondadır ve konum hakkında hiçbir şey bilmiyoruz.
     */
    indeterminate: Boolean = false,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val thumbFillColor = MaterialTheme.colorScheme.surface
    val trackColors =
        SeekTrackColors(
            track = PlayerScrimContent.copy(alpha = 0.28f),
            buffered = PlayerScrimContent.copy(alpha = 0.42f),
            active = primaryColor,
            playhead = thumbFillColor,
        )
    val thumbStateLayerColor = primaryColor.copy(alpha = 0.18f)

    val isPressed by interactionSource.collectIsPressedAsState()
    val isDragged by interactionSource.collectIsDraggedAsState()
    val isInteracting = isPressed || isDragged

    // Flow burada `SliderState` tutup playhead'i onun içine akıtıyordu; material3 1.4.0'ın
    // `Slider(state = …)` aşırı yüklemesi `onValueChange` almıyor, bu yüzden değer tabanlı
    // aşırı yükleme kullanılıyor: 250 ms'lik tick, 3 dp'lik bir çubuğu yeniden çizmek için
    // yeterince ucuz (`currentPosition` saniyede dört kez yazılıyor).
    val fraction = if (indeterminate) 0f else value().coerceIn(0f, 1f)

    Box(
        modifier = modifier.fillMaxWidth().height(ExpandedRowHeight),
        contentAlignment = Alignment.CenterStart,
    ) {
        // A timeline runs left to right in every language, and the track below draws it that way.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Slider(
                value = fraction,
                onValueChange = { if (!indeterminate) onValueChange(it) },
                onValueChangeFinished = if (indeterminate) null else onValueChangeFinished,
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled && !indeterminate,
                interactionSource = interactionSource,
                colors = SliderDefaults.colors(thumbColor = thumbFillColor),
                track = { state ->
                    Canvas(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(TrackHeight),
                    ) {
                        drawSeekTrack(
                            fraction = state.value,
                            bufferedValue = bufferedValue,
                            colors = trackColors,
                            bottomAligned = false,
                        )
                    }
                },
                thumb = {
                    if (!indeterminate) {
                        Box(
                            modifier =
                                Modifier
                                    .size(ThumbSize)
                                    .graphicsLayer {
                                        scaleX = if (isInteracting) 1.25f else 1f
                                        scaleY = if (isInteracting) 1.25f else 1f
                                    }.drawBehind {
                                        if (isInteracting) {
                                            drawCircle(
                                                color = thumbStateLayerColor,
                                                radius = 16.dp.toPx(),
                                            )
                                        }
                                    },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .matchParentSize()
                                        .background(thumbFillColor, CircleShape)
                                        .border(3.dp, primaryColor, CircleShape),
                            )
                        }
                    }
                },
            )
        }
    }
}
