package dev.eytb.ui.flow.ui.components.channel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.eytb.gate.ChannelPlaylist
import dev.eytb.ui.flow.ui.components.shared.FlowGlyphs
import dev.eytb.ui.flow.ui.components.shared.pressScale

/**
 * Kanalın bir oynatma listesi — **bizim yazdığımız** satır (Flow kopyası değil).
 *
 * Neden kopya değil: Flow listeleri `PlaylistCard` ile çiziyor (401 satır; kapak görseli,
 * Coil, kapaktan türetilen renk tonu, silme menüsü, `MEDIA_ITEM`/`SHELF` düzenleri). eytb'nin
 * liste türü kapak **taşımıyor**: `ChannelPlaylist` yalnız kimlik, ad ve sayı taşıyor
 * (URL yok — ADR-0007). Kapağı olmayan bir karta `PlaylistCard`'ın yarısını kopyalamak,
 * kullanılmayan yarıyı da içeri almak olurdu (ADR-0005: kullandığın özelliği kopyala).
 *
 * **Geometri** Flow'un `PlaylistCard` LIST satırından: 12 dp yan iç boşluk, 8 dp dikey
 * ritim, ad `bodyLarge` **Medium** tek satır ellipsis, altında `bodySmall`
 * `onSurfaceVariant` künye — `ChannelRow` ile aynı satır, böylece kanal listeleri ve
 * videolar aynı ritimde okunuyor.
 *
 * ## Yer imi (ticket 36 ek kapsam)
 *
 * Satırın sağında **kitaplığa kaydet** düğmesi var; durum ikondan okunuyor: boş yer imi =
 * kayıtlı değil, dolu = kayıtlı. Dokunmak kaydı **çeviriyor** (kaydeder/kaldırır), satırı
 * açmıyor. İki eylem ayrı hedeflerde: satırın gövdesi listeyi açar, ikon yalnız kaydı
 * değiştirir — yanlış dokunuş yanlış işi yapmasın.
 *
 * Kaydetmek **izin vermez**: yazılan şey bir kayıt defteri satırı; liste açıldığında her
 * video yine kanal allowlist'ine göre süzülüyor (ADR-0007).
 */
@Composable
internal fun ChannelPlaylistRow(
    playlist: ChannelPlaylist,
    saved: Boolean,
    onClick: () -> Unit,
    onToggleSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .pressScale(interaction, pressedScale = 0.98f)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // Sayı bilinmiyorsa satır **hiç** yazılmaz: "-1 video" ya da "0 video" olmaz.
            playlist.videoCount?.let { count ->
                Text(
                    text = "$count video",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        val label = if (saved) "Kitaplıktan kaldır" else "Kitaplığa kaydet"
        IconButton(
            onClick = onToggleSave,
            modifier = Modifier.size(48.dp).semantics { contentDescription = label },
        ) {
            Icon(
                imageVector = if (saved) FlowGlyphs.BookmarkFilled else FlowGlyphs.Bookmark,
                contentDescription = null,
                tint =
                    if (saved) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                modifier = Modifier.size(24.dp),
            )
        }
    }
}
