/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/shared/ChannelAvatar.kt
 * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import java.util.Locale

/*
 * Özellik çıkarımı:
 *
 * - Coil (`coil3.compose.AsyncImage`) çıkarıldı: eytb'de görsel yükleyici bağımlılığı yok,
 *   yükleme tek yerden [RemoteImage] üzerinden yapılıyor.
 * - `Icons.Default.AccountCircle` yerine **baş harf**: eytb'de material-icons bağımlılığı
 *   yok ve baş harf, 5–10 kanallık bir allowlist'te avatar yüklenemese bile kanalı
 *   tanıtıyor (ticket 19: "avatar/baş harf").
 * - `ChannelAvatarStack` (co-watch / işbirlikçi kanallar) çıkarıldı: eytb'de karşılığı yok.
 * - `ThumbnailUrlResolver` çıkarıldı: eytb'de thumbnail URL'leri kaynaktan geldiği gibi
 *   kullanılıyor, ayrı bir çözümleyici yok.
 *
 * Korunan davranış Flow'dan: **iki aşamalı geri çekilme** — yüksek çözünürlüklü URL
 * başarısız olursa `=s88` ile bir kez daha denenir, o da olmazsa yer tutucuya düşülür.
 * Bir avatarın yüklenememesi listeyi düşürmez.
 */

/** Avatar yüksek çözünürlükte gelir; kırılırsa bu boyuta düşülür. */
private const val LOW_RES_SIDE = 88

/**
 * Channel avatar that degrades instead of failing: original URL, then `=s88`, then initials.
 *
 * [name] is what the fallback shows, so the row always names its channel even offline.
 */
@Composable
fun ChannelAvatarImage(
    url: String?,
    name: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    var currentUrl by remember(url) { mutableStateOf(url?.takeIf { it.isNotBlank() }) }
    var didRetry by remember(url) { mutableStateOf(false) }
    var failed by remember(url) { mutableStateOf(url.isNullOrBlank()) }

    val avatarModifier =
        modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)

    val shown = currentUrl
    if (failed || shown == null) {
        ChannelInitials(name = name, modifier = avatarModifier)
        return
    }

    RemoteImage(
        url = shown,
        contentDescription = contentDescription,
        modifier = avatarModifier,
        onError = {
            val lowRes = shown.replace(Regex("=s\\d+"), "=s$LOW_RES_SIDE")
            if (!didRetry && lowRes != shown) {
                didRetry = true
                currentUrl = lowRes
            } else {
                failed = true
            }
        },
    )
}

/**
 * Yer tutucu avatar: kanal adının ilk harfleri. İki harf yeter — satırın kendisi adı zaten
 * yazıyor; buradaki iş kimlik değil, satırın hizasını korumak.
 */
@Composable
private fun ChannelInitials(
    name: String,
    modifier: Modifier = Modifier,
) {
    val initials =
        remember(name) {
            name.trim()
                .split(' ', '\u00A0')
                .filter { it.isNotBlank() }
                .take(2)
                .map { it.first().uppercase(Locale.forLanguageTag("tr")) }
                .joinToString("")
                .ifEmpty { "?" }
        }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Text(
            text = initials,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
