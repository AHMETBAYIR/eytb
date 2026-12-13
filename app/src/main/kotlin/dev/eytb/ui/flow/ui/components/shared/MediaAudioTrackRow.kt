/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/MediaAudioTrackRow.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape

/**
 * One audio track in a track list. The selected track is marked by its label colour and the check
 * only — no container tint, because a track list is usually long enough that a tinted band reads
 * as a section rather than a selection.
 */
@Composable
fun MediaAudioTrackRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    shape: Shape = RectangleShape,
) {
    FlowSelectionRow(
        title = label,
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        supportingText = supportingText,
        showSelectedContainer = false,
        shape = shape,
    )
}

/** "Ses Parçası 2" — kaynak ad vermediğinde satırın etiketi. */
@Composable
fun audioTrackFallbackLabel(index: Int): String = "Ses Parçası ${index + 1}"
