package dev.eytb

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.system.exitProcess

/**
 * **Tüm veriyi sıfırla** (ticket 45) — unutulan PIN'in tek çıkışı.
 *
 * İki adım, ikisi de zorunlu:
 * 1. ne silineceğini **tek tek yazan** onay ekranı (liste [ResetPlan.labels]'tan geliyor,
 *    elle yazılmış ikinci bir liste yok — depo eklenince satır kendiliğinden görünür),
 * 2. `SIFIRLA` yazılı onay ([ResetPlan.decide]).
 *
 * Tek dokunuşla silme yok. Yanlış yazı **hiçbir şey silmez**: karar saf ve tek yerde,
 * köprü (`op reset`) da aynı kararı okuyor (ticket 44'ün deseni).
 */
@Composable
internal fun ResetFlowScreen(
    container: AppContainer,
    onCancel: () -> Unit,
    onSelectTab: (EytbTab) -> Unit = {},
) {
    var step by remember { mutableStateOf(ResetStep.List) }
    var typed by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<ResetReport?>(null) }

    val scope = rememberCoroutineScope()

    // Sıfırlama bitti: bir kare "silindi" görünür, sonra süreç biter (bellekteki kopyalar
    // silinmiş veriyi geri yazamaz — `AppContainer.resetAllData` KDoc'u).
    LaunchedEffect(report) {
        if (report != null) {
            delay(1_200)
            exitAfterReset()
        }
    }

    val done = report != null

    EytbScreenScaffold(
        title = "Tüm veriyi sıfırla",
        tab = EytbTab.Parent,
        onSelect = onSelectTab,
        onBack =
            if (done) {
                null
            } else {
                {
                    if (step == ResetStep.Type) {
                        step = ResetStep.List
                        typed = ""
                        error = null
                    } else {
                        onCancel()
                    }
                }
            },
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = EytbMetrics.SideInset, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                report != null -> ResetDoneCard(report!!)

                step == ResetStep.List -> ResetListCard(onCancel = onCancel, onContinue = { step = ResetStep.Type })

                else -> ResetConfirmCard(
                    typed = typed,
                    busy = busy,
                    error = error,
                    onTyped = { typed = it; error = null },
                    onBack = {
                        step = ResetStep.List
                        typed = ""
                        error = null
                    },
                    onConfirm = {
                        when (val decision = ResetPlan.decide(typed)) {
                            ResetPlan.Confirmation.Confirmed -> {
                                busy = true
                                scope.launch {
                                    val outcome = withContext(Dispatchers.IO) { runCatching { container.resetAllData() } }
                                    busy = false
                                    report = outcome.getOrNull()
                                    outcome.exceptionOrNull()?.let {
                                        error = "Sıfırlama tamamlanamadı: ${it.message ?: it.javaClass.simpleName}"
                                    }
                                }
                            }

                            is ResetPlan.Confirmation.Refused ->
                                error = "Onay yazısı eşleşmedi: ${ResetPlan.CONFIRM_TEXT} yaz."
                        }
                    },
                )
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

/** İki adım: liste → yazılı onay. */
private enum class ResetStep { List, Type }

@Composable
private fun ResetListCard(onCancel: () -> Unit, onContinue: () -> Unit) {
    EytbCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            EytbSectionTitle("Silinecekler")

            for (line in ResetPlan.labels()) {
                Text(
                    text = "• $line",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            Text(
                text = "Uygulama ilk kuruluma döner: yeni PIN, boş kanal listesi. Keystore " +
                    "dışında hiçbir şey kalmaz ve bu işlem geri alınamaz.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(
                text = "Çevrimdışı çalışır; ağ gerekmez.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    modifier = Modifier.weight(1f).height(56.dp),
                    onClick = onCancel,
                ) { Text("Vazgeç") }

                Button(
                    modifier = Modifier.weight(1f).height(56.dp),
                    onClick = onContinue,
                ) { Text("Devam") }
            }
        }
    }
}

@Composable
private fun ResetConfirmCard(
    typed: String,
    busy: Boolean,
    error: String?,
    onTyped: (String) -> Unit,
    onBack: () -> Unit,
    onConfirm: () -> Unit,
) {
    EytbCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            EytbSectionTitle("Yazılı onay")

            Text(
                text = "Onaylamak için aşağıya ${ResetPlan.CONFIRM_TEXT} yaz. Yanlış yazı hiçbir " +
                    "şeyi silmez.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = typed,
                onValueChange = onTyped,
                enabled = !busy,
                singleLine = true,
                label = { Text("Onay yazısı") },
                modifier = Modifier.fillMaxWidth(),
            )

            error?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            Text(
                text = "Eski PIN gerekmez: sıfırlama PIN değiştirme değil, kurulumu geri alma yoludur.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    modifier = Modifier.weight(1f).height(56.dp),
                    enabled = !busy,
                    onClick = onBack,
                ) { Text("Geri") }

                Button(
                    modifier = Modifier.weight(1f).height(56.dp),
                    enabled = !busy && typed.isNotEmpty(),
                    onClick = onConfirm,
                ) { Text(if (busy) "Siliniyor…" else "Veriyi sıfırla") }
            }
        }
    }
}

@Composable
private fun ResetDoneCard(report: ResetReport) {
    EytbCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            EytbSectionTitle("Sıfırlandı")

            Text(
                text = "${report.stores} depo ve ${report.files} dosya silindi.",
                style = MaterialTheme.typography.bodyMedium,
            )

            if (report.failed.isNotEmpty()) {
                Text(
                    text = "Silinemeyen: ${report.failed.joinToString(", ") { it.label }}",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            Text(
                text = "Uygulama ilk kuruluma dönüyor…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Sıfırlamadan **sonra** süreci bitirir.
 *
 * Neden gerekli: silinen depoların bellekte kopyaları var (bütçe defteri, saat çıpası,
 * izleme önbelleği, indirme kütüphaneleri). Süreç yaşasaydı bir sonraki yazma silinmiş
 * veriyi geri getirebilirdi; "sıfırladım" diyen bir kurulumda eski dakikaların geri
 * gelmesi sessiz bir gizlilik hatası olurdu. Kısa gecikme, makbuzun bir kare görünmesi için.
 */
fun exitAfterReset(delayMillis: Long = 0L) {
    if (delayMillis <= 0L) {
        exitProcess(0)
        return
    }
    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ exitProcess(0) }, delayMillis)
}
