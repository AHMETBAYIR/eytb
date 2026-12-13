/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/channel/ChannelTabRow.kt
 * eytb'ye uyarlanmıştır: paket, tema, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.channel

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/*
 * Özellik çıkarımı:
 *
 * Kaldırılanlar:
 * - **D-pad / uzaktan kumanda** dalı (`LocalDpadNavigation`, `FocusRequester`,
 *   `focusProperties`, `focusGroup`): eytb kol/el ile kullanılan bir telefon uygulaması,
 *   uzaktan kumanda gezinmesi yok (`FlowSearchField` kopyasında da aynı dal çıkarıldı).
 * - `extendedColors.textSecondary` → `MaterialTheme.colorScheme.onSurfaceVariant`: eytb'nin
 *   tema kopyasında `extendedColors` yok; aynı rolü `onSurfaceVariant` taşıyor.
 *
 * Kalanlar Flow'dan geldiği gibi — **geometri aynı**: 44 dp sekme yüksekliği,
 * `SecondaryScrollableTabRow` + 2 dp gösterge + `labelLarge` (seçili **SemiBold**),
 * `edgePadding = 0.dp`, altta 0.5 dp ayırıcı, gövdenin altında tam genişlik.
 *
 * `SecondaryScrollableTabRow` bilinçli: ayırıcısı sekmelerin genişliğine göre çizilseydi
 * tablette ekranın ortasında biterdi (Flow'un notu). Bu yüzden ayırıcı ayrı çiziliyor.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChannelTabRow(
    selectedIndex: Int,
    tabs: List<String>,
    onTabSelected: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SecondaryScrollableTabRow(
            selectedTabIndex = selectedIndex,
            edgePadding = 0.dp,
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onSurface,
            indicator = {
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(selectedIndex),
                    height = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            },
            divider = {},
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedIndex == index,
                    onClick = { onTabSelected(index) },
                    modifier = Modifier.height(44.dp),
                    selectedContentColor = MaterialTheme.colorScheme.onSurface,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selectedIndex == index) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.surfaceVariant,
            thickness = 0.5.dp,
        )
    }
}
