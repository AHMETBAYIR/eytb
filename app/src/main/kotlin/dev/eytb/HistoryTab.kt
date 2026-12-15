/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/screens/history/HistoryScreen.kt (iskelet) ve
 *         ui/components/library/HistoryComponents.kt (liste) eytb'ye uyarlanmıştır: paket,
 *         veri modeli (`WatchRow`), özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.eytb.gate.uploadedAtText
import dev.eytb.playback.WatchRow
import dev.eytb.ui.flow.ui.components.library.HistoryRow
import dev.eytb.ui.flow.ui.components.library.HistorySectionHeader
import dev.eytb.ui.flow.ui.components.shared.FlowEmptyState
import dev.eytb.ui.flow.ui.components.shared.animateMediaListItem
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.delay

/*
 * Özellik çıkarımı (ADR-0005 kural 1) — Flow'un `HistoryScreen`'inden **çıkarılanlar**:
 *
 * - **Tek öğe silme** (kaydır / uzun bas + "Geri al") ve **"Temizle"** (onay diyaloğu):
 *   AGENTS.md — **"Geçmiş silme ebeveyndir."** Çocuk geçmişini görebilir, **silemez**: ne tek
 *   öğe, ne tümü. Kayıt veliye ait; silme yalnız ebeveyn ekranında, PIN arkasında ve onaylı
 *   (`ParentScreen`). Bu ekran bir zaman ikisini de taşıyordu; karar koddan 45 dakika
 *   sonra geldi (commit `1f1a63b`) ve burası güncellenmedi — kod denetiminde bulundu.
 *   Bekçi: `HistoryDeletionGuardTest`.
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
 * **Korunanlar**: boş durum, `LazyColumn` + bölüm başlığı ritmi, `animateMediaListItem`.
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
 * ## Silme yok
 *
 * Bu ekranda **hiçbir silme eylemi yoktur**: kaydırma, uzun basma, "Temizle" yok. Geçmiş
 * veliye ait bir kayıttır; çocuğun kendi izleme izini silmesi önlenir (AGENTS.md). Temizleme
 * yalnız ebeveyn ekranında, PIN arkasında ve onay diyaloğuyla — orada da **bütçeyi
 * sıfırlamaz**, yalnız **devam konumunu da siler**.
 */
@Composable
internal fun HistoryTab(
    container: AppContainer,
    onOpen: (videoId: String, title: String) -> Unit,
    onSelectTab: (EytbTab) -> Unit,
) {
    val revision = container.revision
    // Sürüme bağlı: ebeveynin temizlemesi ve kanal çıkarma aynı karede görünmeli.
    val history = remember(revision) { container.history() }
    val now = rememberHistoryNow(container)
    // Tek okuma: `usageToday()` politika motoru + defter okur; başlık rozeti bir kez sorsun.
    val budgetRemaining = container.usageToday().remaining?.value

    EytbScreenScaffold(
        title = "Geçmiş",
        tab = EytbTab.History,
        onSelect = onSelectTab,
        // Satır listesi: geniş ekranda ölçüsüz kalmasın (ticket 58).
        readingMeasure = true,
        actions = {
            EytbBudgetChip(remainingMinutes = budgetRemaining)
        },
    ) {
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
                            zone = container.clock.zone,
                            channelName =
                                channelDisplayName(
                                    container.channelName(row.channel),
                                    row.channel.value,
                                ),
                            onOpen = onOpen,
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
                            zone = container.clock.zone,
                            channelName =
                                channelDisplayName(
                                    container.channelName(row.channel),
                                    row.channel.value,
                                ),
                            onOpen = onOpen,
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
    }
}

/**
 * Tek satır. Tek dokunuş oynatıcıya götürür; **ikincil eylem yok**: uzun basma da
 * kaydırma da silme değildir (AGENTS.md — geçmiş silme ebeveyndir).
 */
@Composable
private fun HistoryRowItem(
    row: WatchRow,
    now: Instant,
    zone: ZoneId,
    channelName: String?,
    onOpen: (videoId: String, title: String) -> Unit,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
) {
    HistoryRow(
        row = row,
        channelName = channelName,
        watchedLabel = watchedLabel(row, now, zone),
        thumbnailUrl = watchThumbnailUrl(row.video.value),
        onClick = { onOpen(row.video.value, row.title) },
        modifier = modifier.fillMaxWidth(),
        dimmed = dimmed,
    )
}

/**
 * "3 gün önce izlendi" — biçimlendirme `:gate`'deki ölçülmüş yardımcıdan
 * (`uploadedAtText`), burada ikinci bir zaman biçimi yazılmıyor.
 *
 * Saat **güvenilir** saat (`container.now()`): satır `updatedAtMs` ile aynı çizgide.
 * İleri tarihli satır (saat sıçraması) "az önce izlendi" der — "-3 dk önce" değil.
 */
private fun watchedLabel(row: WatchRow, now: Instant, zone: ZoneId): String =
    uploadedAtText(Instant.ofEpochMilli(row.updatedAtMs), now, zone)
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
        // Kural ekranda da yazılı: çocuk silme aramaz, ebeveyn nerede olduğunu bilir.
        Text(
            text = "Geçmişi yalnız ebeveyn silebilir; silmek bütçeyi değiştirmez.",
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
