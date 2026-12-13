/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/screens/channel/ChannelRequestErrorState.kt
 * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.screens.channel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/*
 * Özellik çıkarımı:
 *
 * Kaldırılanlar: **"Kayıtları kopyala"** düğmesi (`ClipboardManager`, `ClipData`, `Toast`,
 * `R.string.logs_copied`) ve `errorLog` parametresi. Ham hata metni ve günlük kopyalama bir
 * hata ayıklama yüzeyidir; eytb'de çocuk ekranında **tek cümle + tek düğme** kuralı var
 * (`docs/design/v1-screens.md` §4: "Ham hata metni yok"). Teknik ayrıntı logcat'e gider.
 *
 * Kalanlar Flow'dan geldiği gibi: ortalanmış sütun, en fazla 360 dp genişlik, 32 dp iç
 * boşluk, `bodyLarge` `onSurfaceVariant` mesaj, altta `Yeniden dene`.
 *
 * `Row` + iki eşit düğme yerine tek düğme: ikinci eylem kalmadığı için `fillMaxWidth`
 * gereksizdi.
 */

@Composable
internal fun ChannelRequestErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .widthIn(max = 360.dp)
                .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onRetry) { Text("Yeniden dene") }
    }
}
