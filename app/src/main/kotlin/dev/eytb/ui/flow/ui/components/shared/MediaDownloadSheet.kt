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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.eytb.DownloadStatus
import dev.eytb.gate.DownloadOption
import dev.eytb.gate.VideoSummary
import dev.eytb.ui.flow.ui.components.shared.card.VideoCardThumbnail
import dev.eytb.ui.flow.ui.components.shared.quickactions.QuickActionsDefaults
import dev.eytb.ui.flow.ui.components.shared.quickactions.QuickActionsHeader

/*
 * Özellik çıkarımı (ADR-0005 §1) — ticket 33 bu dosyanın yarısını **geri getirdi**:
 *
 * | Flow'da olup ilk kopyada çıkarılan | Neden çıkarılmıştı | Bugün |
 * |---|---|---|
 * | çözünürlük ızgarası (4K…144p) | kapı videoyu **tek** parça olarak veriyordu | **var**: satır listesi `VideoStreams.downloadOptions` (kapıdan) |
 * | kodek seçimi | aynı: tek itag geliyordu | **var**: aynı satırın kodeği (`AV1`/`VP9`/`H.264`) |
 * | "ses olarak indir" | müzik modu yoktu | **var**: `Yalnız ses` satırı (ADR-0010 tek iz) |
 *
 * Hâlâ **çıkarılmış**: ses parçası/dublaj dili seçimi (`pickAudioIndex` tek parça seçiyor;
 * ses-only satırı zaten var), altyazı seçimi (indirilen demette altyazı yok), SABR yedeği,
 * `replacesDownload` uyarısı (aynı video iki kez indirilmiyor), kayıt klasörü seçimi (kök
 * sabit), kuyruk/thread ayarları (tek iş parçacığı).
 *
 * Kalanlar Flow'un yerleşimiyle aynı: başlıkta video kartı (thumbnail + başlık + kanal),
 * turuncu bölüm etiketleri (`Video` / `Ses`), `#303030` kutu içinde seçilebilir satırlar ve
 * altta tek tam genişlik düğme.
 */

/**
 * The download popup: which resolution/codec, how big, and one button.
 *
 * @param options **kapıdan** gelen seçenek listesi (`GatedContentSource.downloadOptions` →
 *   `VideoStreams.downloadOptions`). **Kimlik** taşır, adres taşımaz: seçilen kimlik
 *   [onDownload] ile servise gider, servis onu kapıdan **yeniden** çözer (ADR-0001).
 *   Boş liste → indirilecek satır yok, düğme pasif.
 * @param status diskteki hâl: `READY` ise düğme "İndirildi" olur ve pasifleşir.
 * @param onDownload seçilen satırın kimliği — URL değil.
 */
@Composable
fun MediaDownloadSheet(
    video: VideoSummary,
    channelName: String?,
    options: List<DownloadOption>,
    status: DownloadStatus,
    onDismiss: () -> Unit,
    onDownload: (String) -> Unit,
) {
    val context = LocalContext.current
    // Boyut etiketi `Formatter`'a dayanıyor (Context): satırlar bir kez, liste değişince
    // yeniden kuruluyor.
    val choices = remember(options) {
        DownloadSheetChoices.choices(options) { bytes ->
            if (bytes == null || bytes <= 0L) null else "≈ ${Formatter.formatShortFileSize(context, bytes)}"
        }
    }

    // Varsayılan: cihazın çözebildiği en iyi satır (listenin ilk video seçeneği). Seçim
    // kimlikle tutuluyor, indeksle değil: liste yeniden geldiğinde sıra değişse bile
    // işaretli satır aynı temsili gösterir.
    var selectedId by remember(video.videoId, choices) {
        mutableStateOf(DownloadSheetChoices.defaultId(options))
    }
    val selected = choices.firstOrNull { it.id == selectedId }
    val downloaded = status == DownloadStatus.READY

    DownloadSheetFrame(
        title = "İndir",
        onDismiss = onDismiss,
        footer = { close ->
            DownloadSheetButton(
                label =
                    when {
                        downloaded -> "İndirildi"
                        selected == null -> "Seçenek yok"
                        status == DownloadStatus.FAILED -> "Yeniden dene · ${selected.title}"
                        // Seçim anında boyut etiketi seçilen satıra göre güncellenir.
                        else -> listOfNotNull("İndir", selected.title, selected.detail).joinToString(" · ")
                    },
                enabled = !downloaded && selected != null,
                onClick = {
                    val id = selected?.id
                    if (!downloaded && id != null) {
                        onDownload(id)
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

        val videoChoices = choices.filterNot { it.audioOnly }
        val audioChoices = choices.filter { it.audioOnly }

        if (videoChoices.isNotEmpty()) {
            FlowSectionHeader(text = "Video")
            ChoiceGroup(
                choices = videoChoices,
                selectedId = selectedId,
                onSelect = { selectedId = it },
            )
        }

        if (audioChoices.isNotEmpty()) {
            FlowSectionHeader(text = "Ses")
            ChoiceGroup(
                choices = audioChoices,
                selectedId = selectedId,
                onSelect = { selectedId = it },
            )
        }

        if (choices.isEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Bu video için indirilebilir seçenek yok.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = DownloadSheetPadding),
            )
        }
    }
}

/** Bir bölümün satırları — tek seçim: seçilen kutu `primary` ile doluyor. */
@Composable
private fun ChoiceGroup(
    choices: List<DownloadChoice>,
    selectedId: String?,
    onSelect: (String) -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = DownloadSheetPadding),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
    ) {
        choices.forEach { choice ->
            DownloadChoiceTile(
                title = choice.title,
                detail = choice.detail.ifBlank { null },
                badge = choice.badge,
                checked = choice.id == selectedId,
                onClick = { onSelect(choice.id) },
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
