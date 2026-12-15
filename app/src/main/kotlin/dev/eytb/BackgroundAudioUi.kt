package dev.eytb

import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.theme.PlayerScrimContent

/**
 * **Arka planda oynat** düğmesinin metinleri ve dokunma hedefi (ticket 84, ADR-0013).
 *
 * Sabitler tek yerde: testler etiketi ve 48 dp hedefi tahmin etmeden sabitliyor.
 * Düğme oynatma başına çalışır; açıkken metin "Görüntüye dön" olur (aynı videonun
 * görüntüsü geri gelir).
 */
internal object BackgroundAudioUi {
    const val LABEL = "Arka planda oynat"
    const val LABEL_ACTIVE = "Görüntüye dön"
    const val TOUCH_TARGET_DP = 48
}

/** Oynatıcı katmanındaki "Arka planda oynat" düğmesi — en az 48 dp dokunma hedefi. */
@Composable
internal fun BackgroundAudioButton(
    active: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onToggle,
        modifier =
            modifier
                .semantics {
                    role = Role.Button
                    selected = active
                }
                .defaultMinSize(
                    minWidth = BackgroundAudioUi.TOUCH_TARGET_DP.dp,
                    minHeight = BackgroundAudioUi.TOUCH_TARGET_DP.dp,
                ),
        shape = RoundedCornerShape(24.dp),
        color = if (active) MaterialTheme.colorScheme.primary else Color(0xB8000000),
        contentColor = if (active) MaterialTheme.colorScheme.onPrimary else PlayerScrimContent,
    ) {
        Text(
            text = if (active) BackgroundAudioUi.LABEL_ACTIVE else BackgroundAudioUi.LABEL,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}
