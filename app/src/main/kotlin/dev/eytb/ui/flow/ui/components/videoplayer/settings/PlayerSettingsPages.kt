/*
 * Kaynak: Flow (GPL-3.0), ui/components/videoplayer/settings/PlayerSettingsPages.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.components.shared.FlowRowGroup
import dev.eytb.ui.flow.ui.components.shared.FlowSelectionRow
import dev.eytb.ui.flow.ui.components.shared.MediaAudioTrackRow
import dev.eytb.ui.flow.ui.components.shared.MediaPlaybackSpeedPicker
import dev.eytb.ui.flow.ui.components.shared.MediaQualitySelectorContent
import dev.eytb.ui.flow.ui.components.shared.MediaQualitySelectorOption
import dev.eytb.ui.flow.ui.components.shared.audioTrackFallbackLabel
import dev.eytb.ui.flow.ui.components.shared.flowRowGroupShape

/*
 * Özellik çıkarımı (Flow → eytb):
 * - **Spherical drag speed** sayfası: küre video yok, çıkarıldı.
 * - **Eşkolayzır** sayfası (`EqQuickPanel`) ve `equalizerSummary`: ekolayzır kapsam dışı, çıkarıldı.
 * - **Altyazı stili** sayfası (`SubtitleCustomizer`) ve "dosyadan altyazı ekle"
 *   (`FileOpen` + saf dosya seçici): altyazı kaynağımız yok, çıkarıldı.
 * - **Altyazı zamanlaması** (`SubtitleTimingCard`): altyazı olmadığı için ölü düğme olurdu, çıkarıldı.
 * - `stringResource(R.string.*)` → Türkçe metin.
 * - `MediaQualitySelectorContent` imzası bizde `groupedByResolution` taşımıyor (tek akış).
 */

@Composable
internal fun PlayerSettingsQualityPage(
    availableQualities: List<QualityOption>,
    currentQuality: Int,
    currentQualityKey: String?,
    onQualitySelected: (QualityOption) -> Unit,
) {
    val selectorOptions =
        availableQualities.map { quality ->
            MediaQualitySelectorOption(
                item = quality,
                height = quality.height,
                label = quality.displayLabel(),
                codecKey = quality.codecKey,
                codecLabel = "",
                selected = quality.isSelected(currentQuality, currentQualityKey),
            )
        }

    MediaQualitySelectorContent(
        options = selectorOptions,
        onOptionSelected = onQualitySelected,
    )
    if (selectorOptions.size <= 1) {
        // Tek akış varsa menü bir seçim değil, bir **bilgi**dir: bunu söylemek, tek satırlık
        // bir listeyi seçim gibi göstermekten dürüst.
        Text(
            text = "Bu video tek kalitede geliyor; seçilecek başka akış yok.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = FooterHorizontalPadding, vertical = FooterVerticalPadding),
        )
    }
}

private fun QualityOption.displayLabel(): String = label.takeIf { it.isNotBlank() } ?: "${height}p"

private fun QualityOption.isSelected(
    currentQuality: Int,
    currentQualityKey: String?,
): Boolean =
    if (height == 0) {
        currentQuality == 0
    } else {
        streamKey != null && streamKey == currentQualityKey
    }

@Composable
internal fun PlayerSettingsSpeedPage(
    currentSpeed: Float,
    onSpeedSelected: (Float) -> Unit,
    onSpeedSelectionFinished: () -> Unit,
) {
    MediaPlaybackSpeedPicker(
        currentSpeed = currentSpeed,
        onSpeedSelected = onSpeedSelected,
        onSpeedRowSelected = { onSpeedSelectionFinished() },
    )
}

@Composable
internal fun PlayerSettingsAudioPage(
    availableAudioTracks: List<AudioTrackOption>,
    currentAudioTrack: Int,
    onTrackSelected: (Int) -> Unit,
) {
    FlowRowGroup {
        availableAudioTracks.forEachIndexed { index, track ->
            MediaAudioTrackRow(
                label = audioTrackDisplayLabel(track, index),
                // Alt yazı türdür ("Dublaj"/"Orijinal"); ham dil kodu ("tr") etiketin içinde zaten var.
                supportingText = track.kindLabel?.takeIf { it.isNotBlank() },
                selected = index == currentAudioTrack,
                shape = flowRowGroupShape(index, availableAudioTracks.size),
                onClick = { onTrackSelected(index) },
            )
        }
    }
}

@Composable
internal fun PlayerSettingsSubtitlesPage(
    availableSubtitles: List<SubtitleOption>,
    selectedSubtitleIndex: Int?,
    onSubtitleSelected: (Int) -> Unit,
    onDisableSubtitles: () -> Unit,
) {
    val rowCount = availableSubtitles.size + 1
    FlowRowGroup {
        FlowSelectionRow(
            title = "Kapalı",
            selected = selectedSubtitleIndex == null,
            shape = flowRowGroupShape(0, rowCount),
            onClick = onDisableSubtitles,
        )
        availableSubtitles.forEachIndexed { index, subtitle ->
            FlowSelectionRow(
                title = subtitle.label,
                supportingText = subtitle.language.takeIf { it.isNotBlank() },
                selected = selectedSubtitleIndex == index,
                shape = flowRowGroupShape(index + 1, rowCount),
                onClick = { onSubtitleSelected(index) },
            )
        }
    }
    if (availableSubtitles.isEmpty()) {
        Spacer(modifier = Modifier.height(SubtitleStyleRowSpacing))
        Text(
            text = "Bu videoda altyazı yok.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = FooterHorizontalPadding, vertical = FooterVerticalPadding),
        )
    }
}

private val SubtitleStyleRowSpacing = 12.dp
private val FooterHorizontalPadding = 24.dp
private val FooterVerticalPadding = 12.dp

@Composable
internal fun audioTrackDisplayLabel(
    track: AudioTrackOption?,
    fallbackIndex: Int,
): String = track?.label?.takeIf { it.isNotBlank() } ?: audioTrackFallbackLabel(fallbackIndex)

@Composable
/** Ana ayarlar satırının sağ değeri: "Türkçe (Dublaj)" — tür biliniyorsa parantezle eklenir. */
internal fun audioTrackSummaryLabel(
    track: AudioTrackOption?,
    fallbackIndex: Int,
): String {
    val base = audioTrackDisplayLabel(track, fallbackIndex)
    val kind = track?.kindLabel?.takeIf { it.isNotBlank() } ?: return base
    return "$base ($kind)"
}
