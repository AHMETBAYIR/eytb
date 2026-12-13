/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/channel/ChannelAboutSection.kt
 * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.channel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/*
 * Özellik çıkarımı:
 *
 * Kaldırılanlar:
 * - **Bağlantılar** (`header.links`): Flow her satırı `LocalUriHandler.openUri(...)` ile
 *   tarayıcıya açıyor. eytb'de bu bir **çıkış yoludur** — çocuk uygulamasından dışarı
 *   çıkmanın yeni bir yüzeyi (ADR-0001). Bağlantılar taşınmıyor, yani çizilmiyor:
 *   tıklanamaz göstermek yerine hiç yok (ticket 36: "bağlantılar tıklanamaz").
 * - **İkonlar** (`Icons.Outlined.*`, `coil3.AsyncImage` ile bağlantı ikonu): eytb'de
 *   material-icons bağımlılığı yok; satırlar ikon yerine **etiket + değer**.
 * - `canonicalUrl`, `handle`, `countryText`, `joinedDateText`, `viewCountText`:
 *   `ChannelDetails` bunları taşımıyor — ürün kararı gereği künyede bağlantı, handle ve
 *   görüntüleme sayısı yok. Kalan künye gerçekten bildiğimiz iki sayı: video sayısı ve
 *   son videonun yaşı.
 * - `FlowSelectionContainer` (metin seçimi): çocuk yüzeyinde panoya kopyalama yolu yok.
 *
 * Kalanlar Flow'dan geldiği gibi: 16 dp iç boşluk, 20 dp bölüm aralığı, başlık
 * `titleMedium` SemiBold, gövde `bodyMedium`, arada 0.5 dp `surfaceVariant` ayırıcı,
 * künye satırları 14 dp aralıkla.
 */

/**
 * Hakkında paneli: açıklama + künye.
 *
 * [videoCountText] ve [lastUploadText] çağırandan geliyor ve `null` olabilir; o zaman o
 * satır **hiç** çizilmiyor (bilinmeyen sayı yazılmaz).
 */
@Composable
internal fun ChannelAboutSection(
    description: String?,
    videoCountText: String?,
    lastUploadText: String?,
    channelName: String,
    modifier: Modifier = Modifier,
) {
    val rows =
        listOfNotNull(
            videoCountText?.let { "Video sayısı" to it },
            lastUploadText?.let { "Son video" to it },
        )

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (!description.isNullOrBlank()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChannelAboutHeading("Hakkında")
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        if (rows.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 0.5.dp)
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ChannelAboutHeading("Künye")
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    rows.forEach { (label, value) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Text(text = value, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }

        // Ne açıklama ne künye varsa panel boş kalmasın diye tek satır: ad her zaman var.
        if (description.isNullOrBlank() && rows.isEmpty()) {
            Text(
                text = "$channelName hakkında bilgi yok.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ChannelAboutHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
}
