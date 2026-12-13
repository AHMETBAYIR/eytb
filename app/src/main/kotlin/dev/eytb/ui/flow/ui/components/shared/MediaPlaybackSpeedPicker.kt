/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/MediaPlaybackSpeedPicker.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import java.util.Locale

/*
 * Özellik çıkarımı:
 * - `sliderEnabled` / `customSpeedsEnabled` / `customSpeedPresetsRaw` parametreleri çıkarıldı:
 *   ikisi de `PlayerPreferences`'a dayanıyor, bizde o tercih deposu yok (bkz.
 *   `MediaPlaybackSpeedLevels.kt`). Kalan tek biçim Flow'un **satır listesi**.
 * - `onSliderSelectionFinished` çıkarıldı; `onSpeedRowSelected` kaldı: satıra dokunmak hem
 *   hızı uygular hem sayfayı kapatır (Flow'un kendi davranışı).
 */

/**
 * The playback speed picker: the discrete list Flow shows when the slider preference is off.
 */
@Composable
fun MediaPlaybackSpeedPicker(
    currentSpeed: Float,
    onSpeedSelected: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onSpeedRowSelected: (Float) -> Unit = {},
) {
    val speeds = remember { playbackSpeedOptions() }
    FlowRowGroup(modifier = modifier.fillMaxWidth()) {
        speeds.forEachIndexed { index, speed ->
            FlowSelectionRow(
                title = playbackSpeedLabel(speed),
                selected = speed == currentSpeed,
                shape = flowRowGroupShape(index, speeds.size),
                onClick = {
                    onSpeedSelected(speed)
                    onSpeedRowSelected(speed)
                },
            )
        }
    }
}

/**
 * The label for a playback speed, so every surface spells "1,5×" and "Normal" the same way.
 *
 * Flow bunu `stringResource` ile yazıyordu, yani `@Composable`'dı; bizim metinler literal olduğu
 * için düz fonksiyon — `PlayerSessionSpeed.label()` gibi oynatıcı dışı yerlerden de çağrılabiliyor.
 */
fun playbackSpeedLabel(speed: Float): String =
    if (speed == NORMAL_PLAYBACK_SPEED) {
        "Normal"
    } else {
        // Yerel ondalık ayracı: Türkçe'de "1,25×", İngilizce'de "1.25×".
        String.format(Locale.getDefault(), "%s×", trimSpeed(speed))
    }

/** 1.0 → "1", 1.25 → "1,25": sondaki sıfırlar yazılmaz. */
internal fun trimSpeed(speed: Float): String {
    val text = String.format(Locale.getDefault(), "%.2f", speed)
    return text.trimEnd('0').trimEnd(',', '.')
}
