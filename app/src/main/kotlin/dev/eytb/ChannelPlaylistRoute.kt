package dev.eytb

import android.util.Log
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.eytb.gate.ContentDenied
import dev.eytb.gate.VideoSummary
import dev.eytb.lists.SavedPlaylistEmptiness
import dev.eytb.lists.savedPlaylistEmptiness
import dev.eytb.ui.flow.ui.components.shared.FlowEmptyState
import dev.eytb.ui.flow.ui.components.shared.FlowLoadingIndicator
import dev.eytb.ui.flow.ui.components.shared.MediaRow
import dev.eytb.ui.flow.ui.components.shared.animateMediaListItem
import dev.eytb.ui.flow.ui.components.shared.card.VideoCardThumbnail
import dev.eytb.ui.flow.ui.screens.channel.ChannelRequestErrorState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "EytbChannelPlaylist"

/**
 * **Kanal listesi** detayı — kanal sayfasının "Oynatma listeleri" sekmesinden açılır.
 *
 * Bu dosya **bizim yazdığımız** bir yüzey, Flow kopyası değil: Flow'un liste detayı
 * (`ui/screens/playlists/PlaylistDetailScreen.kt`) kapak seçimi, çoklu seçim, uzak liste
 * eşitleme ve `MediaItem` kuyruğu taşıyor. Son madde kritik: `MediaItem` **adres** taşır,
 * yani kapıyı atlayan bir oynatma yolu (ADR-0001) — kopyalanmaz. Bizde yalnız **kimlik**
 * taşınır ve her öğe sırası geldiğinde serviste yeniden çözülür.
 *
 * ## Liste izin vermez (ADR-0007)
 *
 * Ekran `container.content.playlistItems(...)` çağırıyor; kapı **allowlist'te olmayan
 * kanalların videolarını orada süzüyor**. Bu yüzden buraya "kullanılamıyor" diye bir satır
 * hiç ulaşmaz: süzülen öğenin kimliği arayüze gelmiyor. Liste bir düzen, izin değil.
 *
 * ## Oynatma yolu (ADR-0001)
 *
 * Satıra dokunmak `PlaylistQueue` kurar: servise sıralı **video kimlikleri** gider, her öğe
 * oynatılırken `GatedContentSource.streams()` ile yeniden denetlenir. Kanal allowlist'ten
 * çıkarıldıysa öğe oynatılamaz ve **atlanır** (oynatıcı notu görünür).
 *
 * ## Çevrimdışı
 *
 * Liste bir kez yüklendiyse hata onu silmez: satırlar yerinde kalır, üstüne tek satır uyarı
 * düşer. Hiç yüklenemezse tek cümle + "Yeniden dene".
 */
@Composable
internal fun ChannelPlaylistRoute(
    container: AppContainer,
    playlistId: String,
    playlistName: String,
    channelName: String,
    /**
     * Kaydın bildirdiği öğe sayısı (`null` = bilinmiyor). "Liste boş" ile "liste dolu ama
     * **izinli video yok**" ayrımı buna dayanıyor — ikincisi sessiz kalmaz (ticket 36).
     */
    expectedCount: Int? = null,
    onBack: () -> Unit,
    onSelectTab: (EytbTab) -> Unit,
    onPlayQueue: (ids: List<String>, startIndex: Int, title: String) -> Unit,
) {
    var items by remember(playlistId) { mutableStateOf<List<VideoSummary>?>(null) }
    var error by remember(playlistId) { mutableStateOf<String?>(null) }
    var loading by remember(playlistId) { mutableStateOf(false) }
    var attempt by remember(playlistId) { mutableIntStateOf(0) }

    LaunchedEffect(playlistId, attempt) {
        loading = true
        error = null
        val result = withContext(Dispatchers.IO) {
            runCatching { container.content.playlistItems(playlistId) }
        }
        result.fold(
            onSuccess = { loaded ->
                items = loaded
                loading = false
            },
            onFailure = { failure ->
                Log.w(TAG, "liste açılamadı: $playlistId", failure)
                // `items` **silinmiyor**: son bilinen liste + tek satır uyarı.
                error =
                    when (failure) {
                        is ContentDenied -> refusalText(failure.reason, container.window())
                        else -> "Liste yüklenemedi. Bağlantını denetle."
                    }
                loading = false
            },
        )
    }

    /** Kuyruğu **yalnız kimliklerle** başlat; izin kararı serviste, oynatma anında verilir. */
    fun play(from: VideoSummary?) {
        val ids = items.orEmpty().map { it.videoId.value }
        if (ids.isEmpty()) return
        val start = from?.let { video -> ids.indexOf(video.videoId.value) } ?: 0
        onPlayQueue(ids, start.coerceAtLeast(0), playlistName)
    }

    EytbScreenScaffold(
        title = playlistName,
        tab = EytbTab.Channels,
        onSelect = onSelectTab,
        onBack = onBack,
        actions = {
            TextButton(
                onClick = { play(from = null) },
                enabled = !items.isNullOrEmpty(),
            ) {
                Text("Tümünü oynat")
            }
        },
    ) {
        val loaded = items
        when {
            loading && loaded == null -> FlowLoadingIndicator()

            loaded == null && error != null -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                ChannelRequestErrorState(message = error.orEmpty(), onRetry = { attempt++ })
            }

            loaded == null -> FlowLoadingIndicator()

            // İki farklı boşluk (ticket 36): kaynak liste boş, ya da liste dolu ama
            // **hiçbir** öğesi izinli değil (kanal allowlist'ten çıktı — ADR-0007).
            // İkincisi sessiz kalmıyor: tek satır açıklama.
            loaded.isEmpty() ->
                when (savedPlaylistEmptiness(expectedCount, keptCount = 0)) {
                    SavedPlaylistEmptiness.AllFiltered -> FlowEmptyState(
                        title = "Bu listede izinli video yok.",
                        subtitle = "Kanal izinli listede değilse videoları görünmez. " +
                            "Kanal geri eklenince liste kendiliğinden dolar.",
                        action = { OutlinedButton(onClick = { attempt++ }) { Text("Yeniden dene") } },
                    )

                    else -> FlowEmptyState(
                        title = "Bu liste boş",
                        subtitle = "Bu listede gösterilecek video yok.",
                        action = { OutlinedButton(onClick = { attempt++ }) { Text("Yeniden dene") } },
                    )
                }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                item(key = "header") {
                    ChannelPlaylistHeader(
                        name = playlistName,
                        channelName = channelName,
                        videoCount = loaded.size,
                    )
                }

                // Elde liste varken oluşan hata: liste **kaybolmaz**, üstüne tek satır düşer.
                error?.let { message ->
                    item(key = "warning") {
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
                            TextButton(onClick = { attempt++ }) { Text("Yeniden dene") }
                        }
                    }
                }

                items(loaded, key = { it.videoId.value }) { video ->
                    MediaRow(
                        title = video.title,
                        subtitle = subtitleOf(video, container),
                        onClick = { play(from = video) },
                        modifier = animateMediaListItem(),
                        thumbnail = {
                            VideoCardThumbnail(
                                thumbnailUrl = video.thumbnailUrl,
                                durationSeconds = video.durationSeconds,
                                watchProgress = watchProgressOf(video),
                                contentDescription = null,
                            )
                        },
                    )
                }
            }
        }
    }
}

/** Satır künyesi: "kanal · 12:34". Bilinmeyen parça yazılmaz. */
private fun subtitleOf(video: VideoSummary, container: AppContainer): String? =
    listOfNotNull(
        container.channelName(video.channelId),
        formatDuration(video.durationSeconds).takeUnless { it == "--:--" },
    ).joinToString(DOT).ifEmpty { null }

/**
 * Listenin başlığı: ad, kanal ve **gösterilen** video sayısı.
 *
 * Sayı süzgeçten **sonra**: kapının gizlediği öğe sayıya da girmez (ADR-0007 — sessiz
 * gizleme; "12 videodan 3'ü gizlendi" gibi bir cümle yok).
 */
@Composable
private fun ChannelPlaylistHeader(
    name: String,
    channelName: String,
    videoCount: Int,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
        )
        Text(
            text = listOf("$channelName listesi", "$videoCount video").joinToString(DOT),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
