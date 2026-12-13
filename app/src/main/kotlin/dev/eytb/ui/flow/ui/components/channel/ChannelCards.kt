/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/channel/ChannelCards.kt
 * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.channel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.components.shared.ChannelAvatarImage
import dev.eytb.ui.flow.ui.components.shared.pressScale

/*
 * Özellik çıkarımı — ve birebir korunan **geometri**:
 *
 * Kaldırılanlar: `Channel` veri modeli (Flow'un `data.model.Channel`'ı; eytb'de satırı
 * besleyen şey `ChannelId` + `ParentStore.channelName`, yani bizim kendi DTO'muz),
 * abone sayısı (`formatSubscriberCount`), abone ol / bildirim zili (`FlowSubscribeButton`),
 * kanal grubu/not aksiyonları (`rememberChannelOrganizeActions`), `ShortWatchedIndicator`.
 *
 * **Abone sayısı ve görüntüleme sayısı yok** — ürün kararı (`docs/design/v1-screens.md`
 * §D): ebeveyn denetimli bir istemcide sosyal kanıt sinyali gereksiz ve yanıltıcı.
 *
 * Kalanlar Flow'dan geldiği gibi: satır 12/8 dp iç boşluk, 12 dp aralık, 48 dp yuvarlak
 * avatar, ad `bodyLarge` **Medium** tek satır ellipsis, altında `bodySmall`
 * `onSurfaceVariant` destek satırı.
 */

private val ChannelRowAvatarSize = 48.dp

/**
 * A channel as a list row: avatar, name and one supporting line.
 *
 * [supportingText] is built by the caller (last upload age, today's minutes). It is the
 * only place a channel row carries a number, and every number there has a real source —
 * uydurma sayı yazılmaz (bkz. `VideoSummary.uploadedAt` KDoc'u).
 */
@Composable
internal fun ChannelRow(
    name: String,
    avatarUrl: String?,
    supportingText: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .pressScale(interaction, pressedScale = 0.98f)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelAvatarImage(
            url = avatarUrl,
            name = name,
            contentDescription = null,
            modifier = Modifier.size(ChannelRowAvatarSize),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!supportingText.isNullOrBlank()) {
                Text(
                    text = supportingText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
