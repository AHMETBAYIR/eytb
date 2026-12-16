/*
 * eytb — GPL-3.0. Günlük güncelleme popup'ı (2026-12-16, ADR-0034 eki).
 *
 * Günlük denetim (`AppContainer.startDailyUpdateCheck`) yeni sürüm bulduysa `EytbRoot`
 * bu modal dialog'u gösterir: "Güncelle" → izin kontrolü → indirme (ilerleme) →
 * `SHA256SUMS` + imza doğrulaması (`downloadApk`) → sistem kurulum ekranı (`installApk`).
 * "Daha sonra" popup'ı kapatır; günlük denetim saklanan güne bakar (günde bir popup).
 *
 * Akış tek sahiptedir (`UpdateInstaller` + `InstallStateContent`): ebeveyn ekranındaki
 * kartla aynı adımlar, aynı doğrulamalar. PIN koşulu yoktur (ADR-0034 ek — ürün sahibi
 * kararı: kurulacak paket yalnız SHA-256 + imza doğrulamasından geçmiş resmî pakettir).
 */

package dev.eytb

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * Günlük denetimde bulunan güncelleme için modal popup. "Güncelle" indirmeyi başlatır;
 * indirme/doğrulama/kurulum adımları ebeveyn ekranındaki kartla aynı sahipten gelir
 * (`UpdateInstaller`): `downloadApk` SHA-256 + imza sertifikası doğrular, `installApk` sistem
 * kurulum ekranını açar, izin yoksa ayar ekranına yönlendirir.
 */
@Composable
internal fun UpdatePromptDialog(container: AppContainer, info: UpdateInfo) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Sürüm değişirse akış sıfır başlar: eski indirme/kurulum durumu yeni sürüme taşınmaz.
    val installer = remember(info.version) { UpdateInstaller(context, container.fetcher) }
    val dismiss: () -> Unit = { container.dismissUpdatePrompt() }

    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Yeni sürüm mevcut") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (installer.state == null) {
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
                } else {
                    InstallStateContent(installer = installer, scope = scope)
                }
            }
        },
        confirmButton = {
            when (installer.state) {
                null -> {
                    TextButton(onClick = { installer.startDownload(scope, info) }) {
                        Text(UPDATE_DOWNLOAD_LABEL)
                    }
                }
                is InstallUi.Failed, is InstallUi.Ready -> {
                    TextButton(onClick = dismiss) { Text("Kapat") }
                }
                is InstallUi.Downloading,
                is InstallUi.Verifying,
                is InstallUi.NeedPermission,
                -> Unit
            }
        },
        dismissButton = {
            // "Daha sonra" yalnız akış başlamadan önce ya da izin ekranında: indirme
            // sürerken popup'ı kapatan düğme, arka planda süren bir indirme bırakırdı.
            val current = installer.state
            if (current == null || current is InstallUi.NeedPermission) {
                TextButton(onClick = dismiss) { Text("Daha sonra") }
            }
        },
    )
}
