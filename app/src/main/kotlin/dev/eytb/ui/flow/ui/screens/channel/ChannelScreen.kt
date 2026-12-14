/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/screens/channel/ChannelScreen.kt
 * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.screens.channel

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.eytb.EytbScreenScaffold
import dev.eytb.EytbTab
import dev.eytb.FeedLayout
import dev.eytb.gate.ChannelPlaylist
import dev.eytb.gate.VideoSummary
import java.time.Instant

/*
 * Özellik çıkarımı — kopyalanan ekranın nesi kaldı, nesi gitti:
 *
 * Kaldırılanlar:
 * - **Hilt** (`hiltViewModel()`, `ChannelViewModel`): eytb'de DI çerçevesi yok. Veri
 *   `ChannelTabController`'dan geliyor ve o da **yapıcıdan** aldığı `ContentSource`'a
 *   (yani kapıya) bağlı. `ChannelViewModel.kt` bilinçli olarak kopyalanmadı: Flow'un
 *   Hilt + Paging + Room/Settings bağımlılıklarını taşır.
 * - **Üst çubuk** (`FlowTopBar`, kayan başlık, paylaş, ızgara/liste düğmesi): eytb'nin
 *   ortak kabuğu `EytbScreenScaffold` kullanılıyor (alt çubuk her durakta görünür).
 *   Paylaş bir **çıkış yolu** (ADR-0001), ızgara/liste kararı ölçülen genişlikten
 *   (`rememberFeedGridLayout`).
 * - **`FlowGoneState` / `FlowErrorState` / `uiState.isGone`**: kanal yok/erişilemez hâli
 *   sekme gövdesinde ele alınıyor (`ChannelRequestErrorState` + "Yeniden dene");
 *   eytb'de "kanal YouTube'dan silindi" ayrı bir sayfa değil.
 * - **Kanal içi arama**, **topluluk gönderileri** (`ChannelCommunityController`,
 *   `MediaPostCommentsSheet`), **abone ol/bildirim**, **AI bandı**: kapsam dışı.
 * - `ChannelRequestDiagnostics` (Flow'a özgü tanı) ve `ChannelSearchResults` (çağrısı yok)
 *   kopyalanmadı — çağrısız kopya ölü koddur (ADR-0005).
 *
 * Eklenenler:
 * - `feedLayout`: ızgara/liste tercihi ebeveyn ayarından geliyor (ticket 34 kuralı).
 *   Flow bu kararı kanal sayfasının kendi düğmesiyle veriyordu; eytb'de tek bir yer var.
 */

/**
 * Kanal sayfası — Flow'un iskeleti: **başlık + sekmeler + sekme gövdesi**.
 *
 * Sekme gövdeleri `ChannelContent`'te; bu dosya yalnız kabuğu (üst çubuk, alt çubuk, geri)
 * ve durum aktarımını taşıyor. Tüm içerik okumaları [ChannelTabController] üzerinden
 * kapıdan geçer (ADR-0001); bu ekranın elinde adres yok.
 */
@Composable
internal fun ChannelScreen(
    uiState: ChannelUiState,
    controller: ChannelTabController,
    now: Instant,
    feedLayout: FeedLayout,
    onBack: () -> Unit,
    onSelectTab: (EytbTab) -> Unit,
    onTabSelected: (ChannelScreenTab) -> Unit,
    onRetryTab: (ChannelScreenTab) -> Unit,
    onOpenVideo: (VideoSummary) -> Unit,
    onOpenPlaylist: (ChannelPlaylist) -> Unit,
    isPlaylistSaved: (String) -> Boolean,
    onTogglePlaylistSave: (ChannelPlaylist) -> Unit,
    watchProgress: (VideoSummary) -> Float?,
    accessibilityLabel: (VideoSummary) -> String,
    /**
     * eytb uyarlaması (ticket 58): ekran **bir panonun sağ yarısında** çiziliyor.
     *
     * Gövde aynı `ChannelContent`: yalnız kendi rayı, üst çubuğu ve alt çubuğu çizilmiyor —
     * iki panel yan yana gelince iki gezinme rayı iki üst çubuk demek olurdu. Çerçeveyi
     * barındıran ekran (`ChannelsTab`, çift panel) sağlıyor.
     */
    embedded: Boolean = false,
) {
    val content: @Composable () -> Unit = {
        ChannelContent(
            uiState = uiState,
            controller = controller,
            now = now,
            feedLayout = feedLayout,
            onTabSelected = onTabSelected,
            onRetry = onRetryTab,
            onOpenVideo = onOpenVideo,
            onOpenPlaylist = onOpenPlaylist,
            isPlaylistSaved = isPlaylistSaved,
            onTogglePlaylistSave = onTogglePlaylistSave,
            watchProgress = watchProgress,
            accessibilityLabel = accessibilityLabel,
            modifier = Modifier.fillMaxSize(),
        )
    }

    if (embedded) {
        content()
    } else {
        EytbScreenScaffold(
            title = "Kanallar",
            tab = EytbTab.Channels,
            onSelect = onSelectTab,
            onBack = onBack,
        ) { content() }
    }
}
