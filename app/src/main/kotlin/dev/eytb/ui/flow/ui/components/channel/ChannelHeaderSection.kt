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
 * Özellik çıkarımı — ve üründe **karar verilmiş** olan eksikler:
 *
 * Kaldırılanlar:
 * - **Banner** (`ChannelBanner`, 1060:175 oranı): ürün kararı — başlıkta banner yok
 *   (ticket 36 "banner/avatar yerine **baş harf**"). `ChannelBanner.kt` bu yüzden
 *   kopyalanmadı; kopyalansaydı hiçbir çağrı yeri olmayan ölü kod olurdu (ADR-0005).
 * - **Avatar görseli**: `ChannelAvatarImage`'a `url = null` veriliyor, yani **baş harf**
 *   bloğu çiziliyor. Sebep: eytb avatar URL'sini kalıcılaştırmıyor (allowlist yalnız kimlik
 *   ve ad tutuyor) ve bir çocuk uygulamasında tanıtıcı öğe adın kendisi.
 * - **Abone ol düğmesi + bildirim zili** (`FlowSubscribeButton`), **not kartı**
 *   (`FlowNoteCard`), **AI içerik bandı** (`AiVerdict`, `FlowNoticeBanner`), avatarı
 *   büyütme diyaloğu (`FullSizeImageDialog`), `downloadsNewUploads`: eytb'de abonelik,
 *   not, AI süzgeç ve indirme tercihi yok.
 * - **Abone sayısı** (`subscriberCountText`), **görüntüleme sayısı** (`viewCountText`),
 *   **handle**: ürün kararı (`docs/design/v1-screens.md` §D) — sosyal kanıt sinyali yok.
 * - Adı **uzun basıp kopyalama** (pano + toast): çocuk yüzeyinde gereksiz bir yan yol.
 *
 * Kalanlar Flow'dan geldiği gibi: 16 dp yan boşluk, avatar satırı 14/4 dp, ad
 * `headlineSmall` **Bold** iki satır ellipsis, künye `bodySmall` `onSurfaceVariant`,
 * 3 dp satır aralığı, altta 12–16 dp boşluk.
 *
 * Künye iki parçadan kuruluyor ve **her parça kendi kaynağından**: "N video" yüklenmiş
 * liste sayısı (+ varsa "N+"), "son video X" `:gate`'in `uploadedAtText`'i. Bilinmeyen
 * sayı yazılmaz — "0 video" gibi bir yalan üretilmez.
 */

/** Header avatar bloğu — Flow'un 72 dp'si. */
private val HeaderAvatarSize = 72.dp

/**
 * Bir kanal sayfasının başlığı: baş harf bloğu, ad ve tek künye satırı.
 *
 * [videoCountText] ve [lastUploadText] çağırandan gelir; ikisi de `null` olabilir.
 */
@Composable
internal fun ChannelHeaderSection(
    name: String,
    videoCountText: String?,
    lastUploadText: String?,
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
                    .padding(top = 14.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChannelAvatarImage(
                url = null,
                name = name,
                contentDescription = null,
                modifier = Modifier.size(HeaderAvatarSize),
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
            val metadata = listOfNotNull(videoCountText, lastUploadText)
            if (metadata.isNotEmpty()) {
                Text(
                    text = metadata.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
        }
    }
}
