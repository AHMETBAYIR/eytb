/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/MediaRow.kt (30-155)
 * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import dev.eytb.ui.flow.ui.components.shared.card.cardContentHidden
import dev.eytb.ui.flow.ui.components.shared.card.cardSemantics

/*
 * Özellik çıkarımı (ADR-0005 kural 1) — Flow'un `MediaRow`'undan **çıkarılanlar**:
 *
 * - `onMenuKey` (TV kumandası "menü tuşu"): eytb'de d-pad gezinmesi yok.
 * - `MediaRowAction` (`ImageVector` alan ikon düğmesi): eytb'de Material Icons bağımlılığı
 *   yok (`FlowGlyphs` Canvas/`ImageVector` ile çiziyor). Satır aksiyonu artık `trailing`
 *   yuvasına çağıranın verdiği içerik.
 * - `selected`/`SELECTION_ALPHA` (çoklu seçim vurgusu): listelerde çoklu seçim yok; seçim
 *   kavramı kopyalanmadı, çünkü olmayan bir özellik için renk taşımak ölü koddur.
 * - `supportingColor`/`supporting` (öneri gerekçesi satırı): öneri motoru yok (ADR-0001).
 *
 * **Korunanlar — geometri aynen**: 16 dp yan / 10 dp dikey iç boşluk, 14 dp thumbnail
 * aralığı, başlık↔alt satır 2 dp, `titleMaxLines = 2`, `trailing` yuvası. Bu ölçüler
 * `docs/design/v1-screens.md` §"Seçilen üslup: D — Flow" satır 196/202'de token olarak yazılı.
 */

object MediaRowDefaults {
    val HorizontalPadding: Dp = 16.dp
    val VerticalPadding: Dp = 10.dp
    val Spacing: Dp = 14.dp
    val TextSpacing: Dp = 2.dp
}

/**
 * Tek satır: başta [leading] (ör. sıralama okları), thumbnail, iki satır metin, sonda
 * [trailing] (ör. ⋮ menüsü). Bütün listeler (listeler sekmesi, liste detayı, "listeye ekle"
 * sayfası) satırı buradan çiziyor — bir liste her yerde aynı görünür ve aynı davranır.
 */
@Composable
fun MediaRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    /**
     * Verilirse satır **tek düğüm** olur ve TalkBack bunu okur (ticket 68): başlık ve alt
     * satır susturuluyor ki aynı bilgi ikinci kez gelmesin — kart yüzeylerindeki
     * `cardSemantics` sözleşmesinin satır hâli. `null` = bugünkü davranış (çocuklar okunur),
     * liste/oynatma listesi satırları böyle kullanıyor.
     */
    contentDescription: String? = null,
    titleMaxLines: Int = 2,
    titleStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    thumbnail: @Composable () -> Unit,
) {
    val clickable = onClick != null || onLongClick != null

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .then(
                    if (clickable) {
                        Modifier.combinedClickable(
                            onClick = onClick ?: {},
                            onLongClick = onLongClick,
                            role = Role.Button,
                        )
                    } else {
                        Modifier
                    },
                ).then(contentDescription?.let { Modifier.cardSemantics(it) } ?: Modifier)
                .padding(
                    horizontal = MediaRowDefaults.HorizontalPadding,
                    vertical = MediaRowDefaults.VerticalPadding,
                ),
        horizontalArrangement = Arrangement.spacedBy(MediaRowDefaults.Spacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()

        thumbnail()

        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .then(if (contentDescription != null) Modifier.cardContentHidden() else Modifier),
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
        }

        trailing?.invoke(this)
    }
}

/** Vurgu zemini — sıralama sırasında "tutulan satır" için (Flow'un `SELECTION_ALPHA`'sı). */
internal val MediaRowDraggingBackground: Color
    @Composable get() = MaterialTheme.colorScheme.surfaceContainerHighest
