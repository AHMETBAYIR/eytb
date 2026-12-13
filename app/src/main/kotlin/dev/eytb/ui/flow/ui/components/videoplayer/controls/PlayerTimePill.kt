/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/videoplayer/controls/PlayerTimePill.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.controls

import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.eytb.formatPlayerTime
import dev.eytb.ui.flow.ui.theme.PlayerScrimAffordance
import dev.eytb.ui.flow.ui.theme.PlayerScrimContent
import dev.eytb.ui.flow.ui.theme.PlayerScrimContentSecondary

/*
 * Özellik çıkarımı: Flow'un **dokununca geçen ↔ kalan döner** hapı
 * (`PlayerBottomBar.kt:167-178`): geçen süre vurgulu beyaz, toplam süre %70 beyaz, ayraç `" / "`.
 * Tasarım token'ı gereği yazı `labelSmall` (**11 sp**), Flow'un `labelMedium`'ı değil.
 *
 * Ticket 37 (canlı yayın): sürenin yerine **`CANLI` rozeti**. Flow'un nabız atan noktası
 * (`LiveEdgePolicy`, "yayının gerisinde" metni) kopyalanmadı: animasyonlu nokta her karede
 * çizim demek ve 6–15 yaş kitlesi için ek bilgi taşımıyor. Geride olma bilgisi ayrı ve
 * **eylemli** bir düğmeyle veriliyor ("Canlıya dön", `PlayerBottomBar`).
 */

/**
 * The elapsed / remaining / total read-out.
 *
 * [positionProvider] is a provider rather than a value so the playhead tick recomposes this pill
 * instead of the whole controls overlay that hosts it. The readable second is derived, so a
 * sub-second tick does not rebuild the strings.
 */
@Composable
fun PlayerTimePill(
    positionProvider: () -> Long,
    duration: Long,
    showRemainingTime: Boolean,
    /**
     * **Canlı yayın** (ticket 37). `true` ise hap süre yerine tek kelime yazar: `CANLI`.
     *
     * Neden süre de gösterilmiyor: canlıda "12:31 / 1:00:00" yazmak, pencerenin kalanını
     * *içeriğin* süresi gibi gösterir; oysa o sayı kaydırılabilir pencere uzunluğu, video
     * süresi değil. Çocuğa anlatılacak tek şey "bu bir canlı yayın" — rozet o.
     */
    isLive: Boolean = false,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    containerColor: Color = PlayerScrimAffordance,
) {
    val elapsedSeconds by remember(positionProvider) {
        derivedStateOf { positionProvider() / 1000L }
    }
    val remainingSeconds by remember(positionProvider, duration) {
        derivedStateOf { (duration - positionProvider()).coerceAtLeast(0L) / 1000L }
    }

    val content: @Composable () -> Unit = content@{
        if (isLive) {
            Row(
                modifier =
                    Modifier
                        .wrapContentWidth()
                        .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "CANLI",
                    style = MaterialTheme.typography.labelSmall,
                    color = PlayerScrimContent,
                    fontWeight = FontWeight.Bold,
                )
            }
            return@content
        }
        Row(
            modifier =
                Modifier
                    .wrapContentWidth()
                    .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text =
                    if (showRemainingTime) {
                        "-" + formatPlayerTime(remainingSeconds * 1000L)
                    } else {
                        formatPlayerTime(elapsedSeconds * 1000L)
                    },
                style = MaterialTheme.typography.labelSmall,
                color = PlayerScrimContent,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = " / ",
                style = MaterialTheme.typography.labelSmall,
                color = PlayerScrimContentSecondary,
            )
            Text(
                text = formatPlayerTime(duration),
                style = MaterialTheme.typography.labelSmall,
                color = PlayerScrimContentSecondary,
            )
        }
    }

    if (onClick != null) {
        // Dokunma hedefi 48 dp (ticket 39), görsel hap 32 dp: hapın yeri değişmez.
        val source = remember { MutableInteractionSource() }
        PlayerTouchTarget(
            modifier = Modifier,
            interactionSource = source,
            onClick = onClick,
        ) {
            Surface(
                color = containerColor,
                shape = CircleShape,
                modifier = modifier,
            ) {
                Box(
                    modifier =
                        Modifier
                            .clip(CircleShape)
                            .indication(source, ripple(color = PlayerScrimContent)),
                ) { content() }
            }
        }
    } else {
        Surface(
            color = containerColor,
            shape = CircleShape,
            modifier = modifier,
        ) { content() }
    }
}
