/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/library/DownloadSwipeToDelete.kt
 * eytb'ye uyarlanmıştır: paket, ad, özellik çıkarımı (indirme → geçmiş satırı).
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private val IconPadding = 24.dp
private val IconSize = 24.dp

/*
 * Özellik çıkarımı:
 *
 * - `R.string.delete` → doğrudan Türkçe "Sil" (arayüz dili Türkçe, çeviri katmanı yok).
 * - `Icons.Outlined.Delete` → [DeleteGlyph]: eytb'de `material-icons` bağımlılığı yok,
 *   çöp kutusu Canvas'ta çiziliyor (sekme ikonlarıyla aynı yol).
 * - `enabled` parametresi **kaldırılmadı**: seçim modu olmasa da satır silinemez durumda
 *   olabilir ve o zaman jest kapalı olmalı.
 * - `clip(MaterialTheme.shapes.large)` korundu: kaydırma sırasında kırmızı yüzey satırın
 *   16 dp köşesinden taşmıyor.
 */

/**
 * A history row that deletes when swiped toward its end edge. TalkBack gets "Sil" as a
 * custom action, since the swipe is not reachable from a screen reader — the row therefore
 * has **two** delete paths, not one.
 *
 * `rememberSaveable` değil `remember`: liste anahtarla geri yükleniyor; "geri al" ile geri
 * gelen satır kaydırılmış hâlde dönüp kendini yeniden silmemeli (Flow'un ölçülmüş notu).
 */
@Composable
internal fun HistorySwipeToDelete(
    enabled: Boolean,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val positionalThreshold = SwipeToDismissBoxDefaults.positionalThreshold
    val state = remember { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, positionalThreshold) }
    val deleteLabel = "Sil"
    SwipeToDismissBox(
        state = state,
        modifier =
            modifier.clip(MaterialTheme.shapes.large).semantics {
                if (enabled) {
                    customActions =
                        listOf(
                            CustomAccessibilityAction(deleteLabel) {
                                onDelete()
                                true
                            },
                        )
                }
            },
        enableDismissFromStartToEnd = false,
        gesturesEnabled = enabled,
        onDismiss = { value -> if (value == SwipeToDismissBoxValue.EndToStart) onDelete() },
        backgroundContent = {
            if (state.dismissDirection != SwipeToDismissBoxValue.EndToStart) return@SwipeToDismissBox
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(horizontal = IconPadding),
                contentAlignment = Alignment.CenterEnd,
            ) {
                DeleteGlyph(tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) {
        // Satırlar kendi arka planını çizmiyor; sayfa rengi kırmızıyı altlarında saklıyor.
        Box(Modifier.background(MaterialTheme.colorScheme.background)) { content() }
    }
}

/** Çöp kutusu: kapak çizgisi + gövde + iki dikey çizgi (24 dp, 2 dp kalınlık). */
@Composable
private fun DeleteGlyph(tint: Color) {
    Canvas(modifier = Modifier.size(IconSize)) {
        val stroke = 2.dp.toPx()
        val cap = StrokeCap.Round
        // Kapak
        drawLine(
            color = tint,
            start = Offset(size.width * 0.16f, size.height * 0.30f),
            end = Offset(size.width * 0.84f, size.height * 0.30f),
            strokeWidth = stroke,
            cap = cap,
        )
        // Tutamak
        drawLine(
            color = tint,
            start = Offset(size.width * 0.38f, size.height * 0.30f),
            end = Offset(size.width * 0.38f, size.height * 0.20f),
            strokeWidth = stroke,
            cap = cap,
        )
        drawLine(
            color = tint,
            start = Offset(size.width * 0.38f, size.height * 0.20f),
            end = Offset(size.width * 0.62f, size.height * 0.20f),
            strokeWidth = stroke,
            cap = cap,
        )
        drawLine(
            color = tint,
            start = Offset(size.width * 0.62f, size.height * 0.20f),
            end = Offset(size.width * 0.62f, size.height * 0.30f),
            strokeWidth = stroke,
            cap = cap,
        )
        // Gövde: üstü açık, alt köşeleri yuvarlatılmış dikdörtgen (3 kenar)
        val bodyTop = size.height * 0.36f
        val bodyLeft = size.width * 0.24f
        val bodyRight = size.width * 0.76f
        val bodyBottom = size.height * 0.82f
        val radius = 2.dp.toPx()
        drawRoundRect(
            color = tint,
            topLeft = Offset(bodyLeft, bodyTop),
            size = Size(bodyRight - bodyLeft, bodyBottom - bodyTop),
            cornerRadius = CornerRadius(radius),
            style = Stroke(width = stroke),
        )
        // İki dikey çizgi
        for (x in listOf(0.40f, 0.60f)) {
            drawLine(
                color = tint,
                start = Offset(size.width * x, size.height * 0.46f),
                end = Offset(size.width * x, size.height * 0.72f),
                strokeWidth = stroke,
                cap = cap,
            )
        }
    }
}
