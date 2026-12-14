/*
 * Kaynak: Flow (GPL-3.0), ui/components/videoplayer/controls/VideoPlayerTopBar.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.controls

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.components.shared.FlowGlyphs
import dev.eytb.ui.flow.ui.theme.PlayerScrim
import dev.eytb.ui.flow.ui.theme.PlayerScrimContent
import dev.eytb.ui.flow.ui.theme.PlayerScrimContentSecondary

/*
 * Özellik çıkarımı — hedef ekran `docs/design/reference/flow-player-settings.png`, üst bar:
 * `⌄ · (başlık) · altyazı · ⚙`.
 *
 * Çıkarılanlar:
 * - **`PlayerOverlayPreferences`** (Flow'un hangi düğmenin görüneceğini seçtiği tercih nesnesi):
 *   bizde ayar ekranı yok, düğme kümesi ürünün kendi sabiti. Parametre sınıfı çıkarıldı.
 * - **Cast** (`onCastClick`): Cast SDK kapalı kaynak, GPL-3 ile birleştirilemez (AGENTS değişmezi).
 * - **PiP, uyku zamanlayıcısı, ses-only (kulaklık), oto oynatma, SponsorBlock, canlı sohbet,
 *   kuyruk, yeniden boyutlandırma (aspect/zoom), PlayOn (uzaktan oynatma), "kare kaydet"**.
 * - `stringResource(R.string.*)` → Türkçe metin; `Icons.*` → `FlowGlyphs.*`.
 * Kalan: minimise (⌄), başlık/kanal, altyazı anahtarı, ayarlar.
 */

/**
 * The row of actions along the top of the player: minimise, title, and the actions our product has.
 */
@Composable
internal fun VideoPlayerTopBar(
    isFullscreen: Boolean,
    videoTitle: String?,
    channelName: String?,
    isSubtitlesEnabled: Boolean,
    showsSubtitlesToggle: Boolean,
    topPadding: Dp,
    horizontalPadding: () -> Dp,
    verticalPadding: Dp,
    rowMinHeight: Dp,
    pillHeight: Dp,
    actionButtonSize: Dp,
    actionIconSize: Dp,
    actionSpacing: Dp,
    actions: PlayerControlActions,
    modifier: Modifier = Modifier,
) {
    val showsTitle = isFullscreen && !videoTitle.isNullOrBlank()
    // Beside a two-line title the buttons line up with its first line, not the middle of the block.
    val rowAlignment = if (showsTitle) Alignment.Top else Alignment.CenterVertically
    val titleLineHeightSp = MaterialTheme.typography.titleMedium.lineHeight
    val titleLineHeight = with(LocalDensity.current) { titleLineHeightSp.toDp() }
    val titleTopInset = ((actionButtonSize - titleLineHeight) / 2 - TitleRippleVerticalInset).coerceAtLeast(0.dp)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .playerEdgeScrim(ScrimEdge.Top, PlayerScrim.copy(alpha = TOP_BAR_SCRIM_ALPHA))
                .padding(top = topPadding),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = rowMinHeight)
                    .insetPadding(horizontalPadding)
                    .padding(vertical = verticalPadding),
            verticalAlignment = rowAlignment,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = rowAlignment,
                horizontalArrangement = Arrangement.spacedBy(actionSpacing),
            ) {
                PlayerPillIconButton(
                    onClick = actions.onBack,
                    icon = FlowGlyphs.KeyboardArrowDown,
                    contentDescription = "Küçült",
                    buttonSize = actionButtonSize,
                    iconSize = actionIconSize,
                    containerColor = Color.Transparent,
                )

                if (showsTitle) {
                    Column(
                        modifier =
                            Modifier
                                .weight(1f)
                                .padding(top = titleTopInset)
                                // The ripple's padding sits inside the clip, so its rounded corners
                                // never shave a glyph; the offset keeps the text where it was.
                                .offset(x = -TitleRippleHorizontalInset)
                                .clip(MaterialTheme.shapes.small)
                                .padding(horizontal = TitleRippleHorizontalInset, vertical = TitleRippleVerticalInset),
                    ) {
                        Text(
                            text = videoTitle.orEmpty(),
                            color = PlayerScrimContent,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!channelName.isNullOrBlank()) {
                            Text(
                                text = channelName,
                                color = PlayerScrimContentSecondary,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(actionSpacing),
            ) {
                // **Listeye ekle** (ticket 21). Yalnız eylem verildiyse görünür; oynatıcı
                // dışında bir önizlemede düğme olmaz.
                actions.onAddToPlaylist?.let { addToPlaylist ->
                    TopBarIconButton(
                        onClick = addToPlaylist,
                        buttonSize = actionButtonSize,
                        iconSize = actionIconSize,
                        icon = FlowGlyphs.PlaylistAdd,
                        contentDescription = "Listeye ekle",
                    )
                }

                // Altyazı anahtarı yalnızca gerçekten bir altyazı izi varsa görünür: olmayan bir
                // düğme, çocuğun dokunup hiçbir şey olmamasını öğretir.
                //
                // **İşaretlenebilir** (parity #18, `player-ui.md` #8): eskiden sıradan bir
                // `IconButton`'dı, TalkBack altyazıların açık mı kapalı mı olduğunu
                // söylemiyordu. Şimdi aç/kapa anahtarı olarak duyurulur.
                if (showsSubtitlesToggle) {
                    TopBarToggleIconButton(
                        checked = isSubtitlesEnabled,
                        onCheckedChange = actions.onSubtitleClick,
                        buttonSize = actionButtonSize,
                        iconSize = actionIconSize,
                        icon = FlowGlyphs.ClosedCaption,
                        contentDescription = "Altyazılar",
                    )
                }

                TopBarIconButton(
                    onClick = actions.onSettingsClick,
                    buttonSize = actionButtonSize,
                    iconSize = actionIconSize,
                    icon = FlowGlyphs.Settings,
                    contentDescription = "Oynatıcı ayarları",
                )
            }
        }
    }
}

private val TitleRippleHorizontalInset = 4.dp
private val TitleRippleVerticalInset = 2.dp

@Composable
private fun TopBarIconButton(
    onClick: () -> Unit,
    buttonSize: Dp,
    iconSize: Dp,
    icon: ImageVector,
    contentDescription: String,
    tint: Color = PlayerScrimContent,
) {
    val haptics = LocalHapticFeedback.current
    IconButton(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            onClick()
        },
        modifier = Modifier.size(buttonSize),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Üst barda **açık/kapalı** bir eylem (parity #18). Flow: `TopBarToggleIconButton`.
 *
 * İşaret durumu ve rol semantik olarak yayınlanır; ikonun kendi `contentDescription`'ı
 * `null`, yoksa ad iki kez okunur.
 */
@Composable
private fun TopBarToggleIconButton(
    checked: Boolean,
    onCheckedChange: () -> Unit,
    buttonSize: Dp,
    iconSize: Dp,
    icon: ImageVector,
    contentDescription: String,
) {
    val haptics = LocalHapticFeedback.current
    IconButton(
        onClick = {
            haptics.performHapticFeedback(
                if (checked) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn,
            )
            onCheckedChange()
        },
        modifier =
            Modifier
                .size(buttonSize)
                .semantics {
                    role = subtitleToggleRole()
                    toggleableState = subtitleToggleableState(checked)
                    this.contentDescription = contentDescription
                },
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (checked) MaterialTheme.colorScheme.primary else PlayerScrimContent,
            modifier = Modifier.size(iconSize),
        )
    }
}

/** Flow: `PlayerTopBarMetrics` — üst barın ölçüleri tek yerde. */
internal data class PlayerTopBarMetrics(
    val topPadding: Dp,
    val horizontalPadding: Dp,
    val verticalPadding: Dp,
    val rowMinHeight: Dp,
    val pillHeight: Dp,
    val actionButtonSize: Dp,
    val actionIconSize: Dp,
    val actionSpacing: Dp,
)
