package dev.eytb

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.eytb.gate.ChannelSummary
import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * **Ebeveyn modu** — açıldıktan sonraki tek ekran: **kanal allowlist**, **günlük bütçe**,
 * **program penceresi** ve "Kilitle".
 *
 * Kanal eklemenin iki yolu var, ikisi de `ContentSource`'un ebeveyn modu metotları:
 * yapıştırılan handle/URL ([dev.eytb.gate.ContentSource.resolveChannel]) ve adla arama
 * ([dev.eytb.gate.ContentSource.searchChannels]). "indeksleniyor/hazır" durumu **yok**:
 * yerel indeks henüz bağlanmadı, olmayan bir durumu göstermek yanlış güven olurdu.
 *
 * Tüm yazmalar [AppContainer] üzerinden gider; o da [AppContainer.revision]'ı artırır.
 *
 * Chrome üslup D: düz app bar (`titleLarge` bold), `surface` alt navigasyon, `background`
 * üstünde `elevation 0` / 16 dp köşeli kartlar. **Mantık ve metinler değişmedi**; yalnızca
 * bölümler kartlara taşındı ve "Görünüm" bölümü eklendi (dinamik renk opt-in).
 */
@Composable
fun ParentScreen(container: AppContainer, onLock: () -> Unit, onWatchTab: () -> Unit) {
    // Ayar sürümünü oku: her yazma bu bileşeni yeniden çizer.
    val revision = container.revision
    val channels = remember(revision) { container.allowlist() }

    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ChannelSummary>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    var budgetText by remember { mutableStateOf(container.budget()?.value?.toString().orEmpty()) }
    var budgetStatus by remember { mutableStateOf<String?>(null) }

    var startText by remember { mutableStateOf(container.window()?.start?.toString() ?: "07:00") }
    var endText by remember { mutableStateOf(container.window()?.end?.toString() ?: "22:00") }
    var windowStatus by remember { mutableStateOf<String?>(null) }

    var dynamicColor by remember { mutableStateOf(container.dynamicColor()) }

    fun add(summary: ChannelSummary) {
        val added = container.addChannel(summary)
        status = if (added) "\"${summary.name}\" eklendi." else "\"${summary.name}\" zaten listede."
        results = emptyList()
        input = ""
    }

    EytbScreenScaffold(
        title = "Ebeveyn modu",
        tab = EytbTab.Parent,
        onSelect = { if (it == EytbTab.Watch) onWatchTab() },
        actions = { Button(onClick = onLock) { Text("Kilitle") } },
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = EytbMetrics.SideInset, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "${channels.size} kanal · günlük süre ${container.budget()?.value ?: "—"} dk · " +
                    "pencere ${container.window()?.let { "${it.start}–${it.end}" } ?: "—"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            // ----------------------------------------------------- mevcut kanallar
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("Kanallar")

                    if (channels.isEmpty()) {
                        Text(
                            text = "Henüz kanal eklenmedi. Çocuk modunda hiçbir video görünmez.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    for (id in channels) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = container.channelName(id) ?: id.value,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(onClick = {
                                container.removeChannel(id)
                                status = "Kanal kaldırıldı."
                            }) { Text("Kaldır") }
                        }
                    }
                }
            }

            // ---------------------------------------------------------- kanal ekle
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("Kanal ekle")
                    Text(
                        text = "Handle (@jawed), kanal URL'si ya da kanal adı yazabilirsin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        singleLine = true,
                        label = { Text("@handle, URL ya da ad") },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            modifier = Modifier.weight(1f),
                            enabled = !busy && input.isNotBlank(),
                            onClick = {
                                busy = true
                                status = null
                                results = emptyList()
                                val query = input.trim()
                                scope.launch {
                                    val found = withContext(Dispatchers.IO) {
                                        runCatching { container.content.resolveChannel(query) }.getOrNull()
                                    }
                                    busy = false
                                    if (found == null) {
                                        status = "Kanal çözülemedi: \"$query\". URL biçimini denetle."
                                    } else {
                                        add(found)
                                    }
                                }
                            },
                        ) { Text(if (busy) "Aranıyor…" else "Bul ve ekle") }

                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            enabled = !busy && input.isNotBlank(),
                            onClick = {
                                busy = true
                                status = null
                                results = emptyList()
                                val query = input.trim()
                                scope.launch {
                                    val found = withContext(Dispatchers.IO) {
                                        runCatching { container.content.searchChannels(query) }
                                            .getOrElse { emptyList() }
                                    }
                                    busy = false
                                    results = found.take(5)
                                    if (found.isEmpty()) status = "Adla sonuç bulunamadı."
                                }
                            },
                        ) { Text("Adla ara") }
                    }

                    status?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    }

                    // Adla arama sonuçları: ad + avatar; ekleme yine allowlist yazımıdır.
                    for (summary in results) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ChannelAvatar(url = summary.avatarUrl, name = summary.name)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = summary.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = summary.channelId.value,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Button(onClick = { add(summary) }) { Text("Ekle") }
                        }
                    }
                }
            }

            // ---------------------------------------------------------------- bugun
            //
            // "Bugün": toplam + kanal başına dağılım. Sayılar saniyede bir tazelenir, çünkü
            // süre uygulama açıkken **akıyor**: veli ekranı açıkken bile. Ek bir "yenile"
            // düğmesi koymak, sayıyı bir kez doğru, bir kez eski göstermek olurdu.
            val usage = remember { mutableStateOf(container.usageToday()) }
            LaunchedEffect(Unit) {
                while (true) {
                    usage.value = container.usageToday()
                    delay(2_000L)
                }
            }

            val today = usage.value
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("Bugün")
                    Text(
                        text = buildString {
                            append("${today.total.value} dk geçti")
                            today.budget?.let { append(" · bütçe ${it.value} dk") }
                            today.remaining?.let { append(" · ${it.value} dk kaldı") }
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )

                    // En ağır kanal önce: velinin ilk sorusu "bugün ne kadar, hangi kanaldan".
                    val breakdown = today.perChannel.entries.sortedByDescending { it.value.value }
                    if (breakdown.isEmpty()) {
                        Text(
                            text = "Bugün henüz bir kanaldan izleme yok; süre toplamda görünüyor.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    for ((channel, minutes) in breakdown) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = container.channelName(channel) ?: channel.value,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${minutes.value} dk",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    // Kanal bilinmeyen süre (feed'de gezinme) toplamda var, dağılımda yok — farkı
                    // gizlemek "kanal toplamları tutmuyor" görüntüsü verirdi.
                    val channelLess = today.total.value - breakdown.sumOf { it.value.value }
                    if (channelLess > 0L) {
                        Text(
                            text = "kanal bilinmeyen: $channelLess dk (feed'de gezinme)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // ---------------------------------------------------------------- bütçe
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("Günlük süre")
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = budgetText,
                            onValueChange = { text -> budgetText = text.filter { it.isDigit() }.take(4) },
                            singleLine = true,
                            label = { Text("dakika") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            enabled = budgetText.toIntOrNull()?.let { it in 1..1440 } == true,
                            onClick = {
                                val minutes = budgetText.toIntOrNull() ?: return@Button
                                container.saveBudget(Minutes(minutes.toLong()))
                                budgetStatus = "Günlük süre $minutes dk olarak kaydedildi."
                            },
                        ) { Text("Kaydet") }
                    }
                    budgetStatus?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(
                        text = "Süre, izleme penceresi açıldığında sıfırlanır. Video izlemek, feed'de " +
                            "gezinmek ve arka planda ses dinlemek aynı süreyi tüketir; indirilen içerik de öyle.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // ------------------------------------------------------------ program penceresi
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("İzleme saati")
                    Text(
                        text = "Her gün aynı pencere. Bu aralığın dışında hiçbir video oynamaz.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = startText,
                            onValueChange = { startText = it },
                            singleLine = true,
                            label = { Text("başlangıç") },
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = endText,
                            onValueChange = { endText = it },
                            singleLine = true,
                            label = { Text("bitiş") },
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                val start = parseTimeOfDay(startText)
                                val end = parseTimeOfDay(endText)
                                windowStatus = when {
                                    start == null || end == null -> "Saat SS:DD biçiminde olmalı (örn. 07:00)."
                                    container.saveWindow(start.first, start.second, end.first, end.second) ->
                                        "İzleme saati ${startText}–${endText} olarak kaydedildi."
                                    else -> "Başlangıç bitişten önce olmalı."
                                }
                            },
                        ) { Text("Kaydet") }
                    }
                    windowStatus?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            // -------------------------------------------------------------- görünüm
            EytbCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EytbSectionTitle("Görünüm")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sistem renklerini kullan",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = "Kapalıyken sıcak kâğıt paleti. Açıkken duvar kâğıdının renkleri.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = dynamicColor,
                            onCheckedChange = { enabled ->
                                dynamicColor = enabled
                                container.saveDynamicColor(enabled)
                            },
                        )
                    }
                }
            }

            Text(
                text = "PIN uygulamayı korur, cihazı değil. Uygulama verisi temizlenirse PIN, " +
                    "kanal listesi ve süre birlikte silinir; bu bir hata değil, kapsam sınırı.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            Spacer(Modifier.height(12.dp))
        }
    }
}

/** `07:00` → (7, 0). Geçersizse `null`. */
private fun parseTimeOfDay(text: String): Pair<Int, Int>? {
    val parts = text.trim().split(":", ".").filter { it.isNotBlank() }
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour to minute
}

/**
 * Kanal avatarı. Görsel yükleyici bağımlılığı (Coil) **eklenmedi**: tek ihtiyaç 40 dp'lik
 * bir bitmapti. Ağ hatası ya da boş URL'de baş harf gösterilir; ekran ağ yüzünden düşmez.
 */
@Composable
internal fun ChannelAvatar(url: String?, name: String, size: Int = 40) {
    var bitmap by remember(url) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }

    LaunchedEffect(url) {
        if (url.isNullOrBlank()) return@LaunchedEffect
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5_000
                    readTimeout = 5_000
                    instanceFollowRedirects = true
                }
                connection.inputStream.use { stream ->
                    BitmapFactory.decodeStream(stream)?.asImageBitmap()
                }
            }.getOrNull()
        }
    }

    val modifier = Modifier.size(size.dp).clip(CircleShape)
    val current = bitmap

    if (current != null) {
        Image(
            bitmap = current,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = name.trim().take(1).uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}
