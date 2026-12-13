/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/shared/MediaRow.kt
 * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.foundation.combinedClickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Özellik çıkarımı (ADR-0005 kural 1 — kullanmadığımız şey dosyada kalmıyor):
 *
 * - `selected` + `SELECTION_ALPHA`: eytb'de çoklu seçim modu yok (Geçmiş'te tek öğe silme
 *   ve "hepsini temizle" var; ikisi de seçim durumu tutmuyor).
 * - `Modifier.onMenuKey(onLongClick)`: Flow'un d-pad/menü tuşu yardımcısı. Cihaz hedefi
 *   dokunmatik telefon; `combinedClickable`ın kendi uzun basması yeter.
 * - `leading`, `subtitleLeading`, `actions`, `trailing`, `MediaRowAction`: bu dosyanın tek
 *   kullanıcısı Geçmiş satırı ve orada sol thumbnail var; kullanılmayan yuvalar ölü kod.
 *   Silme yolu kaydırma + uzun basma (ticket 20), ayrı bir satır içi düğme yok.
 * - `MediaRowDefaults.SELECTION_ALPHA` ve `ActionIconSize` aynı sebeple gitti.
 *
 * Geometri Flow'dan **birebir** kaldı: 16 dp yatay, 10 dp dikey boşluk, 14 dp sütun aralığı,
 * başlık `bodyLarge` Medium 2 satır, alt satır `bodySmall` `onSurfaceVariant`, destek satırı
 * `labelSmall`.
 */

/** Flow'un `MediaRowDefaults`: yatay/dikey boşluk ve aralıklar (ölçülmüş değerler). */
object MediaRowDefaults {
    val HorizontalPadding: Dp = 16.dp
    val VerticalPadding: Dp = 10.dp
    val Spacing: Dp = 14.dp
    val TextSpacing: Dp = 2.dp
}

/**
 * A list row: a leading thumbnail, a two-line title and one supporting line.
 *
 * Dokunma **tek** eylem: [onClick]. Uzun basma varsa ([onLongClick]) silme gibi eylemler
 * oraya bağlanır; eytb'de bağlam menüsü/sheet yok, o yüzden satır sahibi karar verir.
 */
@Composable
fun MediaRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    supporting: String? = null,
    supportingColor: Color = MaterialTheme.colorScheme.primary,
    titleMaxLines: Int = 2,
    titleStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    thumbnail: @Composable () -> Unit,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .then(
                    if (onClick != null || onLongClick != null) {
                        Modifier.combinedClickable(
                            onClick = onClick ?: {},
                            onLongClick = onLongClick,
                            role = Role.Button,
                        )
                    } else {
                        Modifier
                    },
                )
                .padding(
                    horizontal = MediaRowDefaults.HorizontalPadding,
                    vertical = MediaRowDefaults.VerticalPadding,
                ),
        horizontalArrangement = Arrangement.spacedBy(MediaRowDefaults.Spacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        thumbnail()

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(MediaRowDefaults.TextSpacing),
        ) {
            Text(
                text = title,
                style = titleStyle,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = titleMaxLines,
                overflow = TextOverflow.Ellipsis,
            )

            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (supporting != null) {
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.labelSmall,
                    color = supportingColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
