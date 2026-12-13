/*
 * Kaynak: Flow (GPL-3.0), ui/components/videoplayer/controls/PlayerIconButton.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.controls

import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredHeightIn
import androidx.compose.foundation.layout.requiredWidthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.theme.PlayerScrimAffordance
import dev.eytb.ui.flow.ui.theme.PlayerScrimContent

/**
 * Dokunma hedefinin en küçük kenarı: **48 dp** (ticket 39; M3 ve WCAG 2.5.5).
 *
 * Oynatıcının **görsel** yüzeyi 32 dp kalır — çocuk için küçülen şey hedef değil, boyadır.
 */
internal val PlayerTouchTargetSize = 48.dp

/**
 * Surgical touch target: draws nothing, wraps [content] and listens on a
 * [PlayerTouchTargetSize] box instead of on the visual surface.
 *
 * `modifier` sizes the **slot** — what the parent layout sees. The interactive box inside it is
 * `requiredHeightIn(48.dp)` + `requiredWidthIn(min = 48.dp)`, so it may overhang the slot by a
 * few dp: the target grows while the row it sits in keeps its measurements, i.e. neighbouring
 * pills and buttons do not move by a single pixel. (`required*` is deliberate: plain `sizeIn`
 * would be clamped back to the 32 dp slot and the target would stay 32 dp.) Compose does not
 * clip hit testing to a parent's layout bounds (only `clip`/`clipToBounds` does that), so the
 * overhang is genuinely tappable, not just drawn.
 *
 * Semantics belong to the interactive box and [clickable] merges its descendants, so TalkBack's
 * focus rectangle and `contentDescription` describe the full 48 dp target.
 *
 * Ripple is deliberately **not** wired here: the caller paints it on the visual surface through
 * [interactionSource], so press feedback stays the size of what is drawn.
 */
@Composable
internal fun PlayerTouchTarget(
    modifier: Modifier,
    interactionSource: MutableInteractionSource,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Box(
            modifier =
                Modifier
                    .requiredHeightIn(min = PlayerTouchTargetSize)
                    .requiredWidthIn(min = PlayerTouchTargetSize)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Button,
                        onClick = onClick,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

/**
 * A round icon button resting on video.
 *
 * eytb notu: `IconButtonDefaults.shapes()` (M3 Expressive) material3 1.4.0'da yok; düğme
 * varsayılan şekliyle çiziliyor.
 *
 * Flow burada [androidx.compose.material3.FilledIconButton] kullanıyordu, çünkü `IconButton`
 * 48 dp'lik en küçük etkileşim boyunu **yerleşime** dayatıyor ve 28–32 dp'lik hapın kutusunu
 * büyütüp yanındaki her şeyi kaydırıyordu. Sebep doğruydu, sonuç yanlıştı: 4–15 yaş aralığının
 * küçük ucunda 32 dp hedef yarı yarıya küçük. Bu yüzden görsel yüzey `buttonSize` (32 dp),
 * **dokunma kutusu** [PlayerTouchTargetSize] (48 dp) ve yerleşim `buttonSize`: Flow'un
 * yerleşim gerekçesi korunur, hedef düzeltilir.
 */
@Composable
internal fun PlayerPillIconButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String?,
    buttonSize: Dp,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    containerColor: Color = PlayerScrimAffordance,
    contentColor: Color = PlayerScrimContent,
    haptic: HapticFeedbackType? = HapticFeedbackType.ContextClick,
    interactionSource: MutableInteractionSource? = null,
) {
    val haptics = LocalHapticFeedback.current
    val source = interactionSource ?: remember { MutableInteractionSource() }
    PlayerTouchTarget(
        // Yerleşim kutusu görsel yüzey kadar: 48 dp'lik hedef taşar, komşular kaymaz.
        modifier = modifier.size(buttonSize),
        interactionSource = source,
        onClick = {
            haptic?.let(haptics::performHapticFeedback)
            onClick()
        },
    ) {
        Surface(
            color = containerColor,
            contentColor = contentColor,
            shape = CircleShape,
            modifier = Modifier.size(buttonSize),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .indication(source, ripple(color = contentColor)),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    modifier = Modifier.size(iconSize),
                )
            }
        }
    }
}
