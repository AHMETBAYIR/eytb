/*
 * Kaynak: Flow (GPL-3.0), ui/screens/playlists/PlaylistCompactRow.kt (31-80)
 * eytb'ye uyarlanmıştır: paket, veri modeli (`Playlist`), özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.screens.playlists

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.eytb.lists.Playlist
import dev.eytb.ui.flow.ui.components.shared.FlowGlyphs
import dev.eytb.ui.flow.ui.components.shared.MediaRow
import dev.eytb.ui.flow.ui.components.shared.RemoteImage

/*
 * Özellik çıkarımı (ADR-0005 kural 1) — Flow'un `PlaylistCompactRow`'undan **çıkarılanlar**:
 *
 * - `isMusic` ve müzik dalı (`ArtworkThumbnail`, `Rounded.MusicNote`): eytb'de tek tür var (video).
 * - `PlaylistRowMenuButton` (⋮ → indir / yeniden adlandır / sil menüsü): menü yerine satırın
 *   `trailing` yuvası kullanılıyor; "listeyi indir" kaldırıldı (liste indirme v1 kapsamı dışı,
 *   üstelik indirme hattı henüz ürün yüzeyi değil).
 * - `pluralStringResource`/`stringResource`: arayüz dili Türkçe, çeviri katmanı yok.
 * - `ThumbnailUrlResolver` + `MediaThumbnail`: liste kapağı için video kimliği çözmek
 *   gerekiyordu; bizde kapak = **ilk görünür öğenin** thumbnail'ı (uydurma bir kapak yok).
 *
 * **Korunanlar**: tek satırda ad + "12 video", solda 16:10 thumbnail, `trailing` yuvası.
 */

/** Thumbnail ölçüsü: Flow'un `ArtworkSize × VideoAspectRatio` oranı, ama satır içinde küçük. */
private val CompactThumbnailWidth = 72.dp

/**
 * Bir oynatma listesi, tek satırda. Liste sekmesi ve sıralama listesi aynı satırı kullanıyor —
 * "aynı liste her yerde aynı görünür" kuralı.
 *
 * [coverUrl] **ilk görünür** öğenin thumbnail'ı; hiç öğe yoksa yer tutucu glif çizilir.
 * [videoCount] **görünen** öğe sayısı: kanal allowlist'ten çıkarıldığında sayı da düşer,
 * çünkü o videolar artık listede görünmüyor (ticket 21).
 */
@Composable
fun PlaylistCompactRow(
    playlist: Playlist,
    videoCount: Int,
    coverUrl: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    MediaRow(
        title = playlist.name,
        subtitle = videoCountLabel(videoCount),
        titleMaxLines = 1,
        onClick = onClick,
        modifier = modifier,
        trailing = trailing,
        thumbnail = {
            Box(
                modifier =
                    Modifier
                        .width(CompactThumbnailWidth)
                        .aspectRatio(16f / 10f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (coverUrl != null) {
                    RemoteImage(
                        url = coverUrl,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    PlaceholderGlyph()
                }
            }
        },
    )
}

/** Boş listenin kapağı: üç maddeli liste glifi (sekme ikonuyla aynı aile). */
@Composable
private fun PlaceholderGlyph() {
    androidx.compose.material3.Icon(
        imageVector = FlowGlyphs.PlaylistAdd,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(22.dp),
    )
}

/** "12 video" · tekil/çoğul Türkçe kuralı burada, tek yerde. */
internal fun videoCountLabel(count: Int): String = if (count == 1) "1 video" else "$count video"
