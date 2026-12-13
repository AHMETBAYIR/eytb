/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/FlowReorderButtons.kt (1-35)
 * eytb'ye uyarlanmıştır: `Icons.*` → `FlowGlyphs.*` (eytb'de Material Icons bağımlılığı yok),
 * `stringResource` → Türkçe metin.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/*
 * Özellik çıkarımı: Flow bu düğmeleri `LocalDpadNavigation` açıkken (TV) sürükleme sapının
 * yerine gösteriyor. eytb'de TV yok — **her zaman** bunlar görünüyor, çünkü ticket 21
 * sıralamayı "yukarı-aşağı" olarak istiyor ve sürükleme (`sh.calvin.reorderable`) yeni bir
 * bağımlılık + doğrulanmamış lisans demek olurdu (brief §2). Ayrıca bu iki düğme herkes
 * için erişilebilir; sürükleme değil.
 *
 * Flow'un bir kuralı aynen korunuyor: **uçta düğme devre dışı bırakılmıyor**, hiçbir şey
 * yapmıyor. (Flow'un gerekçesi odak kaybıydı; bizde karşılığı TalkBack: devre dışı bir
 * düğme "neden çalışmıyor" sorusunu doğurur.)
 */
@Composable
fun FlowReorderButtons(
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    modifier: Modifier = Modifier,
    upDescription: String = "Yukarı taşı",
    downDescription: String = "Aşağı taşı",
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onMoveUp?.invoke() }) {
            Icon(
                imageVector = FlowGlyphs.ArrowUp,
                contentDescription = null,
                modifier = Modifier.semantics { contentDescription = upDescription },
            )
        }
        IconButton(onClick = { onMoveDown?.invoke() }) {
            Icon(
                imageVector = FlowGlyphs.ArrowDown,
                contentDescription = null,
                modifier = Modifier.semantics { contentDescription = downDescription },
            )
        }
    }
}
