/*
 * Kaynak: Flow (GPL-3.0), ui/components/library/PlaylistDetailHeader.kt (129-230 kapak+başlık,
 *         276-290 birincil eylem çifti)
 * eytb'ye uyarlanmıştır: paket, veri modeli (`Playlist` + `VisibleItems`), özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.screens.playlists

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.components.shared.FlowGlyphs
import dev.eytb.ui.flow.ui.components.shared.RemoteImage

/*
 * Özellik çıkarımı (ADR-0005 kural 1) — Flow'un liste başlığından **çıkarılanlar**:
 *
 * - Not (`PlaylistNote`), açıklama (`DESCRIPTION_COLLAPSED_LINES` + "devamını oku"),
 *   sıralama çipi (`sortChip`), "listeyi indir"/`PlaylistListProgress`, "kaydet"
 *   (`onEdit`→kaydet akışı), paylaş, dışa aktar, kapak seç (`CollectionCoverSheet`),
 *   birleştir (`MergeIntoCollectionSheet`), yan panel (`PlaylistHeaderPane`).
 *   Hepsi ya sosyal (ADR-0005 kopyalama sütunu) ya v1 kapsamı dışı.
 * - `thumbnailUrl` parametresi: Flow kapak URL'sini taşıyor; bizde kapak **ilk görünür
 *   öğenin** thumbnail'ı, yani ayrı bir kapak alanı yok (ikinci bir veri modeli olurdu).
 *
 * **Korunanlar**: 16:9 kapak + 16 dp köşe, başlık `titleLarge` kalın, altında sayaç,
 * altında tek birincil eylem ("Tümünü oynat"). Flow'un iki düğmeli çifti teke indi:
 * ikincisi (karıştır) v1'de yok — bütçe harcayan ikinci bir yol açardı (brief §7.4).
 */

/**
 * Liste başlığı — ad, sayı, "Tümünü oynat".
 *
 * [hiddenCount] sıfırdan büyükse sayının yanında **ne olduğu** yazılıyor: "9 video · 3'ü
 * şu an izinli değil". Sessiz boşluk "liste kayboldu" hissi veriyordu (brief §7.5).
 */
@Composable
fun PlaylistDetailHeader(
    name: String,
    visibleCount: Int,
    hiddenCount: Int,
    coverUrl: String?,
    onPlayAll: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (coverUrl != null) {
                RemoteImage(url = coverUrl, contentDescription = null, modifier = Modifier.fillMaxSize())
            } else {
                Icon(
                    imageVector = FlowGlyphs.PlaylistAdd,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Text(
            text = name,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        Text(
            text = countLabel(visibleCount, hiddenCount),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (onPlayAll != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onPlayAll) { Text("Tümünü oynat") }
            }
        }
    }
}

/**
 * Sayaç satırı. Üç durum, üç ayrı cümle:
 * - liste boş → "Henüz video yok"
 * - hepsi gizli → "12 video · hiçbiri şu an izinli değil"
 * - normal → "9 video" (+ gizli varsa "· 3'ü şu an izinli değil")
 */
internal fun countLabel(visibleCount: Int, hiddenCount: Int): String = when {
    visibleCount == 0 && hiddenCount == 0 -> "Henüz video yok"
    visibleCount == 0 -> "${videoCountLabel(hiddenCount)} · hiçbiri şu an izinli değil"
    hiddenCount == 0 -> videoCountLabel(visibleCount)
    else -> "${videoCountLabel(visibleCount)} · ${hiddenCount}'i şu an izinli değil"
}
