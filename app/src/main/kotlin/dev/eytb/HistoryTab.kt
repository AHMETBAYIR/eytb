/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/screens/history/HistoryScreen.kt (iskelet ve
 *         temizleme onayı akışı) ve ui/components/library/HistoryComponents.kt (liste)
 * eytb'ye uyarlanmıştır: paket, veri modeli (`WatchRow`), özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.eytb.gate.uploadedAtText
import dev.eytb.playback.WatchRow
import dev.eytb.ui.flow.ui.components.library.HistoryRow
import dev.eytb.ui.flow.ui.components.library.HistorySectionHeader
import dev.eytb.ui.flow.ui.components.library.HistorySwipeToDelete
import dev.eytb.ui.flow.ui.components.shared.FlowEmptyState
import dev.eytb.ui.flow.ui.components.shared.animateMediaListItem
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Özellik çıkarımı (ADR-0005 kural 1) — Flow'un `HistoryScreen`'inden **çıkarılanlar**:
 *
 * - **Arama alanı** (`FlowSearchField`): ikinci bir arama yolu açardı; arama ticket 06'nın
 *   işi ve yerel indeksten geliyor. Buradan bir arama, kapının dışında bir içerik tarayıcısı
 *   olurdu.
 * - `HistoryFilterRow` (içerik türü / sıralama / yıl), `HistoryContentFilter`, `HistorySort`:
 *   karar verilmemiş süzgeçler; sıralama zaten tek (en yeni önce).
 * - `onShortsQueue` / shorts temizleme diyaloğu: shorts akışı kapsam dışı.
 * - `rememberHiltViewModel` / `HistoryViewModel`: eytb'de DI çerçevesi yok, veri
 *   [AppContainer]'dan gelir.
 * - `enrichFromApi` (`HistoryViewModel`): video kimliğiyle YouTube'dan metadata çekiyor —
 *   allowlist dışı bir kanalın videosu için **dış dünyaya veri yolu**. ADR-0001 gereği
 *   kopyalanmadı; satır yalnız izlenme anında yazılan veriden çizilir.
 * - `uiState.isLoading` + `CircularProgressIndicator`: geçmiş **tamamen yerel**, diskten
 *   bir kez hidratlanmış; yükleme durumu uydurulmuyor.
 * - `onBackClick`: bu bir sekme, geri oku yok (alt çubuk zaten her yerde).
 *
 * **Korunanlar**: geri alınabilir tek öğe silme (snackbar + "Geri al"), temizleme onay
 * diyaloğu, boş durum, `LazyColumn` + bölüm başlığı ritmi, `animateMediaListItem`.
 */

/**
 * **Geçmiş sekmesi** — çocuğun izlediği videolar, cihazda.
 *
 * ## İki bölüm
 *
 * 1. **Devam et** — yarıda kalanlar (%3–%90). Buradaki satır, oynatıcıya bırakıldığı yerden
 *    devam eder (`WatchStore.positionOf` oynatma anında okunuyor).
 * 2. **Daha önce izlenenler** — bitmişler ve birkaç saniye bakılmışlar, **soluk**.
 *
 * İki bölüm ayrıktır; karar tek yerde ([dev.eytb.playback.historySections]).
 *
 * ## Politika sınırı (ADR-0001)
 *
 * Bu ekran **yeni bir içerik yolu açmıyor**: satıra dokunmak `Screen.Player`'a gidiyor,
 * yani oynatma yine [EytbPlayerScreen] → `Playback` → servis → `GatedContentSource`.
 * Liste yalnız **allowlist üyeliğiyle** süzülüyor (`AppContainer.history`), izin kararıyla
 * değil: bütçe bittiğinde geçmiş boşalmış gibi görünmez, yalnız oynatma reddedilir.
 *
 * Öneri motoru yok: buradan "sıradaki video" üretilmiyor, kuyruk yok, otomatik oynatma yok
 * (ticket 20 son notu). Liste yalnız geriye bakıyor.
 *
 * ## Silme
 *
 * Tek satır: **kaydır** (sola) ya da **uzun bas** → geri alınabilir silme (snackbar).
 * Hepsini temizle: üst bardaki "Temizle" + onay diyaloğu. Temizleme **bütçeyi sıfırlamaz**
 * ve **devam konumunu da siler** — iki ayrı şey, ikisi de metinde yazıyor.
 */
@Composable
internal fun HistoryTab(
    container: AppContainer,
    onOpen: (videoId: String, title: String) -> Unit,
    onSelectTab: (EytbTab) -> Unit,
) {
    val revision = container.revision
    // Sürüme bağlı: silme/temizleme ve kanal çıkarma aynı karede görünmeli.
    val history = remember(revision) { container.history() }
    val now = rememberHistoryNow(container)

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var confirmClear by remember { mutableStateOf(false) }

    /** Tek satır: sil, sonra **geri alınabilir** bildirim. Kayıt gerçekten silinmiş sayılır. */
    fun delete(row: WatchRow) {
        val removed = container.deleteHistory(row.video) ?: return
        scope.launch {
            val result = snackbar.showSnackbar(
                message = "\"${removed.title}\" geçmişten silindi",
                actionLabel = "Geri al",
            )
            if (result == SnackbarResult.ActionPerformed) container.restoreHistory(removed)
        }
    }

    EytbScreenScaffold(
        title = "Geçmiş",
        tab = EytbTab.History,
        onSelect = onSelectTab,
        // Satır listesi: geniş ekranda ölçüsüz kalmasın (ticket 58).
        readingMeasure = true,
        actions = {
            EytbBudgetChip(remainingMinutes = container.usageToday().remaining?.value)
            if (!history.isEmpty) {
                TextButton(onClick = { confirmClear = true }) { Text("Temizle") }
            }
        },
    ) {
        // Snackbar sekmenin **kendi** kutusunda, alt hizalı: `EytbScreenScaffold`'un içerik
        // `Box`'ı `weight(1f)`, yani alt çubuğun üstünde duruyor.
        Box(modifier = Modifier.fillMaxSize()) {
            if (history.isEmpty) {
                FlowEmptyState(
                    // Ticket 19'un boş durumu korunuyor: aynı başlık, aynı çıkış.
                    title = "Henüz bir şey izlemedin",
                    subtitle = "İzlediğin videolar burada listelenir; yarıda bıraktığın bir " +
                        "videoyu kaldığın yerden sürdürebilirsin.",
                    action = {
                        OutlinedButton(onClick = { onSelectTab(EytbTab.Watch) }) {
                            Text("İzlemeye başla")
                        }
                    },
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    if (history.resume.isNotEmpty()) {
                        item(key = "header-resume") { HistorySectionHeader("Devam et") }
                        items(history.resume, key = { "resume-${it.video.value}" }) { row ->
                            HistoryRowItem(
                                row = row,
                                now = now,
                                channelName =
                                    channelDisplayName(
                                        container.channelName(row.channel),
                                        row.channel.value,
                                    ),
                                onOpen = onOpen,
                                onDelete = { delete(row) },
                                modifier = animateMediaListItem(),
                            )
                        }
                    }

                    if (history.past.isNotEmpty()) {
                        item(key = "header-past") {
                            // Başlık **tek**: alt liste yalnız bitmişleri değil, %3'ün altında
                            // kalmışları da taşıyor; "Bitirilenler" yazmak birkaç saniyelik
                            // videoya "bitirdim" demek olurdu.
                            HistorySectionHeader("Daha önce izlenenler")
                        }
                        items(history.past, key = { "past-${it.video.value}" }) { row ->
                            HistoryRowItem(
                                row = row,
                                now = now,
                                channelName =
                                    channelDisplayName(
                                        container.channelName(row.channel),
                                        row.channel.value,
                                    ),
                                onOpen = onOpen,
                                onDelete = { delete(row) },
                                // Bitmişler soluk; %3'ün altında bırakılanlar normal —
                                // ona "bitirdim" demek yalan olurdu (brief S5).
                                dimmed = row.isFinished,
                                modifier = animateMediaListItem(),
                            )
                        }
                    }

                    item(key = "privacy") { HistoryPrivacyNote() }
                }
            }

            SnackbarHost(
                hostState = snackbar,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Geçmişi temizle") },
            text = {
                Text(
                    "İzleme geçmişi silinir ve videolar baştan başlar. " +
                        "Bugünkü süre ve bütçe değişmez.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        container.clearHistory()
                        confirmClear = false
                    },
                ) { Text("Temizle") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Vazgeç") }
            },
        )
    }
}

/**
 * Tek satır + kaydırma kabuğu. Uzun basma **aynı** silmeyi çağırıyor: çocuk kaydırmayı
 * keşfetmezse uzun basma yolu var, TalkBack ise kabuğun `customActions`'ını okuyor.
 */
@Composable
private fun HistoryRowItem(
    row: WatchRow,
    now: Instant,
    channelName: String?,
    onOpen: (videoId: String, title: String) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
) {
    HistorySwipeToDelete(
        enabled = true,
        onDelete = onDelete,
        modifier = modifier.fillMaxWidth(),
    ) {
        HistoryRow(
            row = row,
            channelName = channelName,
            watchedLabel = watchedLabel(row, now),
            thumbnailUrl = watchThumbnailUrl(row.video.value),
            onClick = { onOpen(row.video.value, row.title) },
            onLongClick = onDelete,
            dimmed = dimmed,
        )
    }
}

/**
 * "3 gün önce izlendi" — biçimlendirme `:gate`'deki ölçülmüş yardımcıdan
 * (`uploadedAtText`), burada ikinci bir zaman biçimi yazılmıyor.
 *
 * Saat **güvenilir** saat (`container.now()`): satır `updatedAtMs` ile aynı çizgide.
 * İleri tarihli satır (saat sıçraması) "az önce izlendi" der — "-3 dk önce" değil.
 */
private fun watchedLabel(row: WatchRow, now: Instant): String =
    uploadedAtText(Instant.ofEpochMilli(row.updatedAtMs), now, ZoneId.systemDefault())
        ?.let { "$it izlendi" }
        ?: "izlendi"

/** Gizlilik notu: listenin sonunda, sessiz tek cümle. */
@Composable
private fun HistoryPrivacyNote() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = "Geçmiş bu cihazda kalır, sunucuya gitmez.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Start,
        )
        Text(
            text = "Ebeveyn modunda da temizlenebilir. Temizlemek bütçeyi değiştirmez.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * "3 gün önce" çağrıldığı ana göre değişir; ekran açıkken metin yaşlanmalı (feed ve
 * kanallarla aynı 30 sn ritim).
 */
@Composable
private fun rememberHistoryNow(container: AppContainer): Instant {
    var now by remember { mutableStateOf(container.now()) }
    LaunchedEffect(container) {
        while (true) {
            delay(30_000L)
            now = container.now()
        }
    }
    return now
}
