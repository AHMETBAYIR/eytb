/*
 * Kaynak: Flow (GPL-3.0), ui/components/videoplayer/controls/EasedInsets.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.controls

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset

/*
 * Özellik çıkarımı: `rememberEasedInset` çıkarıldı — Flow onu `MaterialTheme.motionScheme`
 * (M3 Expressive, material3 1.5.0) ile eziyor; bizim sürümümüzde o API yok ve oyuncak bir
 * animasyon için tüm bir eğri eşlemesi yazmak kopya ruhuna aykırı olurdu. Üst/alt bar zaten
 * sınır değerlerini sabit tutuyor. Kalan: `insetPadding` — ölçüyü **layout** fazında okuyan
 * dolgu, ki bar her karede yeniden çizilmesin.
 */

private val NoInset: () -> Dp = { 0.dp }

/** [Modifier.padding] for insets given as functions, which are read in the layout phase only. */
internal fun Modifier.insetPadding(
    start: () -> Dp = NoInset,
    end: () -> Dp = NoInset,
    top: () -> Dp = NoInset,
    bottom: () -> Dp = NoInset,
): Modifier =
    layout { measurable, constraints ->
        val left = start().roundToPx()
        val right = end().roundToPx()
        val above = top().roundToPx()
        val below = bottom().roundToPx()
        val horizontal = left + right
        val vertical = above + below
        val placeable = measurable.measure(constraints.offset(-horizontal, -vertical))
        layout(
            constraints.constrainWidth(placeable.width + horizontal),
            constraints.constrainHeight(placeable.height + vertical),
        ) { placeable.placeRelative(left, above) }
    }

/** [insetPadding] with the same inset on both sides. */
internal fun Modifier.insetPadding(horizontal: () -> Dp): Modifier = insetPadding(start = horizontal, end = horizontal)
