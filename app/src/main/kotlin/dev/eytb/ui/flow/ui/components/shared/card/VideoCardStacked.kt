/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/shared/card/VideoCardStacked.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared.card

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import dev.eytb.gate.VideoSummary
import dev.eytb.ui.flow.ui.components.shared.pressScale
import dev.eytb.ui.flow.ui.components.shared.videoMetadataLine
import dev.eytb.ui.flow.ui.theme.cardTitle

/*
 * Özellik çıkarımı — ve birebir korunan **geometri**:
 *
 * Kaldırılanlar: kanal avatarı (5–10 kanallık allowlist'te kimlik zaten belli), ⋮ menüsü,
 * geri bildirim düğmeleri (beğen/paylaş), "izlendi" işareti, üyeler-only etiketi, DeArrow/AI
 * etiketi, alt sayfalar (`VideoCardSheets`), yoğun (3 sütun) varyantı, d-pad gezinmesi.
 *
 * Kalanlar Flow'dan geldiği gibi: künye satırı thumbnail'ın **altında** ve tam genişlikte,
 * 12 dp yan iç boşluk (`VideoCardDefaults.Inset`), başlıktan sonra 6 dp
 * (`StackedTextSpacing`), başlık `cardTitle` (16/20) iki satır ellipsis, künye `bodySmall`
 * (12/16) `onSurfaceVariant`.
 */
@Composable
internal fun VideoCardStacked(
    video: VideoSummary,
    channelName: String?,
    uploadedLabel: String?,
    watchProgress: Float?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    /** Künye satırının sağındaki ek içerik (ticket 21: "listeye ekle"). */
    trailing: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .pressScale(interaction, pressedScale = 0.98f)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .padding(horizontal = VideoCardDefaults.Inset, vertical = VideoCardDefaults.RowVerticalPadding),
    ) {
        VideoCardThumbnail(
            thumbnailUrl = video.thumbnailUrl,
            durationSeconds = video.durationSeconds,
            watchProgress = watchProgress,
            contentDescription = contentDescription,
            modifier = Modifier.fillMaxWidth(),
        )

        Column(
            modifier = Modifier.fillMaxWidth().padding(top = VideoCardDefaults.Inset),
            verticalArrangement = Arrangement.spacedBy(VideoCardDefaults.StackedTextSpacing),
        ) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.cardTitle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = videoMetadataLine(channelName = channelName, uploadedLabel = uploadedLabel),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                trailing?.invoke()
            }
        }
    }
}
