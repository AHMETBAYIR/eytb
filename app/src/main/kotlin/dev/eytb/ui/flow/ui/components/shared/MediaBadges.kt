/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/shared/MediaBadges.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.theme.ArtworkScrimContent
import dev.eytb.ui.flow.ui.theme.artworkScrim

private val BadgeSpacing = 4.dp
private val BadgeHorizontalPadding = 5.dp
private val BadgeVerticalPadding = 2.dp
private const val BADGE_SCRIM_ALPHA = 0.72f

/*
 * Özellik çıkarımı (kapsam: `docs/design/v1-screens.md` §"Seçilen üslup: D" — süre rozeti,
 * %72 scrim, 4 dp köşe, 11 sp SemiBold):
 *
 * - `VideoStatusBadge` (canlı / yaklaşan yayın) — v1'de canlı yayın yok.
 * - `MediaIconBadge`, `ExplicitBadge` (R.drawable.ic_explicit), `DownloadedBadge`
 *   (Icons.Rounded.OfflinePin), `ChartRankBadge` — ikon seti, çizelge ve indirme rozetleri
 *   kapsam dışı; `material-icons` bağımlılığı da yok.
 * - `DurationBadge(seconds)` yerine **metin** alan sürüm: süre biçimlendirmesi eytb'nin
 *   kendi `formatDuration`'ından gelir (Flow'un `utils/formatDuration`'ı kopyalanmadı).
 */

/** A short text on a scrim over artwork — the duration mark on a thumbnail. */
@Composable
fun MediaTextBadge(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = artworkScrim(BADGE_SCRIM_ALPHA),
    contentColor: Color = ArtworkScrimContent,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraSmall,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier =
                Modifier.padding(
                    horizontal = BadgeHorizontalPadding,
                    vertical = BadgeVerticalPadding,
                ),
            horizontalArrangement = Arrangement.spacedBy(BadgeSpacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
