/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/channel/ChannelReadingPane.kt
 * eytb'ye uyarlanmıştır: paket, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.channel

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Özellik çıkarımı: `PostsPaneMaxWidth` (760 dp) çıkarıldı — bizde topluluk gönderileri
 * yok; okuma yüzeylerinin tek kullanıcısı Hakkında sekmesi. Geri kalanı birebir: telefon
 * genişliğinde kenardan kenara, tablette 640 dp'de durur (tam genişlik bir metin satırı
 * okunmuyor).
 */

/** Okuma yüzeyleri — Hakkında paneli — 640 dp'yi geçmez. */
@Composable
internal fun ChannelReadingPane(
    maxWidth: Dp = ReadingPaneMaxWidth,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        if (this.maxWidth <= maxWidth) {
            content()
            return@BoxWithConstraints
        }
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(modifier = Modifier.widthIn(max = maxWidth)) { content() }
        }
    }
}

private val ReadingPaneMaxWidth = 640.dp
