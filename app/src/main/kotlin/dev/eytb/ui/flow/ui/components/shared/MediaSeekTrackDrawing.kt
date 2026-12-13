/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/shared/MediaSeekTrackDrawing.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp

/*
 * Özellik çıkarımı:
 * - Bölüm boşlukları (`VideoChapter`), SponsorBlock segmentleri ve yorum işaretleri çıkarıldı;
 *   eytb v1'de üçü de yok.
 * - `RestTrackHeight` 5 dp / `ActiveTrackHeight` 10 dp ve tam yuvarlak kapak yerine tasarım
 *   token'ı uygulanıyor: **3 dp kalınlık, 2 dp köşe** (`docs/design/v1-screens.md`
 *   §"Oynatıcı" → `FW PlayerSeekbarRow.kt:87-88`). Bileşenin geri kalanı Flow'un çizimi.
 */

internal val TrackHeight = 3.dp
internal val TrackCorner = 2.dp

/**
 * Paints the track: base, buffered, progress.
 *
 * Flow'un çizimiyle aynı sıra ve aynı renk rolleri ([SeekTrackColors]); bölüm segmentasyonu
 * kaldırıldığı için tek yuvarlatılmış dikdörtgen çiziliyor.
 */
internal fun DrawScope.drawSeekTrack(
    fraction: Float,
    bufferedValue: Float,
    colors: SeekTrackColors,
    bottomAligned: Boolean,
) {
    val heightPx = TrackHeight.toPx()
    val top = if (bottomAligned) size.height - heightPx else (size.height - heightPx) / 2f
    val radius = CornerRadius(TrackCorner.toPx())

    drawRoundRect(
        color = colors.track,
        topLeft = Offset(0f, top),
        size = Size(size.width, heightPx),
        cornerRadius = radius,
    )

    if (bufferedValue > 0f) {
        drawRoundRect(
            color = colors.buffered,
            topLeft = Offset(0f, top),
            size = Size(size.width * bufferedValue.coerceIn(0f, 1f), heightPx),
            cornerRadius = radius,
        )
    }

    val played = fraction.coerceIn(0f, 1f)
    if (played > 0f) {
        drawRoundRect(
            color = colors.active,
            topLeft = Offset(0f, top),
            size = Size(size.width * played, heightPx),
            cornerRadius = radius,
        )
    }
}

/** Colours the track needs, resolved once in composition so the draw lambda stays theme-free. */
internal data class SeekTrackColors(
    val track: Color,
    val buffered: Color,
    val active: Color,
    val playhead: Color,
)
