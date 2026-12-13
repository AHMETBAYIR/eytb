/*
 * Kaynak: eytb (yeni dosya) — **M3 Expressive uyarlaması**.
 *
 * Flow'un kopyalanan iki bileşeni Material 3'ün **Expressive** düğmelerini kullanıyor:
 * `QuickActionsSheet.kt` → `FilledTonalButton(shapes = …)` / `FilledTonalToggleButton`,
 * `DownloadChoiceTile.kt` → `ToggleButton(shapes = ToggleButtonShapes(…))`.
 * eytb `compose-bom 2025.10.01` üzerinde, yani material3 **1.4.0**, ve o sürümde bu API
 * **yok** (ölçüldü: 1.4.0'ın `ButtonDefaults`'ında `MediumContainerHeight` ve `shapes()`,
 * `ToggleButton*` sınıflarında hiçbiri bulunmuyor — yalnız `ExperimentalMaterial3ExpressiveApi`
 * işareti var). Aynı gerekçe ve aynı çözüm `FlowSegmentedRow.kt`'de yazılı.
 *
 * Bu yüzden Expressive düğmenin **davranışı ve ölçüsü** burada, 1.4.0'ın `Surface`'i üzerine
 * kuruldu: 56 dp asgari yükseklik, tonal zemin (seçiliyken `primary`), basışta ripple,
 * seçili eylemde `toggleable` semantiği. Köşe morph'u (basışta köşenin küçülmesi) 1.4.0'da
 * bulunmadığı için yok — geri kalan görsel sonuç aynı.
 *
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Flow: `ButtonDefaults.MediumContainerHeight` (Expressive). 1.4.0'da sabit yok; ölçü
 * Expressive token'ının değeri (56 dp) buraya yazıldı.
 */
val FlowGroupButtonHeight: Dp = 56.dp

/**
 * Flow'un `FilledTonalButton`/`FilledTonalToggleButton` çiftinin tek karşılığı.
 *
 * @param checked `null` ise düz eylem düğmesi; `true`/`false` ise seçili durumu olan bir
 *   anahtar (Flow'da `checked` verilince `FilledTonalToggleButton` oluyordu).
 */
@Composable
fun FlowGroupButton(
    checked: Boolean?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    contentPadding: PaddingValues = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val selected = checked == true
    val click =
        if (checked == null) {
            Modifier.clickable(onClick = onClick)
        } else {
            Modifier.toggleable(value = selected, role = Role.Checkbox, onValueChange = { onClick() })
        }
    Surface(
        modifier = modifier.then(click),
        shape = shape,
        color = if (selected) colors.primary else colors.secondaryContainer,
        contentColor = if (selected) colors.onPrimary else colors.onSecondaryContainer,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier =
                Modifier
                    .defaultMinSize(minHeight = FlowGroupButtonHeight)
                    .padding(contentPadding),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}
