/*
 * eytb — GPL-3.0. İndirme → doğrulama → kurulum akışının **tek** sahibi (ADR-0034).
 *
 * İki yüzey var — ebeveyn ekranındaki kart (`ParentScreen.UpdateCheckCard`) ve günlük denetim
 * popup'ı (`UpdatePrompt`) — ikisi de aynı adımlardan geçer: izin kontrolü → `downloadApk`
 * (SHA-256 + imza doğrulaması; ilerleme yerinde) → `installApk` (sistem kurulum ekranı).
 * 16 Aralık denetimine kadar akış iki kopyaydı; kopya, iki yüzeyin bir gün farklılaşması
 * demekti. Bu yüzden durum makinesi (`UpdateInstaller`) ve çizimi (`InstallStateContent`)
 * tek yerde durur; yüzeyler yalnız "akış başlamadı" durumunu (denetim sonucu / onay metni)
 * kendileri çizer.
 *
 * İlerleme yalnız yüzde ya da 0,1 MB değişince yayınlanır (her baytta yeniden çizim olmasın).
 * Kurulum **asla** burada onaylanmaz: son onay sistem kurulum ekranındadır.
 */

package dev.eytb

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.eytb.data.HttpFetcher
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** İndirme/kurulum akışının ekran durumu — ağ çağrısı yok, ince veri. */
internal sealed interface InstallUi {
    /** "Bilinmeyen kaynaklardan kurulum" izni yok: ayarlara götür ya da yeniden dene. */
    data class NeedPermission(val info: UpdateInfo) : InstallUi

    data class Downloading(val info: UpdateInfo, val downloaded: Long, val total: Long) : InstallUi

    /** Dosya indi; SHA-256 + imza doğrulaması sürüyor. */
    data class Verifying(val info: UpdateInfo) : InstallUi

    /** Sistem kurulum ekranı açıldı. */
    data class Ready(val info: UpdateInfo, val file: File) : InstallUi

    data class Failed(val info: UpdateInfo, val message: String) : InstallUi
}

/**
 * İndirme/kurulum akışını yürütür. `state == null`: akış başlamadı. Ağ yalnız
 * [startDownload] içinde ve IO dispatcher'da çalışır; indirme doğrulamadan geçmeden kurulum
 * ekranı açılmaz (`downloadApk` SHA-256 + imza sertifikası doğrular).
 */
internal class UpdateInstaller(
    private val context: Context,
    private val fetcher: HttpFetcher,
) {
    /** `null` = akış başlamadı (kartta denetim sonucu, popup'ta onay ekranı görünür). */
    var state: InstallUi? by mutableStateOf(null)
        private set

    /** Akışı sıfırlar (yeni sürüm / yeni ekran). */
    fun reset() {
        state = null
    }

    /** İzni yoksa sistem ayarlarındaki "bilinmeyen kaynaklar" ekranını açar. */
    fun openPermissionSettings() {
        openInstallPermissionSettings(context)
    }

    /** İndirmeyi başlatır; izin yoksa doğrudan [InstallUi.NeedPermission]. */
    fun startDownload(scope: CoroutineScope, info: UpdateInfo) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            state = InstallUi.NeedPermission(info)
            return
        }
        state = InstallUi.Downloading(info, 0L, info.size)
        scope.launch {
            val main = Handler(Looper.getMainLooper())
            var lastPercent = -2
            var lastTenths = -1L
            val result = withContext(Dispatchers.IO) {
                downloadApk(
                    context = context,
                    fetcher = fetcher,
                    info = info,
                    onProgress = { downloaded, total ->
                        val percent = if (total > 0L) ((downloaded * 100L) / total).toInt() else -1
                        val tenths = (downloaded * 10L) / (1024L * 1024L)
                        val changed = if (total > 0L) percent != lastPercent else tenths != lastTenths
                        if (changed) {
                            lastPercent = percent
                            lastTenths = tenths
                            main.post {
                                val current = state
                                if (current is InstallUi.Downloading && current.info == info) {
                                    state = InstallUi.Downloading(info, downloaded, total)
                                }
                            }
                        }
                    },
                    onVerifying = {
                        main.post {
                            if (state is InstallUi.Downloading) state = InstallUi.Verifying(info)
                        }
                    },
                )
            }
            result.fold(
                onSuccess = { file ->
                    state = InstallUi.Verifying(info)
                    install(info, file)
                },
                onFailure = { error ->
                    state = InstallUi.Failed(info, error.message ?: "Güncelleme indirilemedi.")
                },
            )
        }
    }

    /** Doğrulanmış APK'yı sistem kurulum ekranına verir (`installApk`). */
    fun install(info: UpdateInfo, file: File) {
        state = when (val outcome = installApk(context, file)) {
            InstallOutcome.NeedPermission -> InstallUi.NeedPermission(info)
            InstallOutcome.Started -> InstallUi.Ready(info, file)
            is InstallOutcome.Failed -> InstallUi.Failed(info, outcome.message)
        }
    }
}

/**
 * Akışın ortak gövdesi: kart da popup da aynı metinleri ve düğmeleri çizer. Akış
 * başlamamışsa (`state == null`) hiçbir şey çizmez.
 */
@Composable
internal fun InstallStateContent(installer: UpdateInstaller, scope: CoroutineScope) {
    when (val ui = installer.state) {
        null -> Unit
        is InstallUi.NeedPermission -> {
            Text(
                text = UPDATE_PERMISSION_MESSAGE,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            OutlinedButton(
                onClick = { installer.openPermissionSettings() },
            ) { Text(UPDATE_PERMISSION_BUTTON) }
            OutlinedButton(
                onClick = { installer.startDownload(scope, ui.info) },
            ) { Text(UPDATE_DOWNLOAD_LABEL) }
        }
        is InstallUi.Downloading -> {
            val total = ui.total
            if (total > 0L) {
                val fraction = (ui.downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                )
                val percent = ((ui.downloaded * 100L) / total).toInt().coerceIn(0, 100)
                Text(
                    text = "İndiriliyor… %$percent " +
                        "(${formatMegabytes(ui.downloaded)} / ${formatMegabytes(total)} MB)",
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = "İndiriliyor… ${formatMegabytes(ui.downloaded)} MB",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        is InstallUi.Verifying -> {
            Text(
                text = UPDATE_VERIFYING,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        is InstallUi.Ready -> {
            Text(
                text = UPDATE_INSTALL_STARTED,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            OutlinedButton(
                onClick = { installer.install(ui.info, ui.file) },
            ) { Text(UPDATE_REOPEN_BUTTON) }
        }
        is InstallUi.Failed -> {
            Text(
                text = ui.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            OutlinedButton(
                onClick = { installer.startDownload(scope, ui.info) },
            ) { Text(UPDATE_DOWNLOAD_LABEL) }
        }
    }
}
