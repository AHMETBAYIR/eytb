/*
 * Kaynak: eytb (yeni dosya) — **M3 Expressive uyarlaması**.
 *
 * Flow'un kopyalanan bileşenleri (`FlowListRows.kt`, `SegmentedList.kt`) Material 3'ün
 * **Expressive** `SegmentedListItem`'ını kullanıyor (`ListItemDefaults.shapes/segmentedColors/
 * segmentedShapes`, `ListItemDefaults.SegmentedGap`). Flow bunu alpha Compose BOM'uyla
 * (material3 1.5.0-rc01) alıyor; eytb `compose-bom 2025.10.01` üzerinde, yani material3 **1.4.0**,
 * ve o sürümde bu API **yok** (ölçüldü: `SegmentedListItem`, `ListItemShapes`,
 * `ListItemDefaults.segmentedColors` 1.4.0'ın sınıflarında bulunmuyor).
 *
 * Kopya dosyalar değişmeden derlensin diye aynı imzalar burada, 1.4.0'ın `ListItem`'ı üzerine
 * kuruldu. Görsel sonuç aynı: satırlar tek bir segment grubu gibi okunuyor (grup uçları yuvarlak,
 * aradakiler küçük köşe), seçili satırı `rowColors` zaten `secondaryContainer`'a boyuyor.
 *
 * **Fark:** 1.5.0'ın basışta köşe Morph'u yok — 1.4.0'da o API bulunmuyor.
 *
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Flow: `ListItemDefaults.SegmentedGap`. */
val FlowSegmentedGap: Dp = 2.dp

private val GroupEndCorner = 16.dp
private val GroupInnerCorner = 4.dp

/** Flow: `ListItemDefaults.shapes(shape = shape).shape`. */
fun flowShapes(shape: Shape): Shape = shape

/**
 * Flow: `ListItemDefaults.segmentedShapes(index, count).shape`. Grubun uç satırları yuvarlak,
 * aradakiler küçük köşeli — liste tek bir yüzey gibi okunur.
 */
fun flowSegmentShapes(
    index: Int,
    count: Int,
): Shape {
    if (count <= 1) return RoundedCornerShape(GroupEndCorner)
    val isFirst = index == 0
    val isLast = index == count - 1
    return RoundedCornerShape(
        topStart = if (isFirst) GroupEndCorner else GroupInnerCorner,
        topEnd = if (isFirst) GroupEndCorner else GroupInnerCorner,
        bottomEnd = if (isLast) GroupEndCorner else GroupInnerCorner,
        bottomStart = if (isLast) GroupEndCorner else GroupInnerCorner,
    )
}

/**
 * Flow: `SegmentedListItem`. 1.4.0'da yok; aynı yuvalar `ListItem` üzerine kuruldu.
 *
 * Ripple `clickable`'tan geliyor: `ListItem`ın `onClick` aşırı yüklemesi 1.5.0'da geldi.
 * Seçim görünümü `colors` içinde taşınıyor, bu yüzden ayrı `selected` parametresi yok.
 */
@Composable
fun FlowSegmentedRow(
    onClick: () -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    colors: androidx.compose.material3.ListItemColors = ListItemDefaults.colors(),
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    content: @Composable () -> Unit,
) {
    // 1.4.0'ın `ListItem`ında `contentPadding` parametresi yok (1.5.0'da geldi): aynı boşluk
    // `Modifier.padding` ile veriliyor, yani satırların ölçüsü Flow'dakiyle aynı kalıyor.
    ListItem(
        headlineContent = content,
        modifier =
            modifier
                .fillMaxWidth()
                .padding(contentPadding)
                .clip(shape)
                .clickable(enabled = enabled, onClick = onClick),
        supportingContent = supportingContent,
        leadingContent = leadingContent,
        trailingContent = trailingContent,
        colors = colors,
    )
}
