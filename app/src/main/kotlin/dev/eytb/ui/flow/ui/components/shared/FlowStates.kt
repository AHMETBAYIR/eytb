/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/shared/FlowStates.kt
 * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
 * - `FlowStateIcon` / ikon parametreleri (`ImageVector`, `Icons.Outlined.Error`) çıkarıldı:
 *   eytb'de Material Icons bağımlılığı yok (24 dp işaretler Canvas'ta çiziliyor) ve tasarım
 *   kuralı "ses yok, kırmızı yok, ikon yok" diyor (`docs/design/v1-screens.md` §4).
 * - `FlowGoneState` (YouTube'un "bu sayfa yok" durumu + geri düğmesi) çıkarıldı: eytb'de
 *   silinmiş sayfa kavramı yok; kanal allowlist'ten çıktığında sayfa "boş" olur.
 * - `ExperimentalMaterial3ExpressiveApi` / `ButtonDefaults.shapes()` çıkarıldı: deneysel
 *   API'ye bağlanmak, tema yükseltmesinde ekranı kırma riski demek.
 * - `R.string` yerine doğrudan Türkçe metin (arayüz dili Türkçe, çeviri katmanı yok).
 *
 * Geometri Flow'dan geldiği gibi: ortalanmış sütun, 32 dp iç boşluk, 16 dp aralık.
 */

/**
 * Failure state for any surface, with a retry affordance and an optional [secondaryAction]
 * beside it. A null [onRetry] leaves the retry out, for a failure that retrying cannot change.
 */
@Composable
fun FlowErrorState(
    error: String,
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier,
    secondaryAction: (@Composable () -> Unit)? = null,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onRetry != null) {
                    Button(onClick = onRetry) { Text("Yeniden dene") }
                }
                secondaryAction?.invoke()
            }
        }
    }
}

/**
 * Empty state for any surface. [subtitle] and [action] are optional so a bare
 * "nothing here yet" line stays a one-liner at the call site.
 */
@Composable
fun FlowEmptyState(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            action?.invoke()
        }
    }
}
