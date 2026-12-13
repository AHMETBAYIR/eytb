/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/screens/channel/ChannelScreen.kt
 * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.screens.channel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.eytb.EytbScreenScaffold
import dev.eytb.EytbTab
import dev.eytb.gate.VideoSummary
import dev.eytb.gate.uploadedAtText
import dev.eytb.ui.flow.ui.components.channel.ChannelHeaderSection
import dev.eytb.ui.flow.ui.components.shared.FlowEmptyState
import dev.eytb.ui.flow.ui.components.shared.FlowLoadingIndicator
import dev.eytb.ui.flow.ui.components.shared.animateMediaListItem
import dev.eytb.ui.flow.ui.components.shared.card.MediaVideoCard
import java.time.Instant
import java.time.ZoneId

/*
 * Özellik çıkarımı — kopyalanan ekranın nesi kaldı, nesi gitti:
 *
 * Kaldırılanlar:
 * - **Hilt** (`hiltViewModel()`, `ChannelViewModel`): eytb'de DI çerçevesi yok, ekran
 *   durumsuz; veriyi `ChannelsTab` yüklüyor (tek kapı: `AppContainer.content`).
 * - **Paging 3** (`LazyPagingItems`, `collectAsLazyPagingItems`): sayfalama `UploadsCursor`
 *   ile zaten var; ayrı bir paging motoru iki kaynak demek olurdu.
 * - **Sekmeler** (`ChannelTabKind`, `ScrollableTabRow`, `HorizontalPager`, `ChannelTabRow`,
 *   `ChannelFilterBar`, `ChannelTabController`): eytb v1'de kanalın tek sekmesi var
 *   (videolar). Ev/Shorts/Canlı/Playlist sekmeleri kapsam dışı (`spec.md` §Kapsam dışı).
 * - **Paylaş** (`Intent.ACTION_SEND`, `youtubeChannelUrl`) ve **ızgara/liste geçişi**
 *   (`PlayerPreferences.channelIsGridView`): paylaşım bir çıkış yolu (ADR-0001'in yeni
 *   yüzeyi), ızgara ise tek sütunlu üründe yok.
 * - **Kanal içi arama** (`searchActive`, `OutlinedTextField`): arama ticket 06'da yerel
 *   indekse bağlanacak; burada ikinci bir arama yolu açmak "allowlist dışına taşan arama"
 *   riski demek.
 * - **Abone ol / bildirim / not / AI bandı / topluluk gönderileri / yorumlar** — hepsi
 *   `ChannelHeaderSection` künyesinde de yazılı.
 * - **`MediaPostCommentsSheet`**, `rememberPostShareAction`, `SavedStateHandle` tabanlı
 *   kaydırma konumu belleği.
 *
 * Eklenenler (bizim ürünümüz):
 * - `ChannelPageState` — yükleme / hata / yüklendi üçlüsü açıkça yazılı; ekran **çökmez**
 *   (ticket 19: "video listesi hata verirse tek satır hata + yeniden dene").
 * - Kanal künyesinin altındaki künye satırı `ChannelSummary`'den değil, çağırandan geliyor.
 */

/**
 * Bir kanal sayfasının üç durumu. `Loaded`, elde video varken oluşan bir hatayı
 * [Loaded.error] olarak **taşır**: liste kaybolmaz, üstüne tek satır uyarı düşer.
 */
internal sealed interface ChannelPageState {

    data object Loading : ChannelPageState

    /** Hiç video yok ve sebep var: yarım ekran hata + tek düğme. */
    data class Failed(val message: String) : ChannelPageState

    data class Loaded(
        val videos: List<VideoSummary>,
        /** Kaynakta sonraki sayfa var (`UploadsPage.next != null`). */
        val hasMore: Boolean,
        val loadingMore: Boolean = false,
        /** Elde video varken oluşan hata — tek satır, liste durur. */
        val error: String? = null,
    ) : ChannelPageState
}

/**
 * Kanal videoları sayfası. Akış: geri → kanal listesi, karta dokun → oynatıcı.
 *
 * Kart bileşeni feed'le **aynı** (`MediaVideoCard`): bir video nerede görünürse görünsün
 * aynı görünür. Burada `channelName` yerine **tarih** yazılıyor — kanal sayfasında kanal
 * adı zaten başlıkta, tarih ise yeni bilgi.
 */
@Composable
internal fun ChannelScreen(
    channelName: String,
    avatarUrl: String?,
    state: ChannelPageState,
    now: Instant,
    onBack: () -> Unit,
    onSelectTab: (EytbTab) -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onVideoClick: (VideoSummary) -> Unit,
    watchProgress: (VideoSummary) -> Float?,
    accessibilityLabel: (VideoSummary) -> String,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    EytbScreenScaffold(
        title = "Kanallar",
        tab = EytbTab.Channels,
        onSelect = onSelectTab,
        onBack = onBack,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            ChannelHeaderSection(
                name = channelName,
                avatarUrl = avatarUrl,
                supportingText = supportingTextOf(state),
            )

            when (state) {
                ChannelPageState.Loading -> FlowLoadingIndicator()

                is ChannelPageState.Failed -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    ChannelRequestErrorState(message = state.message, onRetry = onRetry)
                }

                is ChannelPageState.Loaded -> if (state.videos.isEmpty()) {
                    FlowEmptyState(
                        title = "Bu kanalda video yok",
                        subtitle = state.error,
                        action = { OutlinedButton(onClick = onRetry) { Text("Yeniden dene") } },
                    )
                } else {
                    ChannelVideoList(
                        state = state,
                        now = now,
                        zone = zone,
                        onRetry = onRetry,
                        onLoadMore = onLoadMore,
                        onVideoClick = onVideoClick,
                        watchProgress = watchProgress,
                        accessibilityLabel = accessibilityLabel,
                    )
                }
            }
        }
    }
}

/**
 * Kanalın künye satırı: video sayısı **biliniyorsa** yazılır. Yüklenirken bilinmiyor, hata
 * varken de bilinmiyor — o zaman satır boş kalır, "0 video" gibi bir yalan yazılmaz.
 */
private fun supportingTextOf(state: ChannelPageState): String? =
    when (state) {
        is ChannelPageState.Loaded ->
            when {
                state.videos.isEmpty() -> null
                state.hasMore -> "${state.videos.size}+ video"
                else -> "${state.videos.size} video"
            }

        ChannelPageState.Loading, is ChannelPageState.Failed -> null
    }

@Composable
private fun ChannelVideoList(
    state: ChannelPageState.Loaded,
    now: Instant,
    zone: ZoneId,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onVideoClick: (VideoSummary) -> Unit,
    watchProgress: (VideoSummary) -> Float?,
    accessibilityLabel: (VideoSummary) -> String,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 8.dp),
    ) {
        // Elde video varken oluşan hata: liste **kaybolmaz**, üstüne tek satır düşer.
        state.error?.let { message ->
            item(key = "error") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Start,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRetry) { Text("Yeniden dene") }
                }
            }
        }

        items(state.videos, key = { it.videoId.value }) { video ->
            MediaVideoCard(
                video = video,
                channelName = null,
                uploadedLabel = uploadedAtText(video.uploadedAt, now, zone),
                watchProgress = watchProgress(video),
                onClick = { onVideoClick(video) },
                contentDescription = accessibilityLabel(video),
                modifier = animateMediaListItem(),
            )
        }

        if (state.hasMore) {
            item(key = "more") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    TextButton(onClick = onLoadMore, enabled = !state.loadingMore) {
                        Text(if (state.loadingMore) "Yükleniyor" else "Daha fazla")
                    }
                }
            }
        }
    }
}
