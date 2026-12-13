/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/DownloadSheetFrame.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.components.shared.quickactions.QuickActionsSheet

/*
 * Özellik çıkarımı (ADR-0005 §1):
 *
 * - `MediaSheetSlot` (oynatıcının altındaki boşlukta, oynatıcı yeniden boyutlanırken açılan
 *   sheet) **çıkarıldı**: eytb oynatıcısında sheet yuvası yok (oynatıcı ekranı ticket 30'un
 *   ayrı işi). İndirme diyaloğu artık tek yoldan açılıyor: modal sayfa.
 *   Bu yüzden `asSidePanel`, `collapsedHeight`, `onProgressChange`, `bottomPadding` ve
 *   elle kurulan `FlowBottomSheet` dalı da düştü.
 * - Bu düşüş `QuickActionsSheetController.hideThen` ihtiyacını da kaldırdı: kalan tek geçiş
 *   `close` (modal sayfa kendi çıkış animasyonunu yönetiyor).
 * - `ButtonDefaults.shapes()` ve `MediumContainerHeight` material3 1.4.0'da yok (Expressive):
 *   düğme 48 dp yüksekliğe sabitlendi, köşe temanın varsayılanı.
 */

internal val DownloadSheetPadding = 16.dp

/**
 * Both download sheets' container: the menu's modal sheet. [footer] stays pinned under the
 * scrolling [content] and ends the sheet.
 */
@Composable
internal fun DownloadSheetFrame(
    title: String,
    onDismiss: () -> Unit,
    footer: @Composable ColumnScope.(close: () -> Unit) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    QuickActionsSheet(onDismiss = onDismiss, expandFully = true) { close ->
        FlowSheetHeader(title = title, onClose = close, showDragHandle = false, dividerAlpha = null)
        // **İç içe kaydırma YOK.** Dıştaki `QuickActionsSheet` zaten `verticalScroll`
        // içinde; burada ikinci bir kaydırıcı açmak cihazda çökme verdi
        // ("Vertically scrollable component was measured with an infinity maximum height").
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
        ) {
            content()
        }
        footer(close)
        Spacer(Modifier.height(DownloadSheetPadding))
    }
}

/** The one full-width button a download sheet ends on. */
@Composable
internal fun DownloadSheetButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = DownloadSheetPadding, end = DownloadSheetPadding, top = DownloadSheetPadding)
                .height(48.dp),
    ) {
        Icon(
            imageVector = FlowGlyphs.Download,
            contentDescription = null,
            modifier = Modifier.size(ButtonDefaults.IconSize),
        )
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
