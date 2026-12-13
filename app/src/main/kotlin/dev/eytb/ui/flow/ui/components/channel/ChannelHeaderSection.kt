/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/channel/ChannelHeaderSection.kt
 * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.channel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.components.shared.ChannelAvatarImage

/*
 * Özellik çıkarımı:
 *
 * Kaldırılanlar: kanal **bannerı** (`ChannelBanner`, `ThumbnailUrlResolver`; `ChannelSummary`
 * banner taşımıyor), abone ol düğmesi + bildirim zili (`FlowSubscribeButton`), not kartı
 * (`FlowNoteCard`), AI içerik filtresi bandı (`AiVerdict`), `downloadsNewUploads`,
 * avatar büyütme diyaloğu (`FullSizeImageDialog`), **abone/görüntüleme/video sayısı**
 * künyesi (`header.subscriberCountText`, `header.videoCountText`), adı uzun basıp kopyalama
 * (pano + toast; çocuk yüzeyinde gereksiz bir yan yol).
 *
 * Kalanlar Flow'dan geldiği gibi: `bodySmall` `onSurfaceVariant` künye, ad `headlineSmall`
 * **Bold**, iki satır ellipsis, 16 dp yan boşluk.
 *
 * Banner'ın yokluğu bir eksiklik değil: `ChannelSummary` yalnızca `channelId`, `name` ve
 * `avatarUrl` taşıyor ve avatar URL'si eytb'de henüz kalıcılaştırılmıyor — bu yüzden avatar
 * çoğu zaman **baş harf**tir (bkz. `ChannelAvatarImage`).
 */

/**
 * Bir kanal sayfasının başlığı: avatar + ad + tek künye satırı.
 *
 * [supportingText] çağırandan gelir ("12 video", "son video 2 gün önce"). Ölçü birimi
 * yazılmaz: bilinmeyen bir sayı gösterilmez, boş bırakılır.
 */
@Composable
internal fun ChannelHeaderSection(
    name: String,
    avatarUrl: String?,
    supportingText: String?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChannelAvatarImage(
                url = avatarUrl,
                name = name,
                contentDescription = null,
                modifier = Modifier.size(72.dp),
            )
            Spacer(modifier = Modifier.weight(1f))
        }

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = name,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!supportingText.isNullOrBlank()) {
                Text(
                    text = supportingText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
