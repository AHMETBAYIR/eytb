/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/DownloadChoiceTile.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.components.shared.FlowGroupButton

/*
 * Özellik çıkarımı (ADR-0005 §1):
 *
 * - Flow'un `DownloadTileGrid` yardımcısı **çıkarıldı**: tek kalite var, tek kutu var; üç
 *   sütunluk ızgara hesabı (ve `chunked`/`weight` dengesi) karşılıksız ölü kod olurdu.
 * - `ToggleButtonShapes(shape/pressedShape/checkedShape)` (köşe morph'u) material3 1.4.0'da
 *   yok — bkz. `FlowGroupButtons.kt`. Kutu artık [FlowGroupButton] üzerine kurulu;
 *   seçili kutu `primary` ile doluyor, seçim haptik geri bildirim veriyor (Flow'da da var).
 * - `MediaTextBadge`'in "checked" rengi Flow'da `onPrimary`/`primary` idi; bizde kutu
 *   seçiliyken de aynı renk çifti kullanılıyor.
 */

private val TilePadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)

/**
 * One choice of the download sheet: a tonal tile, so the chosen one fills with the primary
 * colour and reads as selected at a glance.
 */
@Composable
internal fun DownloadChoiceTile(
    title: String,
    detail: String?,
    badge: String?,
    checked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    FlowGroupButton(
        checked = checked,
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            onClick()
        },
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        contentPadding = TilePadding,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (badge != null) {
                    val colors = MaterialTheme.colorScheme
                    MediaTextBadge(
                        text = badge,
                        containerColor = if (checked) colors.onPrimary else colors.surfaceContainerHighest,
                        contentColor = if (checked) colors.primary else colors.onSurfaceVariant,
                    )
                }
            }
            if (detail != null) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
