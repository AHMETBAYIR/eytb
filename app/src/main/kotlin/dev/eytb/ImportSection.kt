// Kaynak: NewPipe (GPL-3.0), app/src/main/java/org/schabi/newpipe/local/subscription/
// workers/ImportExportJsonHelper.kt — NewPipe abonelik dosyası **biçimi** ve "0 = YouTube"
// kuralı. Kod uyarlanmadı: NewPipe dosyayı Jackson ile okuyup Room'a yazıyor; burada çıkarılan
// satırlar tek yazma yolundan (ebeveyn allowlist'i) geçiyor. Ayrıntı: docs/ATTRIBUTION.md.
package dev.eytb

import dev.eytb.policy.ProfileId
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.eytb.gate.ImportReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * **Liste içe aktar** (ticket 15) — yalnız ebeveyn ekranında çizilir ([ParentScreen]).
 *
 * İki girdi: NewPipe abonelik JSON'u ya da satır başına bir kanal URL'si/@handle. Çözme ve
 * yazma [AppContainer.importChannels] içinde: her satır **kapılı** `ContentSource.resolveChannel`
 * ile çözülür, allowlist'e yalnız doğrulanmış `UC…` kimliği yazılır. Çözülemeyen satırlar
 * sayılmakla kalınmaz, **adıyla listelenir** — sessiz yutma yok.
 */
@Composable
internal fun ImportSection(
    container: AppContainer,
    profileId: ProfileId,
    profileName: String,
) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    // Rapor/meşguliyet profile bağlı: profil değişince eski rapor yeni profile yazılmış gibi
    // görünmesin (2026-12-17, hedef profil seçimi).
    var report by remember(profileId) { mutableStateOf<ImportReport?>(null) }
    var busy by remember(profileId) { mutableStateOf(false) }

    /**
     * İçe aktarmayı başlatır — düğme ve klavyenin "Bitti" eylemi **aynı** yolu kullanır:
     * iki ayrı tetikleyici iki ayrı davranış doğurmasın (ticket 50).
     */
    fun startImport() {
        if (busy || text.isBlank()) return
        busy = true
        val pasted = text
        scope.launch {
            // Ağ + çözmeleme IO'da; sayaçlar dönünce tek karede yazılır.
            val result = withContext(Dispatchers.IO) {
                container.importChannels(pasted, profileId)
            }
            busy = false
            report = result
            // Çözülemeyen satır varsa metin **kalır**: veli düzeltip yeniden
            // deneyebilsin. Hepsi çözüldüyse alan temizlenir.
            if (result.unresolved.isEmpty()) text = ""
        }
    }

    EytbCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EytbSectionTitle("Liste içe aktar")
            Text(
                text = "NewPipe abonelik JSON dosyasını ya da satır başına bir kanal " +
                    "URL'si/@handle yapıştır. Eklenen kanallar \"$profileName\" profiline yazılır.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                minLines = 3,
                maxLines = 8,
                label = { Text("JSON ya da satır listesi") },
                // Ticket 50: çok satırlı alanda varsayılan IME eylemi "yeni satır"dı —
                // çok satırlı yapıştırma bozulmasın diye "Bitti" **eylemi** olarak kalıyor
                // (satır sonu yapıştırılan metinden gelir), ama artık aktarmayı başlatır.
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { startImport() }),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    modifier = Modifier.weight(1f),
                    enabled = !busy && text.isNotBlank(),
                    onClick = { startImport() },
                ) { Text(if (busy) "İçe aktarılıyor…" else "İçe aktar") }
            }

            report?.let { result ->
                Text(
                    text = result.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (result.unresolved.isNotEmpty()) {
                    Text(
                        text = "Çözülemeyen satırlar:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    for (line in result.unresolved) {
                        Text(
                            text = "· $line",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}
