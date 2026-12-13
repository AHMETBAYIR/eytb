/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/quickactions/QuickActionsHost.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared.quickactions

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import dev.eytb.AppContainer
import dev.eytb.gate.VideoSummary
import dev.eytb.ui.flow.ui.components.shared.MediaDownloadPrompt
import kotlinx.coroutines.flow.collectLatest

/*
 * Özellik çıkarımı (ADR-0005 §1):
 *
 * - `MediaStore.createTrashRequest` geri yükleme yolu (`QuickActionUndo.RestoreFromTrash`,
 *   `rememberLauncherForActivityResult`, `Build.VERSION_CODES.R` kontrolü) **çıkarıldı**:
 *   eytb dosyaları sistem çöp kutusuna taşımıyor; indirmeler uygulamaya özel dizinde ve
 *   `LocalLibrary.delete` ile siliniyor.
 * - `@StringRes` çözümlemesi (`context.getString`) düştü: metinler artık düz metin
 *   (`QuickActionMessage.plainText`).
 * - "Geri al" dalı (`SnackbarResult.ActionPerformed` → `state.undo`) **çıktı**: geri
 *   alınabilir tek eylem "geçmişten kaldır"dı ve o satır ebeveynin yetkisinde (ticket 20),
 *   yani menüde hiç görünmüyor. Sonsuz `actionLabel = null` taşımak ölü koddur.
 * - `snackbarHostState.currentSnackbarData?.dismiss()` ve `collectLatest` korundu: hızlı iki
 *   bildirimde eskisi yenisinin önüne geçmesin.
 */

/**
 * What the video menus hand off to the shell: the download popup and each action's confirmation
 * on the app's snackbar. Call once, in the shell.
 *
 * @param channelName kanal adını tek yerden çözer; popup başlığı için. Kabuk veriyor ki menü
 *   ile popup aynı adı yazsın.
 */
@Composable
fun QuickActionsHost(
    snackbarHostState: SnackbarHostState,
    container: AppContainer,
    state: VideoQuickActionsState,
    channelName: (VideoSummary) -> String?,
) {
    val pending = state.downloadPrompt

    pending?.let { video ->
        // Kanal adı veritabanı/ayar okuması: IO'da bir kez.
        val name by
            produceState<String?>(null, video.videoId) {
                value = channelName(video)
            }
        MediaDownloadPrompt(
            video = video,
            channelName = name,
            download = state,
            onDismiss = state::dismissDownload,
        )
    }

    LaunchedEffect(snackbarHostState, state) {
        state.messages.collectLatest { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = message.plainText,
                duration = SnackbarDuration.Short,
            )
        }
    }
}
