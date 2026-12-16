/*
 * eytb — GPL-3.0. Oynatıcı ayarları "İstatistikler" sayfası (2026-12-16).
 *
 * "Meraklısı için" teknik döküm: `PlayerStatistics.kt` içindeki saf `playerStatsSections`
 * çıktısını bölüm başlıkları + etiket/değer satırları olarak çizer. Değerler eşaralıklı
 * (monospace) yazılır ki sayılar hizalı okunsun. Adres/kimlik gösterilmez.
 */

package dev.eytb.ui.flow.ui.components.videoplayer.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.eytb.PlayerStatsSnapshot
import dev.eytb.playerStatsSections
import dev.eytb.ui.flow.ui.components.shared.FlowSectionHeader

@Composable
internal fun PlayerSettingsStatisticsPage(snapshot: PlayerStatsSnapshot) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (section in playerStatsSections(snapshot)) {
            FlowSectionHeader(section.title)
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (row in section.rows) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = row.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(0.42f),
                        )
                        Text(
                            text = row.value,
                            style =
                                MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                ),
                            modifier = Modifier.weight(0.58f),
                        )
                    }
                }
            }
        }
    }
}
