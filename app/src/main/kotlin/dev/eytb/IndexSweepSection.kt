package dev.eytb

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.eytb.index.backfill.BackfillState
import dev.eytb.index.room.ChannelSweep
import dev.eytb.index.room.IndexStatus
import dev.eytb.ui.flow.ui.components.shared.FlowNavRow
import dev.eytb.ui.flow.ui.components.shared.FlowSectionHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * **Yerel indeks** bölümü (ticket 29) — ebeveyn ekranında.
 *
 * Neden ebeveyn ekranında, çocuk ekranında değil: indeksleme bir **kurulum/bakım** işidir,
 * çocuğun izlemesiyle ilgili değil. Çocuk "kanallar hazırlanıyor" cümlesini arama
 * ekranında görür; ilerlemenin sayısını, sınırı ve "Durdur"u gören veli olur.
 *
 * ## Söylenmesi zorunlu üç şey
 *
 * 1. **İlerleme canlı**: "120/500 video indeksleniyor" — yüzde değil, çünkü kanalın toplam
 *    video sayısı bizde yok; payda **plan**, kanalın gerçeği değil
 *    (bkz. `IndexStatus` KDoc'u). Yüzde yazmak "kanalın %24'ü" demek olurdu, bu yalan.
 * 2. **Sınır açık**: kanal başına 500 video. Dolduğunda satır "sınır doldu" der ve daha
 *    eski videoların aranmadığını söyler — sessiz kesme yok (ticket 29 maddesi).
 * 3. **Kısmi dürüst**: bozuk sayfa gördüyse satır "kısmi" yazar; indeks tamam sayılmaz.
 *
 * "Durdur" her satırda: veli taramayı yarıda kesebilir. Kesmek bir kayıp değil — satırlar
 * ve imleç diske yazılmış durumda, sonraki açılışta kaldığı yerden sürer.
 */
@Composable
internal fun IndexSweepSection(container: AppContainer) {
    // Sayaç: sürücü her sayfadan sonra artırıyor, ekran aynı karede yeniden çizilir.
    val revision = container.sweepRevision

    // **Okuma IO'da.** Room ana thread'de sorguya izin vermiyor ve tarama sürerken yazar
    // kilidi tutuyor: kompozisyondan okumak cihazda **ANR** üretti (ölçüldü: "Input
    // dispatching timed out", 5 s). Bu yüzden ilk kare boş, satırlar bir sonraki karede geliyor.
    var sweeps by remember { mutableStateOf<List<ChannelSweep>?>(null) }
    var status by remember { mutableStateOf<IndexStatus?>(null) }
    LaunchedEffect(revision) {
        val loaded = withContext(Dispatchers.IO) { container.indexSweeps() to container.indexStatus() }
        sweeps = loaded.first
        status = loaded.second
    }

    val rows = sweeps.orEmpty()
    val running = rows.any { it.running }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        // Koyu kart yüzeyi: bu bölüm "sistem işi" — geri kalan ebeveyn kartları temalı.
        color = Color(0xFF1D1D1D),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            FlowSectionHeader("Yerel indeks")

            Text(
                text = "Arama yalnız bu indekste çalışır. Kanal başına en fazla " +
                    "${IndexSweeper.BOUND_PER_CHANNEL} video indekslenir; sınır dolduğunda " +
                    "kanalın daha eski videoları aranmaz.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp),
            )

            if (rows.isEmpty()) {
                Text(
                    text = if (sweeps == null) {
                        "Okunuyor…"
                    } else {
                        "Kanal yok: indekslenecek bir şey de yok."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            }

            for (sweep in rows) {
                FlowNavRow(
                    title = sweep.name,
                    supportingText = sweep.statusLine(),
                    // Satır bir gezinme değil; dokunmak hiçbir şey yapmaz (yanlış bir
                    // vaat vermemek için `showChevron = false`).
                    onClick = {},
                    showChevron = false,
                    trailingContent = if (sweep.running) {
                        { TextButton(onClick = { container.cancelIndexing() }) { Text("Durdur") } }
                    } else {
                        null
                    },
                    trailingText = when {
                        sweep.running -> "${sweep.indexedCount}/${sweep.target}"
                        sweep.state == BackfillState.FAILED -> "yeniden dene"
                        else -> null
                    },
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "İndekste ${status?.videoCount ?: 0} video · ${status?.trackedChannels ?: 0} kanal",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // **Kısmi** bilgisi bir iddia: indeks tamam değilse arama ekranı da bunu
                // söylüyor (`IndexStatus.partial`). Burada nedeni yazılıyor.
                if (status?.partial == true) {
                    Text(
                        text = "İndeks henüz tamam değil: arama eksik sonuç verebilir.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                TextButton(
                    onClick = { container.startIndexing(force = true) },
                    enabled = !running,
                ) {
                    Text(if (running) "Tarama sürüyor…" else "Taramayı yenile")
                }
            }
        }
    }
}

/**
 * Bir kanalın tek satırlık durumu — **yalan söylemeyen** metin.
 *
 * Sayıların hepsi depodan: `indexedCount` gerçekten yazılmış satır sayısı, `target` plan.
 * "Kanalın toplamı" diye bir sayı yok, o yüzden hiçbir metinde yüzde geçmiyor.
 */
private fun ChannelSweep.statusLine(): String = buildString {
    when {
        running -> {
            append("$indexedCount/$target video indeksleniyor")
        }
        state == BackfillState.FAILED -> {
            append("hata: ")
            append(error?.takeIf { it.isNotBlank() } ?: "bilinmeyen")
        }
        state == BackfillState.READY && bounded -> {
            append("hazır · $indexedCount video · sınır doldu ($target) — daha eski videolar aranmaz")
        }
        state == BackfillState.READY -> {
            append("hazır · $indexedCount video")
        }
        indexedCount > 0 -> {
            append("duraklatıldı · $indexedCount/$target video · sonraki açılışta sürer")
        }
        else -> {
            append("sırada · 0/$target video")
        }
    }
    if (degraded && state != BackfillState.FAILED) {
        append(" · kısmi (bozuk sayfa)")
    }
    // Konumsal duvar (`lastSeen`) **bilinçli olarak yazılmıyor**: ebeveyn ekranında video
    // kimliği gürültü; duvar dump'ta ve logcat'te (`EytbIndex`) duruyor.
}
