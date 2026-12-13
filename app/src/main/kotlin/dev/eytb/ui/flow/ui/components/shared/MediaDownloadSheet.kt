/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/MediaDownloadSheet.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.eytb.DownloadStatus
import dev.eytb.download.DownloadSpec
import dev.eytb.gate.VideoSummary
import dev.eytb.ui.flow.ui.components.shared.card.VideoCardThumbnail
import dev.eytb.ui.flow.ui.components.shared.quickactions.QuickActionsDefaults
import dev.eytb.ui.flow.ui.components.shared.quickactions.QuickActionsHeader

/*
 * Özellik çıkarımı (ADR-0005 §1, ticket 31 §B) — Flow'un "Classic" indirme menüsünde olup
 * bizde **karşılığı olmayan** her şey:
 *
 * | Çıkarılan | Neden |
 * |---|---|
 * | çözünürlük ızgarası (4K…144p) | kapı videoyu **tek** parça olarak veriyor (720p tavanı, `TrackSelector`) — `DownloadSheetChoices.kt` başlığı |
 * | kodek / HDR seçimi | aynı: tek itag geliyor |
 * | ses parçası + "tüm diller" + dublaj | ses parçası tek (`pickAudioIndex`: AAC, en yüksek bit hızı) |
 * | altyazı seçimi | indirilen videoda altyazı **yok** (ticket 27 kabul kriteri) |
 * | "ses olarak indir" (audio-only) | müzik modu yok; tüm ürün video |
 * | SABR yedeği, `replacesDownload` uyarısı | SABR yolu yok; aynı video iki kez indirilmiyor (satır "İndirildi" olur) |
 * | kayıt klasörü + boş alan satırı | kök sabit (`:download/AndroidDownloads`); seçilecek klasör yok |
 * | kuyruk/servis ayarları, thread sayacı | hat tek iş parçacığı, tek istek (`DownloadService`) |
 *
 * Kalanlar Flow'un yerleşimiyle aynı: başlıkta video kartı (thumbnail + başlık + kanal),
 * turuncu bölüm etiketi, `#303030` kutu içinde **tek** kalite seçeneği (tahmini boyutla) ve
 * altta tek tam genişlik düğme.
 */

/**
 * The download popup: what will be written, how big it is, and one button.
 *
 * @param plan **kapıdan geçmiş** çift (`DownloadRuntime.plan` → `GatedContentSource.streams`).
 *   Kanal allowlist'ten çıkarıldıysa bu noktaya hiç gelinmez; `MediaDownloadPrompt` ret
 *   metnini gösterir.
 * @param status diskteki hâl: `READY` ise düğme "İndirildi" olur ve pasifleşir.
 */
@Composable
fun MediaDownloadSheet(
    video: VideoSummary,
    channelName: String?,
    plan: DownloadSpec,
    status: DownloadStatus,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
) {
    val context = LocalContext.current
    val quality = DownloadSheetChoices.quality(plan)
    val sizeLabel = approxDownloadSizeLabel(quality.estimatedBytes)
    val detail = listOfNotNull(sizeLabel, "MP4").joinToString(" · ")
    val downloaded = status == DownloadStatus.READY

    DownloadSheetFrame(
        title = "İndir",
        onDismiss = onDismiss,
        footer = { close ->
            DownloadSheetButton(
                label =
                    when {
                        downloaded -> "İndirildi"
                        status == DownloadStatus.FAILED -> "Yeniden dene · ${quality.label}"
                        else -> listOfNotNull("İndir", quality.label, sizeLabel).joinToString(" · ")
                    },
                enabled = !downloaded,
                onClick = {
                    if (!downloaded) {
                        onDownload()
                        close()
                    }
                },
            )
        },
    ) {
        DownloadSheetHeader(
            video = video,
            channelName = channelName,
        )

        FlowSectionHeader(text = "Video")
        Column(modifier = Modifier.padding(horizontal = DownloadSheetPadding)) {
            DownloadChoiceTile(
                title = quality.label,
                detail = detail,
                badge = DownloadSheetChoices.resolutionBadge(quality.height),
                checked = true,
                onClick = {},
            )
        }

        if (status == DownloadStatus.ACTIVE) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Bu video indiriliyor. İlerleme bildirimde.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = DownloadSheetPadding),
            )
        }
        if (downloaded) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Bu video zaten indirildi; tekrar indirilmez.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = DownloadSheetPadding),
            )
        }
    }
}

/** The video, as one card: its artwork, title and channel. */
@Composable
private fun DownloadSheetHeader(
    video: VideoSummary,
    channelName: String?,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = DownloadSheetPadding),
    ) {
        Column(modifier = Modifier.padding(vertical = 12.dp)) {
            QuickActionsHeader(title = video.title, subtitle = channelName) {
                VideoCardThumbnail(
                    thumbnailUrl = video.thumbnailUrl,
                    durationSeconds = video.durationSeconds,
                    watchProgress = null,
                    contentDescription = null,
                    width = QuickActionsDefaults.VideoArtworkWidth,
                )
            }
        }
    }
}

/**
 * Flow: `utils/DownloadStreamHelpers.approxDownloadSizeLabel`. Boyut bilinmiyorsa satır
 * **hiç yazılmaz** (yer tutucu göstermek yanlış bilgi olur).
 */
@Composable
internal fun approxDownloadSizeLabel(bytes: Long?): String? {
    if (bytes == null || bytes <= 0L) return null
    val context = LocalContext.current
    return "≈ ${Formatter.formatShortFileSize(context, bytes)}"
}
