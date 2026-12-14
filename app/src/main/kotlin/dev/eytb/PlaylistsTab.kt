/*
 * Kaynak: Flow (GPL-3.0), ui/screens/playlists/PlaylistsReorderList.kt (44-100 sıralama akışı +
 *         erişilebilirlik) ve ui/screens/playlists/PlaylistDetailDialogs.kt (1-174 adlandır/sil).
 * eytb'ye uyarlanmıştır: paket, veri modeli (`Playlist`), özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.eytb.lists.Playlist
import dev.eytb.lists.PlaylistId
import dev.eytb.lists.SavedChannelPlaylist
import dev.eytb.ui.flow.ui.components.shared.FlowEmptyState
import dev.eytb.ui.flow.ui.components.shared.FlowGlyphs
import dev.eytb.ui.flow.ui.components.shared.FlowReorderButtons
import dev.eytb.ui.flow.ui.components.shared.animateMediaListItem
import dev.eytb.ui.flow.ui.screens.playlists.PlaylistCompactRow

/*
 * Özellik çıkarımı (ADR-0005 kural 1) — Flow'un liste sekmesinden **çıkarılanlar**:
 *
 * - `PlaylistsGrid.kt` / ızgara: eytb'de tek sütun (5–10 satırlık bir liste için ızgara,
 *   bilgiyi seyreltir).
 * - `PlaylistCreationFab.kt` (FAB + tür seçim menüsü: "müzik listesi" / "video listesi" /
 *   "YouTube listesi"): tek tür var, hesap yok. Yeni liste üst barda tek düğme.
 * - `PlaylistsViewModel` / Hilt / `PlaylistListOrder` (ad/tarih sıralaması) / filtre çipleri:
 *   v1'de tek sıra — elle (ticket: "sıralama (yukarı-aşağı)").
 * - İçe/dışa aktarma (`PlaylistTransfer`, `PlaylistFile`): kapsam dışı **ve** riskli —
 *   izin verilmeyen kanaldan öğe getirebilir (brief §2).
 * - Sürükleme (`sh.calvin.reorderable`): yeni bağımlılık + doğrulanmamış lisans.
 *
 * **Korunanlar**: yukarı/aşağı sıralama akışı ve erişilebilirlik
 * (`CustomAccessibilityAction` "Yukarı taşı"/"Aşağı taşı"), satır ritmi, boş durum,
 * adlandır/sil diyalogları — silme onayı ADR-0006 üslubunda **sayıyla**.
 */

/**
 * **Listeler sekmesi** — çocuğun kendi oynatma listeleri, tamamen cihazda.
 *
 * ## Politika sınırı (ADR-0001)
 *
 * Bu ekran **yeni bir içerik yolu açmıyor**: satıra dokunmak liste detayına gidiyor, video
 * oynatmak yine `Screen.Player` → kapı. Burada video oynatılmıyor, yalnız liste yönetiliyor.
 *
 * ## Görünürlük
 *
 * Sayılar **görünen** öğelerden geliyor (`AppContainer.playlistItems` → allowlist üyeliği):
 * kanal allowlist'ten çıkarılınca "12 video" → "9 video" olur. Öğeler silinmez.
 */
@Composable
internal fun PlaylistsTab(
    container: AppContainer,
    onOpenPlaylist: (PlaylistId, String) -> Unit,
    onOpenChannelPlaylist: (SavedChannelPlaylist) -> Unit,
    onSelectTab: (EytbTab) -> Unit,
    /** Kaydırma çıpası — çift panelde (ticket 58) üstte tutuluyor: panel açılıp kapanınca korunur. */
    listState: LazyListState = rememberLazyListState(),
    /** Çift panelde sağ panelin başlığı; `null` = tek panel (bugünkü düzen). */
    detailTitle: String? = null,
    /** Çift panelde geri: sağ paneldeki listeyi kapatır, sol listeyi bırakır. */
    onBack: () -> Unit = {},
    /** Çift panelde sağ panel — `null` ise ekran bugünkü gibi tek panel çiziliyor. */
    detail: (@Composable () -> Unit)? = null,
) {
    val revision = container.revision
    // Sürüme bağlı: oluşturma/silme/taşıma ve kanal çıkarma aynı karede görünmeli.
    val playlists = remember(revision) { container.playlists() }
    // **Kanaldan kaydedilenler** (ticket 36): ayrı tablo, ayrı bölüm. Yerel listeyle
    // karışmıyor: biri çocuğun kurduğu liste, öteki kaynaktan bir görünüm — adı
    // değişmez, öğeleri düzenlenmez, yalnız kaydı kaldırılır.
    val savedChannelPlaylists = remember(revision) { container.savedChannelPlaylists() }
    val rows = remember(revision) {
        playlists.map { playlist ->
            val items = container.playlistItems(playlist.id)
            PlaylistRowData(
                playlist = playlist,
                visibleCount = items.visible.size,
                coverUrl = items.visible.firstOrNull()?.thumbnailUrl,
            )
        }
    }

    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Playlist?>(null) }
    var deleting by remember { mutableStateOf<Playlist?>(null) }

    EytbScreenScaffold(
        title = detailTitle ?: "Listeler",
        tab = EytbTab.Lists,
        onSelect = onSelectTab,
        onBack = detailTitle?.let { onBack },
        // Satır listesi: geniş ekranda ölçüsüz kalmasın (ticket 58). Çift panelde ölçüyü
        // panonun kendisi uyguluyor, burada bütün çerçeveye uygulanmaz.
        readingMeasure = detail == null,
        secondPane = detail,
        paneStartWidth = PlaylistListPaneWidth,
        actions = {
            TextButton(onClick = { creating = true }) { Text("Yeni liste") }
        },
    ) {
        if (rows.isEmpty() && savedChannelPlaylists.isEmpty()) {
            FlowEmptyState(
                title = "Henüz listen yok",
                subtitle = "Kendi listelerini kurup videoları biriktirebilirsin. Listeler " +
                    "cihazda kalır, hiçbir yere gönderilmez.",
                action = {
                    OutlinedButton(onClick = { creating = true }) { Text("Liste oluştur") }
                },
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                if (savedChannelPlaylists.isNotEmpty()) {
                    item(key = "saved-header") { PlaylistsSectionLabel("Kanaldan kaydedilenler") }
                    items(savedChannelPlaylists, key = { "saved:${it.playlistId}" }) { saved ->
                        SavedChannelPlaylistRow(
                            saved = saved,
                            onClick = { onOpenChannelPlaylist(saved) },
                            onRemove = { container.removeSavedChannelPlaylist(saved.playlistId) },
                            modifier = animateMediaListItem(),
                        )
                    }
                }

                if (rows.isNotEmpty()) {
                    // Yerel listeler başlığı yalnız iki bölüm varken: tek bölümlü ekranda
                    // başlık gürültü olurdu (feed'in "grubu olmayan listeye başlık yazılmaz"
                    // kuralının aynısı).
                    if (savedChannelPlaylists.isNotEmpty()) {
                        item(key = "local-header") { PlaylistsSectionLabel("Listelerim") }
                    }
                }

                itemsIndexed(rows, key = { _, row -> row.playlist.id.value }) { index, row ->
                    val playlist = row.playlist
                    PlaylistCompactRow(
                        playlist = playlist,
                        videoCount = row.visibleCount,
                        coverUrl = row.coverUrl,
                        onClick = { onOpenPlaylist(playlist.id, playlist.name) },
                        modifier =
                            animateMediaListItem().semantics {
                                // TalkBack sürüklemeyi de, oku da kullanamaz: taşıma bir
                                // erişilebilirlik eylemi olarak da var (Flow'daki aynı çözüm).
                                customActions =
                                    buildList {
                                        if (index > 0) {
                                            add(
                                                CustomAccessibilityAction("Yukarı taşı") {
                                                    container.movePlaylist(playlist.id, -1)
                                                    true
                                                },
                                            )
                                        }
                                        if (index < rows.lastIndex) {
                                            add(
                                                CustomAccessibilityAction("Aşağı taşı") {
                                                    container.movePlaylist(playlist.id, +1)
                                                    true
                                                },
                                            )
                                        }
                                    }
                            },
                        trailing = {
                            FlowReorderButtons(
                                onMoveUp = if (index > 0) ({ container.movePlaylist(playlist.id, -1) }) else null,
                                onMoveDown = if (index < rows.lastIndex) ({ container.movePlaylist(playlist.id, +1) }) else null,
                            )
                            PlaylistRowMenu(
                                onRename = { renaming = playlist },
                                onDelete = { deleting = playlist },
                            )
                        },
                    )
                }
            }
        }
    }

    if (creating) {
        PlaylistNameDialog(
            title = "Yeni liste",
            confirmLabel = "Oluştur",
            initial = "",
            onDismiss = { creating = false },
            onConfirm = { name ->
                container.createPlaylist(name)
                creating = false
            },
        )
    }

    renaming?.let { playlist ->
        PlaylistNameDialog(
            title = "Listeyi adlandır",
            confirmLabel = "Kaydet",
            initial = playlist.name,
            onDismiss = { renaming = null },
            onConfirm = { name ->
                container.renamePlaylist(playlist.id, name)
                renaming = null
            },
        )
    }

    deleting?.let { playlist ->
        DeletePlaylistDialog(
            name = playlist.name,
            itemCount = container.playlistItems(playlist.id).total,
            onDismiss = { deleting = null },
            onConfirm = {
                container.deletePlaylist(playlist.id)
                deleting = null
            },
        )
    }
}

/** Bir satırın çizim için gereken üç alanı — DB'ye her karede gitmemek için bir kez okunur. */
private data class PlaylistRowData(
    val playlist: Playlist,
    val visibleCount: Int,
    val coverUrl: String?,
)

/**
 * Satır menüsü — Flow'un `PlaylistActionsMenu`'sinden **yalnız iki eylem** kaldı:
 * adlandır ve sil. (İndir, paylaş, kapak, birleştir, dışa aktar çıkarıldı.)
 */
@Composable
private fun PlaylistRowMenu(
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = FlowGlyphs.MoreVert,
                contentDescription = "Liste seçenekleri",
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("Adlandır") }, onClick = { expanded = false; onRename() })
            DropdownMenuItem(text = { Text("Sil") }, onClick = { expanded = false; onDelete() })
        }
    }
}

/** Ad diyaloğu — Flow'un `CollectionEditDialog`'undan ad alanı tek başına kaldı. */
@Composable
internal fun PlaylistNameDialog(
    title: String,
    confirmLabel: String,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                label = { Text("Liste adı") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value) }, enabled = value.isNotBlank()) {
                Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

/**
 * Silme onayı — ADR-0006 üslubu: **sayıyla**. "12 video silinecek" demek, "silinsin mi"
 * demekten farklı: ebeveynin değil çocuğun kendi emeği, ve geri alma yok.
 */
@Composable
internal fun DeletePlaylistDialog(
    name: String,
    itemCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Listeyi sil") },
        text = {
            Text(
                if (itemCount == 0) {
                    "\"$name\" silinecek. İçinde video yok."
                } else {
                    "\"$name\" ve içindeki $itemCount video silinecek. Bu geri alınamaz; " +
                        "videolar YouTube'da kalır, yalnız bu liste kaybolur."
                },
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Sil") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

/** Liste sekmesinin bölüm başlığı — `titleSmall` `onSurfaceVariant`, 16/12 dp. */
@Composable
private fun PlaylistsSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

/**
 * **Kanaldan kaydedilen** liste satırı (ticket 36 ek kapsam).
 *
 * Künye **kaynak kanalı** yazıyor (`"Seri: …" · Kurzgesagt`): kayıtlı liste yerel bir
 * listeyle karışmasın ve çocuk nereden geldiğini görsün. Sağdaki dolu yer imi kaydı
 * kaldırıyor — kanal sayfasındaki aynı ikonun karşılığı (tek kavram, iki yer).
 *
 * Satıra dokunmak listeyi **kapıdan** açıyor (`Screen.ChannelPlaylist`); kayıt bir izin
 * değil, sadece bir yer imi (ADR-0007).
 */
@Composable
private fun SavedChannelPlaylistRow(
    saved: SavedChannelPlaylist,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = saved.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOfNotNull(saved.channelName, saved.videoCount?.let { "$it video" })
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = FlowGlyphs.BookmarkFilled,
                contentDescription = "Kitaplıktan kaldır",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}
