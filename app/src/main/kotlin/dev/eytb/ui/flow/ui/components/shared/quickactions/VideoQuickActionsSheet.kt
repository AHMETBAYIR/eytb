/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/quickactions/VideoQuickActionsSheet.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared.quickactions

import android.content.ClipData
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import dev.eytb.DownloadStatus
import dev.eytb.gate.VideoSummary
import dev.eytb.ui.flow.ui.components.shared.FlowGlyphs
import dev.eytb.ui.flow.ui.components.shared.FlowNavRow
import dev.eytb.ui.flow.ui.components.shared.card.VideoCardThumbnail
import kotlinx.coroutines.launch

/*
 * Özellik çıkarımı (ADR-0005 §1, ticket 31 §A). Flow'un menüsünde olup **bizde olmayan**
 * her şey çıktı — ve her biri bir özellik eksikliğinden, ölçülmüş:
 *
 * | Çıkarılan | Neden |
 * |---|---|
 * | "YouTube'da aç" | **kapıyı atlar** (ADR-0001): harici istemci allowlist'i bilmez |
 * | paylaş | paketten çıkış yolu; aynı gerekçe (dış uygulama videoyu açar) |
 * | beğen / beğenmeme / ilgilenmiyorum | öneri algoritması bizde yok; izlenecek liste allowlist |
 * | kanalı engelle | kanal yönetimi **allowlist** + PIN ile (ebeveyn modu) |
 * | oynatma listesine ekle, sıradaki, kuyruk | ticket 21 gelmedi |
 * | uyku zamanlayıcı | oynatıcı sayfasında ayrı iş (ticket 30 kapsamı) |
 * | ayrıntılar / AI raporu / işbirlikçiler | künye sayfası ve AI raporu yok |
 * | DeArrow başlığı, canlı/yaklaşan rozetleri | DeArrow dış servisi yok |
 * | **geçmişten kaldır** | geçmiş silme **yalnız ebeveynin** işi (ticket 20): çocuğun gördüğü bir menüde o satır olamaz |
 *
 * Kalanlar ve bağlandıkları yer:
 * - **İndir** → [VideoQuickActionsState.requestDownload] → kabuk `MediaDownloadPrompt`'ı
 *   açar (Flow'da da menü kapanır, indirme diyaloğu ayrı açılır).
 * - **Kanala git** → çağıranın verdiği hedef (`onOpenChannel`).
 * - **Bağlantıyı kopyala** → yalnızca pano; hiçbir şey açmaz (kapı yüzeyi büyümez).
 */

/**
 * A video's long-press menu. Long-press is the only way in: eytb'de kart üzerinde ⋮ düğmesi
 * yok — menü dokunma hedefini büyütmeden, kartın kendisinden açılıyor (ticket 31).
 *
 * @param video menünün konusu. `title`, `thumbnailUrl` ve `durationSeconds` kartta görünenin
 *   **aynısı**: menüde başka bir başlık görmek, iki farklı video gibi okunur.
 * @param channelName kanal adı; `null` ise alt satır gizlenir (kanal bilinmiyor).
 * @param onOpenChannel `null` = "Kanala git" satırı **çizilmez**. Flow'da `showChannel`
 *   parametresi aynı işi yapıyor: kanal sayfasının kendi menüsünde o satır anlamsız.
 * @param state [VideoQuickActionsState] — eylemler ve indirme durumu.
 * @param onDismiss menüyü kapatır; indirme isteği bunu **kendisi** çağırmaz, kabuk
 *   (`QuickActionsHost`) menüyü kapatıp popup'ı açar.
 */
@Composable
fun VideoQuickActionsBottomSheet(
    video: VideoSummary,
    channelName: String?,
    state: VideoQuickActionsState,
    onDismiss: () -> Unit,
    onOpenChannel: (() -> Unit)? = null,
) {
    val status by
        produceState<DownloadStatus?>(null, video.videoId) {
            value = runCatching { state.statusOf(video.videoId) }.getOrDefault(DownloadStatus.NONE)
        }
    val isDownloaded = status == DownloadStatus.READY
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    QuickActionsSheet(onDismiss = onDismiss) { close ->
        QuickActionsHeader(
            title = video.title,
            subtitle = channelName,
        ) {
            VideoCardThumbnail(
                thumbnailUrl = video.thumbnailUrl,
                durationSeconds = video.durationSeconds,
                watchProgress = null,
                contentDescription = null,
                width = QuickActionsDefaults.VideoArtworkWidth,
            )
        }

        VideoPrimaryActions(
            isDownloaded = isDownloaded,
            // **Canlı yayında indirme eylemi yok** (ticket 37). Düğmeyi sunup hata vermek
            // yasak: canlı yayın numaralı parçalardan oluşuyor, indirme hattı `Range` ile tek
            // dosya indiriyor ve `DownloadSpec.from` bunu reddediyor. Satırı **hiç**
            // çizmiyoruz — `null` = olmayan düğmenin eylemi de yok.
            onDownload =
                if (video.isLive) {
                    null
                } else {
                    {
                        if (!isDownloaded) {
                            state.requestDownload(video)
                            close()
                        }
                    }
                },
            onOpenChannel =
                onOpenChannel?.let {
                    {
                        close()
                        it()
                    }
                },
        )

        QuickActionsGroup(
            title = "Seçenekler",
            rows =
                listOf(
                    actionRow(
                        key = "copy_link",
                        icon = FlowGlyphs.ContentCopy,
                        title = "Bağlantıyı kopyala",
                    ) {
                        // Yalnızca pano: hiçbir şey açmaz, kapıya yeni bir yol eklemez.
                        scope.launch {
                            clipboard.setClipEntry(
                                ClipEntry(ClipData.newPlainText(video.title, youtubeWatchUrl(video.videoId.value))),
                            )
                            state.announceLinkCopied()
                            close()
                        }
                    },
                ),
        )
    }
}

/**
 * The item's most common actions. Flow's group is save / watch later / download — three toggles
 * or sheets; eytb'de kalanlar: indir ve kanala git (Flow'da kanal ayrı bir grupta; tek satırlık
 * bir grup yerine birincil eylem sayıldı). "İndirildi" durumu **anahtar** olarak gösterilir
 * (Flow'da olduğu gibi) ama dokunuş yeni bir indirme **başlatmaz** — ticket 27: aynı video iki
 * kez indirilmez. Bağlantı kopyalama Flow'da olduğu gibi "Seçenekler" grubunda.
 */
@Composable
private fun VideoPrimaryActions(
    isDownloaded: Boolean,
    /**
     * `null` = **indirme sunulmuyor** (canlı yayın, ticket 37). Düğme çizilmiyor; "sunup
     * hata vermek" yasak olduğu için pasif/devre dışı bir düğme de doğru cevap değil.
     */
    onDownload: (() -> Unit)?,
    onOpenChannel: (() -> Unit)?,
) {
    QuickActionsPrimaryGroup(
        listOfNotNull(
            onDownload?.let { download ->
                QuickPrimaryAction(
                    icon = FlowGlyphs.Download,
                    checkedIcon = FlowGlyphs.DownloadDone,
                    label = if (isDownloaded) "İndirildi" else "İndir",
                    checked = isDownloaded,
                    onClick = download,
                )
            },
            onOpenChannel?.let { open ->
                QuickPrimaryAction(
                    icon = FlowGlyphs.Person,
                    label = "Kanala git",
                    onClick = open,
                )
            },
        ),
    )
}

/** A row that runs an action and closes the menu, so it carries no chevron. */
internal fun actionRow(
    key: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    supporting: String? = null,
    destructive: Boolean = false,
    onClick: () -> Unit,
): QuickActionRow =
    QuickActionRow(key) { shape ->
        FlowNavRow(
            title = title,
            supportingText = supporting,
            leadingIcon = icon,
            onClick = onClick,
            showChevron = false,
            destructive = destructive,
            shape = shape,
        )
    }
