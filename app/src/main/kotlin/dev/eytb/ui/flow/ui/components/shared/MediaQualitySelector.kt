/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/MediaQualitySelector.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.runtime.Composable

data class MediaQualitySelectorOption<T>(
    val item: T,
    val height: Int,
    val label: String,
    val selected: Boolean,
    val supportingText: String? = null,
    val codecKey: String = "",
    val codecLabel: String = "",
)

/*
 * Özellik çıkarımı:
 * - `groupedByResolution` (aynı çözünürlükteki kodekleri yan yana çipler olarak gösteren ikinci
 *   görünüm) **çıkarıldı**: bizde aynı çözünürlükte birden çok akış yok — `VideoStreams` tek
 *   video izi taşıyor. Yani "1080p VP9 / 1080p AVC" seçimi diye bir şey olamaz.
 * - `codecKey`/`codecLabel` alanları imzada kaldı (Flow'un veri sınıfı), değerleri boş geliyor.
 * Kalan: Flow'un sade liste görünümü — yüksekten alçağa, seçili satır işaretli.
 */
@Composable
fun <T> MediaQualitySelectorContent(
    options: List<MediaQualitySelectorOption<T>>,
    onOptionSelected: (T) -> Unit,
) {
    val sorted = options.sortedByDescending { it.height }
    FlowRowGroup {
        sorted.forEachIndexed { index, option ->
            FlowSelectionRow(
                title = option.label,
                supportingText = option.supportingText,
                selected = option.selected,
                shape = flowRowGroupShape(index, sorted.size),
                onClick = { onOptionSelected(option.item) },
            )
        }
    }
}
