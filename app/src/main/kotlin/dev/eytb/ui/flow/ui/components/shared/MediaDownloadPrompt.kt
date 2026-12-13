/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/MediaDownloadPrompt.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.eytb.DownloadStatus
import dev.eytb.download.DownloadSpec
import dev.eytb.gate.ContentDenied
import dev.eytb.gate.VideoSummary
import dev.eytb.ui.flow.ui.components.shared.quickactions.VideoQuickActionsState

/*
 * Özellik çıkarımı (ADR-0005 §1):
 *
 * Flow burada "indirme diyaloğu stili" ayarını (Classic/Kompakt), "her seferinde sor"
 * anahtarını ve varsayılan seçimle doğrudan indirmeyi yönetiyor — üçü de bir **ayar**
 * gerektiriyor; eytb'de indirme ayarı yok (ticket 27: tek kalite, tek popup). Onlar düştü.
 *
 * eytb'de geriye kalan iş burada: popup'ın **verisini hazırlamak**.
 *
 * 1. **Plan** — `DownloadRuntime.plan(videoId)` → `GatedContentSource.streams`. Bu çağrı
 *    kapıdan geçer; kanal allowlist'ten çıkarıldıysa `ContentDenied` fırlar ve popup
 *    "indirilemez" gösterir. **Bu yüzden plan, popup açılırken değil, açılışta bir kez
 *    ve IO'da çözülüyor**: ağ + extraction ölçüldü 1.6–1.9 s.
 * 2. **Durum** — diskteki kayıt (`READY` → "İndirildi").
 *
 * Flow'daki `MediaDownloadSheetCompact` **kopyalanmadı** ve bu bir eksiklik değil: o dosya
 * bir *form* — başlık düzenleme, video/ses modu, kalite ve kodek açılır listeleri, ses
 * parçası, altyazı, thread sayacı. Bizde bunların **hepsi** karşılıksız (tek kalite, tek ses
 * parçası, altyazısız indirme, tek iş parçacığı); kopyalansaydı geriye boş bir form kalırdı —
 * ADR-0005 §1'in "kullanılmayan kod bırakma" yasağı.
 */

/**
 * What every Download button opens: the one download popup, with its plan already resolved.
 *
 * @param download menünün durumu; plan çözümü, disk durumu ve indirme başlatma oradan.
 */
@Composable
fun MediaDownloadPrompt(
    video: VideoSummary,
    channelName: String?,
    download: VideoQuickActionsState,
    onDismiss: () -> Unit,
) {
    var attempt by remember(video.videoId) { mutableIntStateOf(0) }

    val plan by
        produceState<Result<DownloadSpec>?>(null, video.videoId, attempt) {
            value = runCatching { download.planOf(video.videoId) }
        }
    val status by
        produceState(DownloadStatus.NONE, video.videoId, attempt) {
            value = runCatching { download.statusOf(video.videoId) }.getOrDefault(DownloadStatus.NONE)
        }

    val resolved = plan
    when {
        resolved == null -> {
            DownloadSheetFrame(title = "İndir", onDismiss = onDismiss, footer = {}) {
                Text(
                    text = "İndirme hazırlanıyor…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = DownloadSheetPadding, vertical = 24.dp),
                )
            }
        }

        resolved.isFailure -> {
            val error = resolved.exceptionOrNull()
            DownloadSheetFrame(
                title = "İndir",
                onDismiss = onDismiss,
                footer = {
                    DownloadSheetButton(
                        label = "Yeniden dene",
                        enabled = true,
                        onClick = { attempt++ },
                    )
                },
            ) {
                Text(
                    text = refusalFor(error),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = DownloadSheetPadding, vertical = 24.dp),
                )
            }
        }

        else -> {
            MediaDownloadSheet(
                video = video,
                channelName = channelName,
                plan = resolved.getOrThrow(),
                status = status,
                onDismiss = onDismiss,
                onDownload = {
                    download.startDownload(video.videoId)
                    onDismiss()
                },
            )
        }
    }
}

/**
 * A refusal in one sentence, never "hata" and never a stack trace.
 *
 * `ContentDenied` — yani **kapı** reddetti (kanal allowlist'te değil, bütçe/pencere kapalı):
 * indirme oynatmayla aynı kuraldan geçtiği için metin de aynı yerden geliyor.
 */
private fun refusalFor(error: Throwable?): String =
    when (error) {
        is ContentDenied -> "Bu video indirilemez: ${dev.eytb.refusalText(error.reason)}"
        else -> "İndirme hazırlanamadı. Bağlantıyı kontrol edip yeniden dene."
    }
