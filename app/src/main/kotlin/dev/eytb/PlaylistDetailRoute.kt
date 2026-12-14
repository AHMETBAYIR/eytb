/*
 * Kaynak: Flow (GPL-3.0), ui/screens/playlists/PlaylistDetailList.kt (liste + satır ritmi) ve
 *         ui/screens/playlists/PlaylistDetailScreen.kt (sayfa iskeleti)
 * eytb'ye uyarlanmıştır: paket, veri modeli (`PlaylistItem`/`VisibleItems`), özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.eytb.lists.PlaylistId
import dev.eytb.lists.PlaylistItem
import dev.eytb.policy.VideoId
import dev.eytb.ui.flow.ui.components.shared.FlowEmptyState
import dev.eytb.ui.flow.ui.components.shared.FlowGlyphs
import dev.eytb.ui.flow.ui.components.shared.MediaRow
import dev.eytb.ui.flow.ui.components.shared.animateMediaListItem
import dev.eytb.ui.flow.ui.components.shared.card.VideoCardThumbnail
import dev.eytb.ui.flow.ui.screens.playlists.PlaylistDetailHeader
import kotlinx.coroutines.launch

/*
 * Özellik çıkarımı (ADR-0005 kural 1) — Flow'un detay ekranından **çıkarılanlar**:
 *
 * - `onPlayPlaylist(videos, …)` + `QueuePageSource`: listeyi `MediaItem` listesine çevirip
 *   oynatıcıya veriyor — **kapıyı atlayan bir yol**. Kopyalanmadı (ADR-0001; ADR-0005
 *   "kapıyı atlayan doğrudan oynatma yolları — kopyalanmaz"). Yerine yalnız **kimlik**
 *   taşıyan plan geldi ([dev.eytb.lists.PlaylistQueuePlan]) ve her kimlik oynatma anında
 *   kapıdan geçiyor.
 * - Çoklu seçim (`RemoveSelected`, `isSelectionMode`, uzun basma), sıralama çipi, arama,
 *   indirme, kapak seçimi, birleştirme, uzak liste eşitleme (`RemotePlaylist*`), beğeni,
 *   `enrichFromApi`: v1 kapsamı dışı ya da sosyal.
 * - `PlaylistVideoSwipe`: kaydırarak silme. Satırda **görünür** çöp düğmesi var: 6 yaşındaki
 *   bir çocuk kaydırmayı keşfetmez, ve gizli el hareketi "sildim mi" belirsizliği yaratır.
 *
 * **Korunanlar**: başlık bloğu (kapak + ad + sayaç + birincil eylem), satır ritmi
 * (`MediaRow`), boş durum, öğe başına yukarı/aşağı sıralama.
 */

/**
 * **Liste detayı** — bir listenin videoları, sıralaması ve "Tümünü oynat".
 *
 * ## Oynatma yolu (ADR-0001)
 *
 * Satıra dokunmak ya da "Tümünü oynat" **kuyruk** kurar: servise giden şey sıralı **video
 * kimlikleri**dir, izin listesi değil. Her öğe sırası geldiğinde `ContentSource.streams()`
 * ile yeniden çözülür, yani kanal bu arada allowlist'ten çıkarıldıysa o öğe oynatılamaz ve
 * **atlanır** (sessizce değil: oynatıcıda "2. video atlandı" notu görünür).
 *
 * Liste "önceden onaylanmış" **değil**: satırda adres yok, yalnız kimlik ve künye var.
 */
@Composable
internal fun PlaylistDetailRoute(
    container: AppContainer,
    playlistId: PlaylistId,
    fallbackTitle: String,
    onBack: () -> Unit,
    onSelectTab: (EytbTab) -> Unit,
    onPlayQueue: (ids: List<String>, startIndex: Int, title: String) -> Unit,
    /**
     * eytb uyarlaması (ticket 58): gövde **bir panonun sağ yarısında** çiziliyor.
     *
     * O zaman kendi çerçevesini (ray + üst çubuk + geri) çizmiyor; çerçeveyi barındıran
     * ekran (`PlaylistsTab`, çift panel) sağlıyor. Adlandır/sil eylemleri soldaki satır
     * menüsünde duruyor — aynı diyaloglar, iki yerde iki düğme değil.
     */
    embedded: Boolean = false,
) {
    val revision = container.revision
    // Anahtar `playlistId`'yi de taşıyor. İki panelde (ticket 58, ≥840 dp) bu composable
    // yerinden kalkmadan A'dan B'ye geçilir; yalnız `revision` anahtarlıysa B seçiliyken
    // A'nın satırları ekranda kalır, `remove`/`move` ise B'ye işler (yanlış listeden silme).
    val playlist = remember(playlistId, revision) { container.playlist(playlistId) }
    val items = remember(playlistId, revision) { container.playlistItems(playlistId) }

    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    // **Geri al** (denetim `library.md` #5): listeden çıkarma, Geçmiş'teki aynı eylem gibi
    // geri alınabilir. Yanlış dokunuş çocuğun listesini kalıcı olarak bozmamalı.
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    /**
     * Çıkar, sonra **geri alınabilir** bildirim. Satır gerçekten silinmiş sayılır: geri alma
     * onu **eski yerine** koyar ([AppContainer.restorePlaylistItem]), sona eklemez.
     * Geri alma *içerik izni* değildir: satır yalnız kimlik + künye taşır, oynatma yine
     * `Screen.Player` üzerinden kapıdan geçer (ADR-0001).
     */
    fun remove(item: PlaylistItem) {
        val removed = container.removeFromPlaylist(playlistId, item.videoId) ?: return
        scope.launch {
            val result = snackbar.showSnackbar(
                message = "\"${removed.title}\" listeden çıkarıldı",
                actionLabel = "Geri al",
            )
            if (result == SnackbarResult.ActionPerformed) {
                container.restorePlaylistItem(playlistId, removed)
            }
        }
    }

    // Liste silinmişse (başka bir yerde silindi) ekran boş bir kabuk göstermesin: geri dön.
    if (playlist == null) {
        val gone: @Composable () -> Unit = {
            FlowEmptyState(
                title = "Bu liste artık yok",
                subtitle = "Silinmiş olabilir.",
                action = { OutlinedButton(onClick = onBack) { Text("Geri dön") } },
            )
        }
        if (embedded) {
            gone()
        } else {
            EytbScreenScaffold(
                title = fallbackTitle,
                tab = EytbTab.Lists,
                onSelect = onSelectTab,
                onBack = onBack,
            ) { gone() }
        }
        return
    }

    /** Kuyruğu **yalnız kimliklerle** başlat — plan `:lists`'te, karar serviste. */
    fun play(from: VideoId?) {
        val plan = container.playlistQueue(playlistId, from)
        if (!plan.canStart) return
        onPlayQueue(plan.ids.map { it.value }, plan.startIndex, playlist.name)
    }

    val body: @Composable () -> Unit = {
        // Snackbar içerik `Box`'ında, alt hizalı (HistoryTab ile aynı ritim): alt çubuğun
        // üstünde duruyor, listeyi kaydırmıyor.
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                item(key = "header") {
                    PlaylistDetailHeader(
                        name = playlist.name,
                        visibleCount = items.visible.size,
                        hiddenCount = items.hiddenCount,
                        coverUrl = items.visible.firstOrNull()?.thumbnailUrl,
                        onPlayAll = if (items.visible.isEmpty()) null else ({ play(from = null) }),
                    )
                }

                if (items.visible.isEmpty()) {
                    item(key = "empty") {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            FlowEmptyState(
                                title = if (items.isFullyHidden) "Hiçbiri şu an izinli değil" else "Liste boş",
                                subtitle =
                                    if (items.isFullyHidden) {
                                        "Bu listedeki videoların kanalları izinli listede değil. Kanal " +
                                            "geri eklenirse videolar burada yeniden görünür."
                                    } else {
                                        "Bir videoyu oynatırken ya da akışta \"listeye ekle\" ile " +
                                            "buraya video ekleyebilirsin."
                                    },
                            )
                        }
                    }
                }

                items(items.visible, key = { it.videoId.value }) { item ->
                    val index = items.visible.indexOf(item)
                    PlaylistVideoRow(
                        item = item,
                        channelName = container.channelName(item.channelId),
                        hasProgress = watchProgressOf(item.videoId, item.durationSeconds),
                        // Animasyon `LazyItemScope`'a bağlı: burada hesaplanıp satıra veriliyor.
                        modifier = animateMediaListItem(),
                        onOpen = { play(from = item.videoId) },
                        onRemove = { remove(item) },
                        onMoveUp = if (index > 0) ({ container.movePlaylistItem(playlistId, item.videoId, -1) }) else null,
                        onMoveDown =
                            if (index < items.visible.lastIndex) {
                                ({ container.movePlaylistItem(playlistId, item.videoId, +1) })
                            } else {
                                null
                            },
                    )
                }
            }

            SnackbarHost(
                hostState = snackbar,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    if (embedded) {
        body()
    } else {
        EytbScreenScaffold(
            title = playlist.name,
            tab = EytbTab.Lists,
            onSelect = onSelectTab,
            onBack = onBack,
            // Satır listesi: geniş ekranda ölçüsüz kalmasın (ticket 58).
            readingMeasure = true,
            actions = {
                TextButton(onClick = { renaming = true }) { Text("Adlandır") }
                IconButton(onClick = { deleting = true }) {
                    Icon(imageVector = FlowGlyphs.Close, contentDescription = "Listeyi sil")
                }
            },
        ) { body() }
    }

    if (renaming) {
        PlaylistNameDialog(
            title = "Listeyi adlandır",
            confirmLabel = "Kaydet",
            initial = playlist.name,
            onDismiss = { renaming = false },
            onConfirm = { name ->
                container.renamePlaylist(playlistId, name)
                renaming = false
            },
        )
    }

    if (deleting) {
        DeletePlaylistDialog(
            name = playlist.name,
            itemCount = items.total,
            onDismiss = { deleting = false },
            onConfirm = {
                deleting = false
                container.deletePlaylist(playlistId)
                onBack()
            },
        )
    }
}

/**
 * Listedeki bir video satırı.
 *
 * Flow'un `PlaylistVideoRow`'u sıfırdan kopyalanmadı: yapısı çoklu seçim, indirme durumu ve
 * "sıradaki" işaretine bağlı. Sunumsal parçalar bizde zaten var (`MediaRow` +
 * `VideoCardThumbnail`), yani ADR-0005'in "sunumsal parçalar alınır" kuralı korunuyor —
 * satır, mevcut kopyaların birleşimi.
 *
 * `hasProgress`: kaldığı yerden devam eden satır, ilerleme bandını gösteriyor (tek kural:
 * `watchProgressOf`, feed ve geçmiş ile aynı).
 */
@Composable
private fun PlaylistVideoRow(
    item: PlaylistItem,
    channelName: String?,
    hasProgress: Float?,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val subtitle = listOfNotNull(
        channelName,
        formatDuration(item.durationSeconds).takeUnless { it == "--:--" },
    ).joinToString(DOT)

    MediaRow(
        title = item.title,
        subtitle = subtitle,
        onClick = onOpen,
        modifier =
            modifier.semantics {
                customActions =
                    buildList {
                        if (onMoveUp != null) {
                            add(CustomAccessibilityAction("Yukarı taşı") { onMoveUp(); true })
                        }
                        if (onMoveDown != null) {
                            add(CustomAccessibilityAction("Aşağı taşı") { onMoveDown(); true })
                        }
                        add(CustomAccessibilityAction("Listeden çıkar") { onRemove(); true })
                    }
            },
        thumbnail = {
            VideoCardThumbnail(
                thumbnailUrl = item.thumbnailUrl,
                durationSeconds = item.durationSeconds,
                watchProgress = hasProgress,
                width = 112.dp,
            )
        },
        trailing = {
            RowActions(
                onMoveUp = onMoveUp,
                onMoveDown = onMoveDown,
                onRemove = onRemove,
            )
        },
    )
}

/** Satır aksiyonları: iki sıralama oku + listeden çıkar. Dokunma hedefi 48 dp. */
@Composable
private fun RowScope.RowActions(
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onRemove: () -> Unit,
) {
    IconButton(onClick = { onMoveUp?.invoke() }) {
        Icon(imageVector = FlowGlyphs.ArrowUp, contentDescription = "Yukarı taşı")
    }
    IconButton(onClick = { onMoveDown?.invoke() }) {
        Icon(imageVector = FlowGlyphs.ArrowDown, contentDescription = "Aşağı taşı")
    }
    IconButton(onClick = onRemove, modifier = Modifier.width(40.dp)) {
        Icon(imageVector = FlowGlyphs.Close, contentDescription = "Listeden çıkar")
    }
}
