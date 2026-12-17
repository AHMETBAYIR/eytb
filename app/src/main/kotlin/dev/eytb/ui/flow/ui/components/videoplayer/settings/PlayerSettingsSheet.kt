/*
 * Kaynak: Flow (GPL-3.0), ui/components/videoplayer/settings/PlayerSettingsSheet.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.components.shared.FlowBottomSheet
import dev.eytb.ui.flow.ui.components.shared.FlowSheetHeader
import dev.eytb.ui.flow.ui.components.shared.defaultSheetExpandedHeight
import dev.eytb.ui.flow.ui.components.shared.rememberFlowBottomSheetState

/*
 * Özellik çıkarımı:
 * - Sayfalar: Main, Quality, Speed, Audio, Subtitles. (Flow'un `SubtitleStyle`, `Equalizer` ve
 *   `SphericalDragSpeed` sayfaları çıkarıldı — bkz. `PlayerSettingsPages.kt`.)
 * - Parametreler: `autoplayEnabled`/`onAutoplayToggle` **yok** (ürün otomatik oynatmayı yasakladı),
 *   `ambient*`, `zoomToFill*`, `spherical*`, `sponsorBlock*`, `notePositionMs`, `onAddNote`,
 *   `onSaveFrame`, `onCastClick`, `onPipClick`, `onSleepTimerClick`, `onStatsForNerds`,
 *   `onSkipSilenceToggle`, `onVolumeNormalizationToggle`, `onStableVolumeToggle`,
 *   `subtitleStyle*`, `onSubtitleOffsetChange`, `onAddSubtitleFile` çıkarıldı.
 * - `LocalMediaNavigator` (ekolayzır sayfasına gitmek için) çıkarıldı: navigasyon kütüphanemiz yok.
 * - `R.string` → Türkçe metin.
 */

@Composable
fun SettingsMenuDialog(
    playerState: PlayerSettingsState,
    subtitlesEnabled: Boolean,
    onDismiss: () -> Unit,
    initialPage: PlayerSettingsPage = PlayerSettingsPage.Main,
    onQualitySelected: (QualityOption) -> Unit = {},
    onAudioTrackSelected: (Int) -> Unit = {},
    onSpeedSelected: (Float) -> Unit = {},
    onSubtitleSelected: (Int) -> Unit = {},
    onDisableSubtitles: () -> Unit = {},
    onLoopToggle: (Boolean) -> Unit,
    onSkipSilenceToggle: (Boolean) -> Unit = {},
    onPreferAutoToggle: (Boolean) -> Unit = {},
    expandedHeight: Dp? = null,
    collapsedHeight: Dp = 0.dp,
    enableVerticalDismiss: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberFlowBottomSheetState()
    var currentPage by remember { mutableStateOf(initialPage) }
    val currentTitle =
        when (currentPage) {
            PlayerSettingsPage.Main -> "Oynatıcı Ayarları"
            PlayerSettingsPage.Quality -> "Kalite"
            PlayerSettingsPage.Speed -> "Oynatma Hızı"
            PlayerSettingsPage.Audio -> "Dublaj"
            PlayerSettingsPage.Subtitles -> "Altyazılar"
            PlayerSettingsPage.Statistics -> "İstatistikler"
        }
    val backPage = if (currentPage == PlayerSettingsPage.Main) null else PlayerSettingsPage.Main

    LaunchedEffect(initialPage) {
        currentPage = initialPage
    }

    FlowBottomSheet(
        onDismiss = onDismiss,
        modifier = modifier,
        state = sheetState,
        expandedHeight = expandedHeight ?: defaultSheetExpandedHeight(),
        collapsedHeight = collapsedHeight,
        dismissible = enableVerticalDismiss,
        dismissOnOutsideTap = false,
        shape = RectangleShape,
        containerColor = MaterialTheme.colorScheme.surface,
        onBack = backPage?.let { page -> { currentPage = page } },
        header = { dragModifier ->
            FlowSheetHeader(
                inSidePane = !enableVerticalDismiss,
                title = currentTitle,
                onClose = { sheetState.dismiss() },
                modifier = dragModifier,
                onBack = backPage?.let { page -> { currentPage = page } },
                contentPadding = PaddingValues(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
                closeButtonSize = null,
                dividerAlpha = 0.4f,
            )
        },
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = SheetContentVerticalPadding),
        ) {
            when (currentPage) {
                PlayerSettingsPage.Main -> {
                    PlayerSettingsMainPage(
                        playerState = playerState,
                        subtitlesEnabled = subtitlesEnabled,
                        onNavigateToPage = { currentPage = it },
                        onLoopToggle = onLoopToggle,
                onSkipSilenceToggle = onSkipSilenceToggle,
                onPreferAutoToggle = onPreferAutoToggle,
                    )
                }

                PlayerSettingsPage.Quality -> {
                    PlayerSettingsQualityPage(
                        availableQualities = playerState.availableQualities,
                        currentQuality = playerState.currentQuality,
                        currentQualityKey = playerState.currentQualityKey,
                        onQualitySelected = {
                            onQualitySelected(it)
                            sheetState.dismiss()
                        },
                    )
                }

                PlayerSettingsPage.Speed -> {
                    PlayerSettingsSpeedPage(
                        currentSpeed = playerState.playbackSpeed,
                        onSpeedSelected = onSpeedSelected,
                        onSpeedSelectionFinished = { sheetState.dismiss() },
                    )
                }

                PlayerSettingsPage.Audio -> {
                    PlayerSettingsAudioPage(
                        availableAudioTracks = playerState.availableAudioTracks,
                        currentAudioTrack = playerState.currentAudioTrack,
                        onTrackSelected = {
                            onAudioTrackSelected(it)
                            sheetState.dismiss()
                        },
                    )
                }

                PlayerSettingsPage.Subtitles -> {
                    PlayerSettingsSubtitlesPage(
                        availableSubtitles = playerState.availableSubtitles,
                        selectedSubtitleIndex = playerState.selectedSubtitleIndex,
                        onSubtitleSelected = { index ->
                            onSubtitleSelected(index)
                            sheetState.dismiss()
                        },
                        onDisableSubtitles = {
                            onDisableSubtitles()
                            sheetState.dismiss()
                        },
                    )
                }

                // **Meraklısı için istatistikler** (2026-12-16): canlı teknik döküm.
                PlayerSettingsPage.Statistics -> {
                    PlayerSettingsStatisticsPage(playerState.statistics)
                }
            }
        }
    }
}

enum class PlayerSettingsPage {
    Main,
    Quality,
    Speed,
    Audio,
    Subtitles,
    Statistics,
}

private val SheetContentVerticalPadding = 12.dp
