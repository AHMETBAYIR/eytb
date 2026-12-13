/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/shared/FlowLoadingIndicator.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse

/*
 * Özellik çıkarımı: M3 Expressive `LoadingIndicator` (deneysel API) ve onu değiştiren
 * "klasik yükleyici" ayarı çıkarıldı; geriye tek, standart `CircularProgressIndicator`
 * kaldı. `FlowFeedProgress` (sayfalanmış feed kuyruğu) çıkarıldı — eytb'de sayfalama yok.
 */

/** The app's indeterminate loading mark. */
@Composable
fun FlowSpinner(
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
) {
    CircularProgressIndicator(
        modifier = modifier,
        color = color.takeOrElse { ProgressIndicatorDefaults.circularColor },
    )
}

/**
 * Full-surface loading state. Only ever composed while a surface has nothing else to show, so the
 * indicator runs while it is on screen and leaves the tree with it.
 */
@Composable
fun FlowLoadingIndicator(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        FlowSpinner()
    }
}
