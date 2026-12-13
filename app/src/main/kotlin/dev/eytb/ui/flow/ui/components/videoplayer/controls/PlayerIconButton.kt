/*
 * Kaynak: Flow (GPL-3.0), ui/components/videoplayer/controls/PlayerIconButton.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.controls

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import dev.eytb.ui.flow.ui.theme.PlayerScrimAffordance
import dev.eytb.ui.flow.ui.theme.PlayerScrimContent

/**
 * A round icon button resting on video.
 *
 * eytb notu: `IconButtonDefaults.shapes()` (M3 Expressive) material3 1.4.0'da yok; düğme
 * varsayılan şekliyle çiziliyor.
 *
 * [FilledIconButton] rather than [androidx.compose.material3.IconButton] because the player's
 * buttons are laid out against fixed pill and row heights: `IconButton` reserves a 48dp minimum
 * interactive size, which would grow a 28dp pill's slot and move everything beside it.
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
    FilledIconButton(
        onClick = {
            haptic?.let(haptics::performHapticFeedback)
            onClick()
        },
        colors =
            IconButtonDefaults.filledIconButtonColors(
                containerColor = containerColor,
                contentColor = contentColor,
            ),
        modifier = modifier.size(buttonSize),
        interactionSource = interactionSource,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(iconSize),
        )
    }
}
