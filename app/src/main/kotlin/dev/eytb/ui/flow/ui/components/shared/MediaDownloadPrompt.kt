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
import dev.eytb.gate.ContentDenied
import dev.eytb.gate.DownloadOption
import dev.eytb.gate.VideoSummary
import dev.eytb.ui.flow.ui.components.shared.quickactions.VideoQuickActionsState

/*
 * Özellik çıkarımı (ADR-0005 §1):
 *
 * Flow burada "indirme diyaloğu stili" ayarını (Classic/Kompakt), "her seferinde sor"
 * anahtarını ve varsayılan seçimle doğrudan indirmeyi yönetiyor — üçü de bir **ayar**
 * gerektiriyor; eytb'de indirme ayarı yok (tek popup). Onlar düştü.
 *
 * eytb'de geriye kalan iş burada: popup'ın **verisini hazırlamak** (ticket 33'ten sonra iki
 * parça):
 *
 * 1. **Seçenekler** — `VideoQuickActionsState.optionsOf` → `GatedContentSource.downloadOptions`
 *    → `streams(video)`. Yani liste **kapıdan** geçerek geliyor; kanal allowlist'ten
 *    çıkarıldıysa kapı `ContentDenied` fırlatır ve liste boş döner (ADR-0001: indirme de bir
 *    içerik yoludur). Liste **kimlik** taşır, adres taşımaz; seçilen kimlik indirme
 *    başlarken kapıdan **yeniden** çözülür (`DownloadRuntime.planWith`).
 *    Ağ + extraction ölçüldü 1.6–1.9 s, bu yüzden açılışta bir kez ve IO'da çözülüyor.
 *    **Tazeleme anahtarı** ([VideoQuickActionsState.optionsKey], ticket 48): liste kalite
 *    tavanına ve allowlist revizyonuna bağlı — tavan düşünce elde 1080p satırı kalmaz,
 *    liste **anında** yeniden çözülür. Anahtar `produceState`'in parçası; `remember(…)`
 *    içine gizlenmiş bir "bir kez çöz" yeterli olmazdı.
 * 2. **Durum** — diskteki kayıt (`READY` → "İndirildi").
 *
 * Flow'daki `MediaDownloadSheetCompact` **kopyalanmadı**: başlık düzenleme, ses parçası ve
 * dublaj dili, altyazı, thread sayacı hâlâ karşılıksız — kopyalansaydı geriye boş bir form
 * kalırdı (ADR-0005 §1'in "kullanılmayan kod bırakma" yasağı).
 */

/** Popup'ın verisi: seçenekler çözülüyor, gelmedi ya da reddedildi. */
private sealed interface DownloadSheetState {
    data object Loading : DownloadSheetState

    data class Ready(val options: List<DownloadOption>) : DownloadSheetState

    /** Kullanıcıya gösterilecek tek cümle — "hata" değil, ret ya da boş liste. */
    data class Unavailable(val text: String) : DownloadSheetState
}

/**
 * What every Download button opens: the option list (through the gate), already resolved.
 *
 * @param download menünün durumu; seçenek listesi, disk durumu ve indirme başlatma oradan.
 */
@Composable
fun MediaDownloadPrompt(
    video: VideoSummary,
    channelName: String?,
    download: VideoQuickActionsState,
    onDismiss: () -> Unit,
) {
    var attempt by remember(video.videoId) { mutableIntStateOf(0) }

    // **Tazeleme anahtarı** (ticket 48): tavan + allowlist revizyonu. Kompozisyonda okunuyor,
    // yani `container.revision` gözlemleniyor: veri tasarrufu (tavan 480p) ya da allowlist
    // değişimi popup açıkken bile listeyi yeniden çözdürüyor. Aksi hâlde elde, artık
    // listelenmemesi gereken bir satır kalırdı.
    val optionsKey = download.optionsKey()

    val sheetState by
        produceState<DownloadSheetState>(
            DownloadSheetState.Loading,
            video.videoId,
            attempt,
            optionsKey,
        ) {
            val options = runCatching { download.optionsOf(video.videoId) }
            value =
                when {
                    options.isFailure -> DownloadSheetState.Unavailable(refusalFor(options.exceptionOrNull()))

                    // Boş liste: canlı yayın (indirilecek akış yok) ya da kapı reddi.
                    // Nedenini ayırt etmek için plan çözülüyor — bu yol yalnız **hata**
                    // durumunda çalışıyor, normal açılışta tek extraction var.
                    options.getOrThrow().isEmpty() -> {
                        val probe = runCatching { download.planOf(video.videoId) }
                        DownloadSheetState.Unavailable(
                            if (probe.isFailure) {
                                refusalFor(probe.exceptionOrNull())
                            } else {
                                "Bu video için indirilebilir seçenek yok."
                            },
                        )
                    }

                    else -> DownloadSheetState.Ready(options.getOrThrow())
                }
        }

    val status by
        produceState(DownloadStatus.NONE, video.videoId, attempt) {
            value = runCatching { download.statusOf(video.videoId) }.getOrDefault(DownloadStatus.NONE)
        }

    when (val state = sheetState) {
        DownloadSheetState.Loading -> {
            DownloadSheetFrame(title = "İndir", onDismiss = onDismiss, footer = {}) {
                Text(
                    text = "İndirme hazırlanıyor…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = DownloadSheetPadding, vertical = 24.dp),
                )
            }
        }

        is DownloadSheetState.Unavailable -> {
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
                    text = state.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = DownloadSheetPadding, vertical = 24.dp),
                )
            }
        }

        is DownloadSheetState.Ready -> {
            MediaDownloadSheet(
                video = video,
                channelName = channelName,
                options = state.options,
                status = status,
                onDismiss = onDismiss,
                onDownload = { optionId ->
                    download.startDownload(video.videoId, optionId)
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
