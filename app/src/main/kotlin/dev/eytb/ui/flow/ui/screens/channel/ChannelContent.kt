/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/screens/channel/ChannelContent.kt
 * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.screens.channel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.eytb.FeedLayout
import dev.eytb.gate.ChannelPlaylist
import dev.eytb.gate.VideoSummary
import dev.eytb.gate.uploadedAtText
import dev.eytb.ui.flow.ui.components.channel.ChannelAboutSection
import dev.eytb.ui.flow.ui.components.channel.ChannelHeaderSection
import dev.eytb.ui.flow.ui.components.channel.ChannelPlaylistRow
import dev.eytb.ui.flow.ui.components.channel.ChannelReadingPane
import dev.eytb.ui.flow.ui.components.channel.ChannelTabRow
import dev.eytb.LocalContentInsets
import dev.eytb.ui.flow.ui.components.rememberFeedGridLayout
import dev.eytb.ui.flow.ui.components.shared.FlowEmptyState
import dev.eytb.ui.flow.ui.components.shared.FlowLoadingIndicator
import dev.eytb.ui.flow.ui.components.shared.animateMediaListItem
import dev.eytb.ui.flow.ui.components.shared.card.MediaVideoCard
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.launch

/*
 * Özellik çıkarımı — Flow'un iskeleti korundu, veri katmanı bizim:
 *
 * Kaldırılanlar:
 * - **Kayan (collapse) başlık**: Flow `NestedScrollConnection` + `graphicsLayer` ile
 *   başlığı yukarı kaydırıp üst çubuğa adı taşıyor, D-pad'de başlığı katlıyor. eytb'de
 *   D-pad yok ve üst çubuk zaten kanal adını yazmıyor; başlık **sabit**: gövde onun
 *   altından geçiyor (opak zemin), yani aynı görünüm, çok daha az durum makinesi.
 *   `onCollapsedTitleVisibilityChange`, `headerFoldSpec`, `contentHasFocus` çıkarıldı.
 * - **Sekmelerin kaydırma konumu belleği** (`initialScrollIndex`, `onScrollChanged`,
 *   `rememberSaveable` `scrolledFor`): ticket 36'nın kabulü "sekme değişimi kaydırma
 *   konumunu **sıfırlıyor**" diyor; bu yüzden konum saklanmıyor, sıfırlanıyor.
 * - **Kanal içi arama** (`ChannelSearchResults`), **Home rafları** (`FeedShelfSections`,
 *   `SectionTarget`), **Shorts**, **topluluk gönderileri**, **filtre çubuğu**
 *   (`ChannelFilterBar`), **liste/ızgara düğmesi**, **paylaş**: ürün kapsamı dışı
 *   (bkz. `ChannelScreenTab.kt`). `ChannelSearchResults.kt` ve `SectionTarget.kt` bu
 *   yüzden **kopyalanmadı**: çağrısı olmayan kopya ölü koddur (ADR-0005).
 * - `LocalDpadNavigation`, `flowBottomContentPadding()` (Flow'un alt çubuğu için), `key(visibleTabs)`
 *   pager sarmalı: sekmeler sabit dört tane olduğu için sayı hiç değişmiyor.
 *
 * Eklenenler (bizim ürünümüz):
 * - **Sekme gövdeleri** tek tek yazıldı (`Videos`, `Live`, `Playlists`, `About`), çünkü
 *   Flow'un gövdesi (`ChannelTabItems`) Paging + `FeedItem` + Coil taşıyor.
 * - **Izgara/liste kuralı** ticket 34'ten yeniden kullanılıyor (`rememberFeedGridLayout`):
 *   dikeyde tek sütun liste, yatayda 2–3 sütun ızgara. Bu, Flow'un
 *   `channelIsGridView` tercihinin yerini alıyor — tercih değil, **ölçülen genişlik** kararı.
 * - **Çevrimdışı**: elde liste varken oluşan hata listeyi silmiyor; üstüne tek satır uyarı
 *   düşüyor (`ChannelInlineWarning`), altında "Yeniden dene".
 */

/**
 * Kanal sayfasının gövdesi: **sabit** başlık + sekme şeridi, altında sayfalayıcı.
 *
 * Başlık, ızgaraların `contentPadding.top`'uyla **ölçülerek** yer açıyor: gövde başlığın
 * altından kayıyor ama opak zemin sayesinde görünmüyor (Flow'un aynı numarası, sabit hâli).
 */
@Composable
internal fun ChannelContent(
    uiState: ChannelUiState,
    controller: ChannelTabController,
    now: Instant,
    feedLayout: FeedLayout,
    onTabSelected: (ChannelScreenTab) -> Unit,
    onRetry: (ChannelScreenTab) -> Unit,
    onOpenVideo: (VideoSummary) -> Unit,
    onOpenPlaylist: (ChannelPlaylist) -> Unit,
    /** Yer imi durumu — kayıtlı liste `Listeler` sekmesinde de görünüyor (ticket 36). */
    isPlaylistSaved: (String) -> Boolean,
    onTogglePlaylistSave: (ChannelPlaylist) -> Unit,
    watchProgress: (VideoSummary) -> Float?,
    accessibilityLabel: (VideoSummary) -> String,
    zone: ZoneId = ZoneId.systemDefault(),
    modifier: Modifier = Modifier,
) {
    val tabs = remember { channelScreenTabs() }
    val pagerState =
        rememberPagerState(
            initialPage = tabs.indexOf(uiState.selectedTab).coerceAtLeast(0),
            pageCount = { tabs.size },
        )
    val settledTab = tabs.getOrElse(pagerState.settledPage) { tabs.first() }
    val scope = rememberCoroutineScope()

    // Sekme yalnız **tam oturduğunda** yükleniyor: yarım kalan kaydırma, iki sekmenin aynı
    // anda istek yapması demek olurdu (Flow'un `settledPage` gerekçesi).
    // Anahtarda `controller` da var: iki panelde (ticket 58, ≥900 dp) kanal değişince
    // denetleyici yeniden kuruluyor (`remember(channelId)`), `settledTab` aynı kalıyor.
    // Yalnız sekmeye anahtarlıysa efekt yeniden koşmaz ve yeni kanalın verisi hiç yüklenmez.
    LaunchedEffect(controller, settledTab) {
        onTabSelected(settledTab)
        controller.ensureLoaded(settledTab)
    }

    val videosGridState = rememberLazyGridState()
    val playlistsListState = rememberLazyListState()
    val aboutListState = rememberLazyListState()

    // Sekme değişimi kaydırma konumunu **sıfırlıyor** (ticket 36 kabulü). Her sekmenin kendi
    // durumu var: ızgaradan listeye geçerken indeks karışmıyor.
    var scrolledFor by rememberSaveable { mutableStateOf<ChannelScreenTab?>(null) }
    LaunchedEffect(settledTab) {
        if (scrolledFor != null && scrolledFor != settledTab) {
            when (settledTab) {
                ChannelScreenTab.Videos -> videosGridState.scrollToItem(0)
                ChannelScreenTab.Playlists -> playlistsListState.scrollToItem(0)
                ChannelScreenTab.About -> aboutListState.scrollToItem(0)
                ChannelScreenTab.Live -> Unit
            }
        }
        scrolledFor = settledTab
    }

    var headerHeightPx by remember { mutableFloatStateOf(0f) }
    val headerHeightDp = with(LocalDensity.current) { headerHeightPx.toDp() }
    val contentPadding = PaddingValues(top = headerHeightDp, bottom = 8.dp)

    val videosState = controller.stateOf(ChannelScreenTab.Videos)
    val aboutState = controller.stateOf(ChannelScreenTab.About)

    Box(modifier = modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.Top,
        ) { page ->
            when (tabs.getOrElse(page) { tabs.first() }) {
                ChannelScreenTab.Videos -> ChannelVideosPane(
                    state = videosState,
                    gridState = videosGridState,
                    contentPadding = contentPadding,
                    feedLayout = feedLayout,
                    now = now,
                    zone = zone,
                    onRetry = { onRetry(ChannelScreenTab.Videos) },
                    onLoadMore = controller::loadMoreVideos,
                    onOpenVideo = onOpenVideo,
                    watchProgress = watchProgress,
                    accessibilityLabel = accessibilityLabel,
                )

                // **Canlı** (ticket 37): canlı yayınlar `CANLI` rozetiyle listeleniyor.
                // Boş liste dürüst: "şu an yayın yok" — "gösterilmiyor" değil.
                ChannelScreenTab.Live -> ChannelLivePane(
                    state = controller.stateOf(ChannelScreenTab.Live),
                    contentPadding = contentPadding,
                    onRetry = { onRetry(ChannelScreenTab.Live) },
                    onOpenVideo = onOpenVideo,
                    accessibilityLabel = accessibilityLabel,
                )

                ChannelScreenTab.Playlists -> ChannelPlaylistsPane(
                    state = controller.stateOf(ChannelScreenTab.Playlists),
                    listState = playlistsListState,
                    contentPadding = contentPadding,
                    onRetry = { onRetry(ChannelScreenTab.Playlists) },
                    onOpenPlaylist = onOpenPlaylist,
                    isPlaylistSaved = isPlaylistSaved,
                    onTogglePlaylistSave = onTogglePlaylistSave,
                )

                ChannelScreenTab.About -> ChannelAboutPane(
                    state = aboutState,
                    name = aboutState.about?.name ?: uiState.name,
                    videoCountText = videoCountTextOf(videosState),
                    lastUploadText = lastUploadTextOf(videosState, now, zone),
                    listState = aboutListState,
                    contentPadding = contentPadding,
                    onRetry = { onRetry(ChannelScreenTab.About) },
                )
            }
        }

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .onSizeChanged { headerHeightPx = it.height.toFloat() },
        ) {
            ChannelHeaderSection(
                name = uiState.name,
                videoCountText = videoCountTextOf(videosState),
                lastUploadText = lastUploadTextOf(videosState, now, zone),
            )
            ChannelTabRow(
                selectedIndex = pagerState.currentPage,
                tabs = tabs.map { it.title },
                onTabSelected = { index -> scope.launch { pagerState.animateScrollToPage(index) } },
            )
        }
    }
}

/**
 * **Canlı** sekmesi gövdesi (ticket 37).
 *
 * Neden ayrı bir gövde: canlı yayının sayfalanması yok (canlı sekmesi tek sayfa) ve satırın
 * künyesi farklı — süre/tarih yerine `CANLI` rozeti. Ortak bir ızgara bileşenine üç
 * parametre eklemek yerine on beş satırlık bir gövde yazıldı; kopyalanan yüzey küçük kalsın.
 */
@Composable
private fun ChannelLivePane(
    state: ChannelTabState,
    contentPadding: PaddingValues,
    onRetry: () -> Unit,
    onOpenVideo: (VideoSummary) -> Unit,
    accessibilityLabel: (VideoSummary) -> String,
) {
    when {
        !state.loaded && state.isLoading -> PaddedPane(contentPadding) { FlowLoadingIndicator() }

        !state.loaded && state.error != null ->
            PaddedPane(contentPadding) {
                ChannelRequestErrorState(message = state.error, onRetry = onRetry)
            }

        !state.loaded -> PaddedPane(contentPadding) { FlowLoadingIndicator() }

        state.live.isEmpty() -> PaddedPane(contentPadding) {
            FlowEmptyState(
                title = "Bu kanalda canlı yayın yok",
                // Tek satır uyarı **elde veri varken** oluşan bir hatayı anlatır (çevrimdışı
                // kuralı); hata yoksa alt satır boş kalır.
                subtitle = state.error,
                action = { TextButton(onClick = onRetry) { Text("Yeniden dene") } },
            )
        }

        else ->
            LazyColumn(
                state = rememberLazyListState(),
                modifier = Modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(
                        top = contentPadding.calculateTopPadding(),
                        bottom = contentPadding.calculateBottomPadding(),
                    ),
            ) {
                state.error?.let { message ->
                    item(key = "error") { ChannelInlineWarning(message = message, onRetry = onRetry) }
                }

                items(state.live, key = { it.videoId.value }) { video ->
                    MediaVideoCard(
                        video = video,
                        // Kanal adı başlıkta; canlıda tarih de yok (YouTube tarih vermiyor).
                        channelName = null,
                        uploadedLabel = null,
                        watchProgress = null,
                        onClick = { onOpenVideo(video) },
                        contentDescription = accessibilityLabel(video),
                        dense = false,
                        modifier = animateMediaListItem(),
                    )
                }
            }
    }
}

/** "N video" / "N+ video" / "video yok" — bilinmeyen sayı **yazılmaz**. */
private fun videoCountTextOf(state: ChannelTabState): String? =
    when {
        !state.loaded -> null
        state.videos.isEmpty() -> "video yok"
        state.canLoadMore -> "${state.videos.size}+ video"
        else -> "${state.videos.size} video"
    }

private fun lastUploadTextOf(
    state: ChannelTabState,
    now: Instant,
    zone: ZoneId,
): String? =
    state.videos.firstOrNull()?.uploadedAt
        ?.let { "son video " + uploadedAtText(it, now, zone) }

/** Başlığın altından başlayan tekil gövdeler (Canlı) için boşluk. */
@Composable
private fun PaddedPane(
    contentPadding: PaddingValues,
    content: @Composable () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(top = contentPadding.calculateTopPadding()),
    ) {
        content()
    }
}

// ------------------------------------------------------------------ Videolar

/**
 * Videolar sekmesi: ızgara (yatay) / liste (dikey), tek sütun kuralı ticket 34'ten.
 *
 * Yükleme/hata/boş üçlüsü **aynı** yerde: ilk sayfa gelmediyse tam ekran hata + "Yeniden
 * dene"; liste varsa hata **tek satır** olarak üstte durur, liste kaybolmaz.
 */
@Composable
private fun ChannelVideosPane(
    state: ChannelTabState,
    gridState: LazyGridState,
    contentPadding: PaddingValues,
    feedLayout: FeedLayout,
    now: Instant,
    zone: ZoneId,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenVideo: (VideoSummary) -> Unit,
    watchProgress: (VideoSummary) -> Float?,
    accessibilityLabel: (VideoSummary) -> String,
) {
    when {
        !state.loaded && state.isLoading -> PaddedPane(contentPadding) { FlowLoadingIndicator() }

        !state.loaded && state.error != null ->
            PaddedPane(contentPadding) {
                ChannelRequestErrorState(message = state.error, onRetry = onRetry)
            }

        !state.loaded -> PaddedPane(contentPadding) { FlowLoadingIndicator() }

        state.videos.isEmpty() -> PaddedPane(contentPadding) {
            FlowEmptyState(
                title = "Bu kanalda video yok",
                subtitle = state.error,
                action = { TextButton(onClick = onRetry) { Text("Yeniden dene") } },
            )
        }

        else ->
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                // Pencere genişliği + rayın maliyeti çerçeveden (ticket 54); ızgaranın kendi
                // ölçtüğü genişlik ray açıkken eşiğin altında kalıyordu.
                val contentInsets = LocalContentInsets.current
                val gridLayout =
                    rememberFeedGridLayout(
                        maxWidth = contentInsets.windowWidthOr(maxWidth),
                        columnPreference = feedLayout,
                        railWidth = contentInsets.railWidth,
                    )
                LazyVerticalGrid(
                    state = gridState,
                    columns = gridLayout.cells,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding =
                        PaddingValues(
                            start = gridLayout.contentPadding,
                            end = gridLayout.contentPadding,
                            top = contentPadding.calculateTopPadding(),
                            bottom = contentPadding.calculateBottomPadding(),
                        ),
                    verticalArrangement = Arrangement.spacedBy(gridLayout.rowSpacing),
                ) {
                    state.error?.let { message ->
                        item(key = "error", span = { GridItemSpan(maxLineSpan) }) {
                            ChannelInlineWarning(message = message, onRetry = onRetry)
                        }
                    }

                    items(state.videos, key = { it.videoId.value }) { video ->
                        MediaVideoCard(
                            video = video,
                            // Kanal adı başlıkta: künyede **tarih** daha çok bilgi taşıyor.
                            channelName = null,
                            uploadedLabel = uploadedAtText(video.uploadedAt, now, zone),
                            watchProgress = watchProgress(video),
                            onClick = { onOpenVideo(video) },
                            contentDescription = accessibilityLabel(video),
                            dense = gridLayout.dense,
                            modifier = animateMediaListItem(),
                        )
                    }

                    if (state.canLoadMore) {
                        item(key = "more", span = { GridItemSpan(maxLineSpan) }) {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                TextButton(onClick = onLoadMore, enabled = !state.isLoadingMore) {
                                    Text(if (state.isLoadingMore) "Yükleniyor" else "Daha fazla")
                                }
                            }
                        }
                    }
                }
            }
    }
}

// -------------------------------------------------------- Oynatma listeleri

/** Kanalın **kendi** listeleri. Liste açmak izin vermez: içindekiler oynatma anında kapıdan geçer. */
@Composable
private fun ChannelPlaylistsPane(
    state: ChannelTabState,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onRetry: () -> Unit,
    onOpenPlaylist: (ChannelPlaylist) -> Unit,
    isPlaylistSaved: (String) -> Boolean,
    onTogglePlaylistSave: (ChannelPlaylist) -> Unit,
) {
    when {
        !state.loaded && state.isLoading -> PaddedPane(contentPadding) { FlowLoadingIndicator() }

        !state.loaded && state.error != null ->
            PaddedPane(contentPadding) {
                ChannelRequestErrorState(message = state.error, onRetry = onRetry)
            }

        state.playlists.isEmpty() -> PaddedPane(contentPadding) {
            FlowEmptyState(
                title = "Bu kanalda oynatma listesi yok",
                subtitle = state.error,
                action = { TextButton(onClick = onRetry) { Text("Yeniden dene") } },
            )
        }

        else ->
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = contentPadding,
            ) {
                state.error?.let { message ->
                    item(key = "error") { ChannelInlineWarning(message = message, onRetry = onRetry) }
                }
                items(state.playlists, key = { it.id }) { playlist ->
                    ChannelPlaylistRow(
                        playlist = playlist,
                        saved = isPlaylistSaved(playlist.id),
                        onClick = { onOpenPlaylist(playlist) },
                        onToggleSave = { onTogglePlaylistSave(playlist) },
                        modifier = animateMediaListItem(),
                    )
                }
            }
    }
}

// -------------------------------------------------------------- Hakkında

/** Hakkında: açıklama + künye. Bağlantı yok, tıklanacak bir şey yok (ADR-0001). */
@Composable
private fun ChannelAboutPane(
    state: ChannelTabState,
    name: String,
    videoCountText: String?,
    lastUploadText: String?,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onRetry: () -> Unit,
) {
    when {
        !state.loaded && state.isLoading -> PaddedPane(contentPadding) { FlowLoadingIndicator() }

        !state.loaded && state.error != null ->
            PaddedPane(contentPadding) {
                ChannelRequestErrorState(message = state.error, onRetry = onRetry)
            }

        else ->
            ChannelReadingPane {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = contentPadding,
                ) {
                    item {
                        ChannelAboutSection(
                            description = state.about?.description,
                            videoCountText = videoCountText,
                            lastUploadText = lastUploadText,
                            channelName = state.about?.name ?: name,
                        )
                    }
                }
            }
    }
}

// ------------------------------------------------------------------ uyarı

/**
 * Liste **dururken** oluşan hata: tek satır + "Yeniden dene".
 *
 * Çevrimdışı kuralı (ticket 36): son bilinen liste kaybolmaz, üstüne bu satır düşer.
 * Metin çağırandan geliyor ve **tek cümle** (`docs/design/v1-screens.md` §4).
 */
@Composable
private fun ChannelInlineWarning(
    message: String,
    onRetry: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onRetry) { Text("Yeniden dene") }
    }
}
