/*
 * Kaynak: Flow (GPL-3.0), ui/screens/playlists/PlaylistDetailDialogs.kt (`AddAll` akışı) ve
 *         ui/components/shared/CollectionTargetRow fikri.
 * eytb'ye uyarlanmıştır: paket, veri modeli (`Playlist`/`AddOutcome`), özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.eytb.gate.VideoSummary
import dev.eytb.lists.AddOutcome
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import dev.eytb.ui.flow.ui.components.shared.FlowBottomSheet
import dev.eytb.ui.flow.ui.components.shared.FlowNavRow
import dev.eytb.ui.flow.ui.components.shared.FlowSheetHeader

/*
 * Özellik çıkarımı (ADR-0005 kural 1) — Flow'un "listeye ekle" yüzeyinden **çıkarılanlar**:
 *
 * - **Hesap/uzak listeler** (`RemotePlaylist*`, "YouTube'daki listelerime ekle", oturum
 *   açma): eytb'de hesap yok. Bu bir güvenlik sınırı da: uzak liste, izin verilmeyen
 *   kanaldan öğe taşıyabilir.
 * - **İçe/dışa aktarma**, "yeni liste oluştur" **ayrı sayfa** olarak: tek diyalog yeter.
 * - **Müzik listesi** dalı ve tür seçimi: tek tür var.
 * - `isDownloaded`/indirme rozetleri, sıralama, arama alanı: kapsam dışı.
 *
 * **Korunanlar**: sayfa başlığı ("Listeye ekle"), mevcut listelerin satır satır gösterimi,
 * **"zaten listede" işareti** (aynı video iki kez eklenmez — `AddOutcome.AlreadyPresent`),
 * ve tek dokunuşla "yeni liste".
 */

/**
 * **Listeye ekle** — oynatıcıdan ve akıştan açılan tek yüzey (ticket 21).
 *
 * ## Politika sınırı
 *
 * Bu yüzey **yalnız yazar**. Oynatma yolu değişmiyor; listeye giren satır adres taşımıyor.
 * Ekleme anında ek savunma `PlaylistRules.add`'ta: kanal **allowlist üyeliğinde değilse**
 * `NotAllowed` döner ve **hiçbir satır yazılmaz** (ADR-0001). Karar `decideChannel` ile
 * değil, üyelikle veriliyor — bütçe dolduğunda listeye ekleme yapılamaz olmasın.
 *
 * ## Aynı video iki kez
 *
 * İki katman: arayüz mevcut listeleri **işaretli** gösteriyor ([AppContainer.playlistsContaining])
 * ve yazma tarafı `(liste, video)` tekliğini hem kuralla hem şemayla uyguluyor. İşaretli
 * satıra dokunmak hiçbir şey yazmaz ("zaten listede" şeridi).
 */
@Composable
internal fun AddToPlaylistSheet(
    container: AppContainer,
    video: VideoSummary,
    onDismiss: () -> Unit,
    onSelectTab: ((EytbTab) -> Unit)? = null,
) {
    AddToPlaylistSheet(
        container = container,
        videoId = video.videoId,
        channelId = video.channelId,
        title = video.title,
        durationSeconds = video.durationSeconds,
        thumbnailUrl = video.thumbnailUrl,
        onDismiss = onDismiss,
        onSelectTab = onSelectTab,
    )
}

/**
 * Oynatıcı için aynı yüzey: orada `VideoSummary` **yok** (ekran yalnız video kimliğini ve
 * başlığı bilir). Kanal kimliği oynatma katmanından, künye olarak geliyor —
 * `PlaybackRuntime.nowPlaying`. Adres değil künye: kapıya yeni yol açılmıyor.
 */
@Composable
internal fun AddToPlaylistSheet(
    container: AppContainer,
    videoId: VideoId,
    channelId: ChannelId,
    title: String,
    durationSeconds: Long,
    thumbnailUrl: String?,
    onDismiss: () -> Unit,
    onSelectTab: ((EytbTab) -> Unit)? = null,
) {
    val revision = container.revision
    val playlists = remember(revision) { container.playlists() }
    val containing = remember(revision, videoId) { container.playlistsContaining(videoId) }

    // Tek satırlık geri bildirim: "zaten listede" / "eklendi". Ayrı bir snackbar katmanı
    // açmıyoruz — bu sayfa zaten kısa ömürlü.
    var notice by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }

    FlowBottomSheet(onDismiss = onDismiss) {
        FlowSheetHeader(
            title = "Listeye ekle",
            subtitle = title,
            onClose = onDismiss,
        )

        notice?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }

        if (playlists.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Henüz listen yok.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { creating = true }) { Text("Liste oluştur") }
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                items(playlists, key = { it.id.value }) { playlist ->
                    val already = playlist.id in containing
                    FlowNavRow(
                        title = playlist.name,
                        supportingText = if (already) "Zaten listede" else null,
                        onClick = {
                            if (already) {
                                notice = "\"${playlist.name}\" listesinde zaten var."
                                return@FlowNavRow
                            }
                            val outcome = container.addToPlaylist(
                                playlistId = playlist.id,
                                videoId = videoId,
                                channelId = channelId,
                                title = title,
                                durationSeconds = durationSeconds,
                                thumbnailUrl = thumbnailUrl,
                            )
                            notice = when (outcome) {
                                is AddOutcome.Added -> "\"${playlist.name}\" listesine eklendi."
                                is AddOutcome.AlreadyPresent -> "\"${playlist.name}\" listesinde zaten var."
                                // İzin verilmeyen kanal: yazılmadı. Cümle ret metniyle aynı
                                // kaynaktan (`DenyTexts`), ikinci bir kelime uydurulmuyor.
                                is AddOutcome.NotAllowed -> refusalText(
                                    dev.eytb.policy.DenyReason.CHANNEL_NOT_ALLOWED,
                                )
                            }
                        },
                        showChevron = false,
                        trailingContent = {
                            Text(
                                text = if (already) "✓" else "+",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (already) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                        },
                    )
                }
                item(key = "new") {
                    FlowNavRow(
                        title = "Yeni liste",
                        onClick = { creating = true },
                        showChevron = false,
                        trailingContent = { Text("+", style = MaterialTheme.typography.titleMedium) },
                    )
                }
            }
        }

        // Yeni liste: bu sayfada, ayrı sayfa açmadan (Flow'da `AddAll` akışı da böyle).
        if (creating) {
            PlaylistNameDialog(
                title = "Yeni liste",
                confirmLabel = "Oluştur ve ekle",
                initial = "",
                onDismiss = { creating = false },
                onConfirm = { name ->
                    val created = container.createPlaylist(name) ?: return@PlaylistNameDialog
                    val outcome = container.addToPlaylist(
                        playlistId = created.id,
                        videoId = videoId,
                        channelId = channelId,
                        title = title,
                        durationSeconds = durationSeconds,
                        thumbnailUrl = thumbnailUrl,
                    )
                    creating = false
                    notice = when (outcome) {
                        is AddOutcome.Added -> "\"${created.name}\" listesine eklendi."
                        is AddOutcome.AlreadyPresent -> "\"${created.name}\" listesinde zaten var."
                        is AddOutcome.NotAllowed ->
                            refusalText(dev.eytb.policy.DenyReason.CHANNEL_NOT_ALLOWED)
                    }
                },
            )
        }

        if (onSelectTab != null) {
            TextButton(
                onClick = {
                    onDismiss()
                    onSelectTab(EytbTab.Lists)
                },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            ) { Text("Listeleri aç") }
        }
    }
}
