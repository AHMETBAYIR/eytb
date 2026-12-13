/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/quickactions/QuickActionsSheet.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared.quickactions

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.components.shared.FlowGroupButton
import dev.eytb.ui.flow.ui.components.shared.FlowGroupButtonHeight
import dev.eytb.ui.flow.ui.components.shared.FlowRowGroup
import dev.eytb.ui.flow.ui.components.shared.FlowSectionHeader
import dev.eytb.ui.flow.ui.components.shared.flowRowGroupShape
import dev.eytb.ui.flow.ui.components.shared.flowSegmentShapes

/*
 * Özellik çıkarımı (ADR-0005 §1):
 *
 * - `LocalFlowSheetPresenter` / `FlowSheetPresenter` yolu (oynatıcının yan panelinde ve
 *   mini oynatıcıda aynı içeriği gösterme) **çıkarıldı**: eytb'de yan panel yok, sayfa
 *   modal bir alt sayfa.
 * - `QuickActionsSheetController.hideThen` (bir sayfadan ötekine geçerken sayfayı önce
 *   kapatma) **çıkarıldı**: menüde alt sayfa yok (details / collaborators / block / save /
 *   AI raporu bizde yok). Kalan tek çıkış `close`; bu yüzden denetleyici sınıfı yerine
 *   lambda geçiyor.
 * - `page`/`onBack` parametreleri düştü (aynı sebep), `ignoreHeldOk` (fiziksel klavye)
 *   düştü.
 * - `TextAutoSize` (etiket küçültme) düştü: foundation 1.9'da var, 1.4.0'ın material3'üyle
 *   gelen `Text` aşırı yüklemesi bu ölçüyü almıyor; yerine tek satır + ellipsis.
 * - `FilledTonalButton(shapes=…)` → [FlowGroupButton] (`FlowGroupButtons.kt`, eytb).
 */

/** The values every quick actions sheet shares. */
object QuickActionsDefaults {
    /** The artwork beside a video's title: one row thumbnail, as a list would show it. */
    val VideoArtworkWidth: Dp = 112.dp

    val PrimaryActionHeight: Dp = FlowGroupButtonHeight

    internal val HeaderPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)
    internal val PrimaryGroupPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)
    internal val PrimaryContentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
    internal val PrimaryIconSize = 22.dp
    internal val BottomPadding = 16.dp
}

/**
 * A media item's menu: an M3 modal sheet that opens half way when its content is taller than half
 * the screen and expands as it is dragged or scrolled up, or opens in full with [expandFully], for a
 * sheet whose last row is what it is for.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickActionsSheet(
    onDismiss: () -> Unit,
    expandFully: Boolean = false,
    content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = expandFully)
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val scrollState = remember { ScrollState(initial = 0) }

    // One lambda for the sheet's lifetime: a new dismiss callback each recomposition makes the
    // dialog window re-apply its parameters mid-animation (Flow'un aynı notu).
    val dismissRequest = remember { { latestOnDismiss() } }

    ModalBottomSheet(
        onDismissRequest = dismissRequest,
        sheetState = sheetState,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(bottom = QuickActionsDefaults.BottomPadding),
        ) {
            content(dismissRequest)
        }
    }
}

/** The item the menu is about: its artwork, title and who made it. Read as a heading, not a button. */
@Composable
fun QuickActionsHeader(
    title: String,
    subtitle: String?,
    artwork: @Composable () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(QuickActionsDefaults.HeaderPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        artwork()
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) { heading() },
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** One of the primary actions; a non-null [checked] makes it a toggle that shows its state. */
@Immutable
data class QuickPrimaryAction(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
    val checked: Boolean? = null,
    val checkedIcon: ImageVector = icon,
)

/**
 * The item's most common actions as one connected group, icon above label so the existing labels
 * keep their width. A label that is still too long is ellipsised (Flow shrinks it a step; bkz.
 * dosya başındaki özellik çıkarımı).
 */
@Composable
fun QuickActionsPrimaryGroup(actions: List<QuickPrimaryAction>) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(QuickActionsDefaults.PrimaryGroupPadding),
        // Flow: `ButtonGroupDefaults.ConnectedSpaceBetween` — bağlı grubun tek token'ı (2 dp).
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        actions.forEachIndexed { index, action ->
            val shape = flowSegmentShapes(index = index, count = actions.size)
            val modifier =
                Modifier
                    .weight(1f)
                    .heightIn(min = QuickActionsDefaults.PrimaryActionHeight)
            val checked = action.checked
            FlowGroupButton(
                checked = checked,
                onClick = {
                    if (checked != null) {
                        haptics.performHapticFeedback(
                            if (checked) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn,
                        )
                    }
                    action.onClick()
                },
                shape = shape,
                contentPadding = QuickActionsDefaults.PrimaryContentPadding,
                modifier = modifier,
            ) {
                PrimaryActionContent(
                    icon = if (checked == true) action.checkedIcon else action.icon,
                    label = action.label,
                )
            }
        }
    }
}

@Composable
private fun PrimaryActionContent(
    icon: ImageVector,
    label: String,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(QuickActionsDefaults.PrimaryIconSize),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** One row of a [QuickActionsGroup]: draws itself with the segmented shape its position gives it. */
@Immutable
class QuickActionRow(
    val key: String,
    val content: @Composable (shape: Shape) -> Unit,
)

/**
 * A titled group of rows drawn as one segmented surface, as the settings pages draw theirs. Rows a
 * screen can't handle are left out of [rows] by the caller, so an empty group draws nothing.
 */
@Composable
fun QuickActionsGroup(
    title: String?,
    rows: List<QuickActionRow>,
) {
    if (rows.isEmpty()) return
    if (title != null) FlowSectionHeader(text = title)
    FlowRowGroup {
        rows.forEachIndexed { index, row ->
            key(row.key) { row.content(flowRowGroupShape(index = index, count = rows.size)) }
        }
    }
}
