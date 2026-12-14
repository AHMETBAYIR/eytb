/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/shared/card/VideoCardStacked.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared.card

import androidx.compose.foundation.combinedClickable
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
import androidx.compose.ui.unit.dp
import dev.eytb.formatDuration
import dev.eytb.gate.VideoSummary
import dev.eytb.ui.flow.ui.components.shared.pressScale
import dev.eytb.ui.flow.ui.components.shared.videoMetadataLine
import dev.eytb.ui.flow.ui.theme.cardTitle
import dev.eytb.ui.flow.ui.theme.cardTitleSmall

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
 *
 * `dense` eklendi (ticket 17): Flow'un yoğun kart dalı (`FW VideoCardStacked.kt:139-184`) —
 * yan iç boşluk `DenseInset`, başlık `cardTitleSmall`, başlık–künye arası 2 dp, künye 1 satır,
 * thumbnail köşesi `shapes.medium` (12 dp). Izgarada iki kart yan yana sığar; liste görünümü
 * (varsayılan) **değişmez**.
 *
 * `onLongClick` eklendi (ticket 31): Flow'un kart üzerindeki ⋮ düğmesi yerine **uzun basma** —
 * menü tek yoldan açılıyor ve kartın içine ikon sıkışmıyor. Basış geri bildirimi aynı:
 * `pressScale` eşiği `combinedClickable`ın `interactionSource`'una bağlı, dolayısıyla uzun
 * basışta da küçülüyor; titreşim çağıranda (`HapticFeedbackType.LongPress`), Flow'da olduğu
 * gibi.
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
    /** Yoğun (ızgara) kart: Flow'un dört sayısı uygulanır. Varsayılan `false`. */
    dense: Boolean = false,
    /** Uzun basma: hızlı eylemler menüsü (ticket 31). `null` = kart yalnızca tıklanır. */
    onLongClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val inset = if (dense) VideoCardDefaults.DenseInset else VideoCardDefaults.Inset
    // Künye **tek** metin (parity #18): başlık → kanal/tarih → süre. Görsel dekoratif,
    // metinler susturulmuş; kart TalkBack'te tek düğüm olarak bir kez okunur.
    val caption =
        contentDescription ?: cardCaption(
            title = video.title,
            secondary = videoMetadataLine(channelName = channelName, uploadedLabel = uploadedLabel),
            badge = if (video.isLive) LIVE_BADGE_TEXT else formatDuration(video.durationSeconds),
        )

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .pressScale(interaction, pressedScale = 0.98f)
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    onLongClick = onLongClick,
                    onClick = onClick,
                )
                .cardSemantics(caption)
                .padding(horizontal = inset),
    ) {
        VideoCardThumbnail(
            thumbnailUrl = video.thumbnailUrl,
            durationSeconds = video.durationSeconds,
            watchProgress = watchProgress,
            // Görsel dekoratif: künye yukarıdaki tek düğümde (parity #18).
            modifier = Modifier.fillMaxWidth(),
            // Yoğun kartta `shapes.medium` (12 dp), listede `shapes.large` (16 dp).
            cornerRadius = if (dense) 12.dp else 16.dp,
            // Canlı yayında süre yerine `CANLI` rozeti (ticket 37).
            isLive = video.isLive,
        )

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    // Dikey dolgu **künyede**, kartta değil (Flow `VideoCardStacked.kt:82`):
                    // kartta olsaydı thumbnail'ın üstüne de 8 dp biner, künyenin altı ise
                    // 12 dp olması gerekirken 8'de kalırdı. `RowVerticalPadding` Flow'da
                    // **satır** düzeninin sabiti, yığın kartın değil.
                    .padding(
                        top = if (dense) VideoCardDefaults.DenseDetailsTopPadding else VideoCardDefaults.Inset,
                        bottom = VideoCardDefaults.Inset,
                    ),
            verticalArrangement = Arrangement.spacedBy(
                if (dense) VideoCardDefaults.DenseTextSpacing else VideoCardDefaults.StackedTextSpacing,
            ),
        ) {
            Text(
                text = video.title,
                style = if (dense) MaterialTheme.typography.cardTitleSmall else MaterialTheme.typography.cardTitle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.cardContentHidden(),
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
                    modifier = Modifier.weight(1f).cardContentHidden(),
                )
                trailing?.invoke()
            }
        }
    }
}
