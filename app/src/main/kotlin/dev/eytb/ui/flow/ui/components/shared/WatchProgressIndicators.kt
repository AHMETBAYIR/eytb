/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/shared/WatchProgressIndicators.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.theme.artworkScrim

private const val PROGRESS_TRACK_ALPHA = 0.4f
private val ProgressBarHeight = 3.dp

/*
 * Özellik çıkarımı: Flow'un `rememberWatchProgress(videoId)` deposu (izleme geçmişi
 * veritabanı) çıkarıldı. eytb'de ilerleme, oynatma katmanının **kalıcı** devam konumundan
 * gelir (`PlaybackRuntime.watch`, ticket 12); bileşen değeri parametre olarak alır.
 */

/** A video's watch progress over its thumbnail; renders nothing when [progress] is null. */
@Composable
fun ThumbnailWatchProgress(
    progress: Float?,
    modifier: Modifier = Modifier,
) {
    if (progress == null) return
    WatchProgressBar(progress = progress, modifier = modifier)
}

@Composable
fun WatchProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = ProgressBarHeight,
) {
    LinearProgressIndicator(
        progress = { progress },
        modifier =
            modifier
                .fillMaxWidth()
                .height(height),
        color = MaterialTheme.colorScheme.primary,
        trackColor = artworkScrim(PROGRESS_TRACK_ALPHA),
    )
}
