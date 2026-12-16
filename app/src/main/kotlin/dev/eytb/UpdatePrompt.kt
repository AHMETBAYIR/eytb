/*
 * eytb — GPL-3.0. Günlük güncelleme popup'ı (2026-12-16, ADR-0034 eki).
 *
 * Günlük denetim (`AppContainer.startDailyUpdateCheck`) yeni sürüm bulduysa `EytbRoot`
 * bu modal dialog'u gösterir: "Güncelle" → izin kontrolü → indirme (ilerleme) →
 * `SHA256SUMS` + imza doğrulaması (`downloadApk`) → sistem kurulum ekranı (`installApk`).
 * "Daha sonra" popup'ı kapatır; günlük denetim saklanan güne bakar (günde bir popup).
 */

package dev.eytb

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Popup'ın ekran durumu — ağ çağrısı yok, ince veri. */
private sealed interface PromptUi {
    data object Confirm : PromptUi
    data class NeedPermission(val info: UpdateInfo) : PromptUi
    data class Downloading(val info: UpdateInfo, val downloaded: Long, val total: Long) : PromptUi
    data class Verifying(val info: UpdateInfo) : PromptUi
    data class Ready(val info: UpdateInfo, val file: File) : PromptUi
    data class Failed(val info: UpdateInfo, val message: String) : PromptUi
}

/**
 * Günlük denetimde bulunan güncelleme için modal popup. "Güncelle" indirmeyi başlatır;
 * indirme/doğrulama/kurulum adımları ebeveyn ekranındaki kartla aynı güvenlik kurallarından
 * geçer (`downloadApk` SHA-256 + imza sertifikası doğrular, `installApk` sistem kurulum
 * ekranını açar). Bilinmeyen kaynak izni yoksa ayar ekranına yönlendirir.
 */
@Composable
internal fun UpdatePromptDialog(container: AppContainer, info: UpdateInfo) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember(info.version) { mutableStateOf<PromptUi>(PromptUi.Confirm) }

    val dismiss: () -> Unit = { container.dismissUpdatePrompt() }

    val runInstall: (UpdateInfo, File) -> Unit = { currentInfo, file ->
        state = when (val outcome = installApk(context, file)) {
            InstallOutcome.NeedPermission -> PromptUi.NeedPermission(currentInfo)
            InstallOutcome.Started -> PromptUi.Ready(currentInfo, file)
            is InstallOutcome.Failed -> PromptUi.Failed(currentInfo, outcome.message)
        }
    }

    val startDownload: (UpdateInfo) -> Unit = { currentInfo ->
        if (!context.packageManager.canRequestPackageInstalls()) {
            state = PromptUi.NeedPermission(currentInfo)
        } else {
            state = PromptUi.Downloading(currentInfo, 0L, currentInfo.size)
            scope.launch {
                val main = Handler(Looper.getMainLooper())
                var lastPercent = -2
                var lastTenths = -1L
                val result =
                    withContext(Dispatchers.IO) {
                        downloadApk(
                            context = context,
                            fetcher = container.fetcher,
                            info = currentInfo,
                            onProgress = { downloaded, total ->
                                val percent =
                                    if (total > 0L) ((downloaded * 100L) / total).toInt() else -1
                                val tenths = (downloaded * 10L) / (1024L * 1024L)
                                val changed =
                                    if (total > 0L) percent != lastPercent else tenths != lastTenths
                                if (changed) {
                                    lastPercent = percent
                                    lastTenths = tenths
                                    main.post {
                                        val current = state
                                        if (current is PromptUi.Downloading && current.info == currentInfo) {
                                            state =
                                                PromptUi.Downloading(currentInfo, downloaded, total)
                                        }
                                    }
                                }
                            },
                            onVerifying = {
                                main.post {
                                    if (state is PromptUi.Downloading) {
                                        state = PromptUi.Verifying(currentInfo)
                                    }
                                }
                            },
                        )
                    }
                result.fold(
                    onSuccess = { file ->
                        state = PromptUi.Verifying(currentInfo)
                        runInstall(currentInfo, file)
                    },
                    onFailure = { error ->
                        state =
                            PromptUi.Failed(
                                currentInfo,
                                error.message ?: "Güncelleme indirilemedi.",
                            )
                    },
                )
            }
        }
    }

    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Yeni sürüm mevcut") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (val ui = state) {
                    PromptUi.Confirm -> {
                        Text(
                            text = "eytb ${info.version} yayınlandı " +
                                "(mevcut: ${currentVersionName(context)}).",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        info.notesShort?.let { notes ->
                            Text(
                                text = notes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    is PromptUi.NeedPermission -> {
                        Text(
                            text = UPDATE_PERMISSION_MESSAGE,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        OutlinedButton(
                            onClick = { openInstallPermissionSettings(context) },
                        ) { Text(UPDATE_PERMISSION_BUTTON) }
                        OutlinedButton(
                            onClick = { startDownload(ui.info) },
                        ) { Text(UPDATE_DOWNLOAD_LABEL) }
                    }
                    is PromptUi.Downloading -> {
                        val total = ui.total
                        if (total > 0L) {
                            val fraction =
                                (ui.downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            val percent =
                                ((ui.downloaded * 100L) / total).toInt().coerceIn(0, 100)
                            Text(
                                text = "İndiriliyor… %$percent " +
                                    "(${formatPromptMb(ui.downloaded)} / ${formatPromptMb(total)} MB)",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "İndiriliyor… ${formatPromptMb(ui.downloaded)} MB",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    is PromptUi.Verifying -> {
                        Text(
                            text = UPDATE_VERIFYING,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    is PromptUi.Ready -> {
                        Text(
                            text = UPDATE_INSTALL_STARTED,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        OutlinedButton(
                            onClick = { runInstall(ui.info, ui.file) },
                        ) { Text(UPDATE_REOPEN_BUTTON) }
                    }
                    is PromptUi.Failed -> {
                        Text(
                            text = ui.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        OutlinedButton(
                            onClick = { startDownload(ui.info) },
                        ) { Text(UPDATE_DOWNLOAD_LABEL) }
                    }
                }
            }
        },
        confirmButton = {
            when (state) {
                PromptUi.Confirm -> {
                    TextButton(onClick = { startDownload(info) }) { Text(UPDATE_DOWNLOAD_LABEL) }
                }
                is PromptUi.Failed, is PromptUi.Ready -> {
                    TextButton(onClick = dismiss) { Text("Kapat") }
                }
                is PromptUi.Downloading,
                is PromptUi.Verifying,
                is PromptUi.NeedPermission,
                -> Unit
            }
        },
        dismissButton = {
            if (state is PromptUi.Confirm || state is PromptUi.NeedPermission) {
                TextButton(onClick = dismiss) { Text("Daha sonra") }
            }
        },
    )
}

private fun formatPromptMb(bytes: Long): String {
    val tenths = (bytes * 10L) / (1024L * 1024L)
    return "${tenths / 10}.${tenths % 10}"
}
