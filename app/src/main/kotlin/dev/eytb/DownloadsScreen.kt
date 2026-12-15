/*
 * Kaynak: Flow (GPL-3.0), ui/screens/library/DownloadsScreen.kt (sayfa iskeleti: üst bar +
 * "Tümünü sil" onayı + boş durum) ve ui/components/library/DownloadRows.kt
 * (satır anatomisi: thumbnail · başlık · alt satır · durum/ilerleme).
 * eytb'ye uyarlanmıştır: paket, veri modeli (`DownloadRow`), özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.eytb.policy.VideoId
import dev.eytb.ui.flow.ui.components.library.HistorySwipeToDelete
import dev.eytb.ui.flow.ui.components.shared.FlowEmptyState
import dev.eytb.ui.flow.ui.components.shared.FlowGlyphs
import dev.eytb.ui.flow.ui.components.shared.MediaRowDefaults
import dev.eytb.ui.flow.ui.components.shared.card.VideoCardThumbnail
import dev.eytb.ui.flow.ui.components.shared.card.cardCaption
import dev.eytb.ui.flow.ui.components.shared.card.cardContentHidden
import dev.eytb.ui.flow.ui.components.shared.card.cardSemantics
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Özellik çıkarımı (ADR-0005 kural 1) — Flow'un `DownloadsScreen`/`DownloadsViewModel`/
 * `DownloadsLists`/`DownloadRows` dosyalarından **çıkarılanlar**:
 *
 * - **Müzik indirmeleri** (`MusicDownloadsList`, `DownloadedTrack`, `MediaKind` sekmeleri):
 *   eytb'de müzik modu yok; tek tür video.
 * - **Koleksiyonlar / çalma listesi indirmeleri** (`DownloadCollectionsShelf`,
 *   `PlaylistDownloadSheet`, `DownloadCollectionSummary`): toplu indirme ürün kapsamı dışında
 *   (ticket 27'nin çıkarım listesi) — indirme tek videoluk.
 * - **Seçim modu** (`LibrarySelection`, `FlowSelectionToolbar`, `SelectAll`, `Checklist`):
 *   çoklu seçim yok; "tümünü sil" onay diyaloğu var (ticket 27'nin istediği tek toplu eylem).
 * - **Depolama izni yardımcıları** (`StorageAccess`, `OpenDocumentTree`, `relinkFolder`,
 *   `DownloadsRecoveryCard`, `downloads_recovered_*`): eytb uygulamaya özel dizine indiriyor,
 *   hiçbir depolama izni istemiyor (`:download/AndroidDownloads`) — geri bağlanacak bir
 *   klasör yok.
 * - **Yenileme / çekme** (`FlowPullToRefreshBox`, `isRefreshing`, `onRefresh`): liste yerel
 *   defterden okunuyor; ağdan tazelenecek bir şey yok. Bunun yerine süren indirmeleri
 *   canlı tutan küçük bir yoklama var (aşağıda `LaunchedEffect`).
 * - **Sıralama/süzgeç** (`FlowSortChip`, arama alanı, `DownloadsFiltering`): tek sıra (en
 *   yeni önce, `LocalLibrary.all`), tek tür. Arama ikinci bir arama yolu olurdu (ticket 06).
 * - **`DownloadQueueTile` / duraklat-devam / "tümünü iptal"** (`ActiveDownloadActions`):
 *   hattımızda tek iş var ve tek `ACTION_CANCEL` (`:download/DownloadService`). Duraklatma
 *   yok; "devam et" zaten yeniden başlatma ile aynı yolu kullanıyor.
 * - **`formatYouTubeRelativeTime`** ("2 gün önce"): bizim tarih biçimi tek yerden geliyor
 *   ([formatAttemptTime] — bugünse saat, değilse gün.ay + saat). İkinci bir biçim yazmak
 *   iki farklı "ne zaman" dili üretirdi.
 * - **`VideoQuickActionsBottomSheet`** (satırda uzun basma menüsü): menüde bizde olan tek
 *   eylem "indir"di ve dosya zaten inmiş durumda; geri kalan satırlar (paylaş, YouTube'da aç)
 *   ADR-0001'i atlardı. Uzun basma yok, satır doğrudan oynatıcıya gidiyor.
 *
 * **Korunanlar** Flow'dan: satır yerleşimi (152 dp thumbnail, 16/10 dp iç boşluk, 14 dp
 * aralık, 2 satır başlık, ikinci satırda künye), "Tümünü sil" onay diyaloğu, boş durum,
 * kaydırarak tek öğe silme (`HistorySwipeToDelete` — Flow'da zaten `DownloadSwipeToDelete`
 * adıyla indirme listesinin bileşeniydi), boyut + tarih künyesi, ilerlemede yüzde.
 */

/**
 * **İndirilenler** sayfası (ticket 27).
 *
 * ## Politikayı bu sayfa uygulamıyor
 *
 * Satırlar `AppContainer.downloadRows()`'tan geliyor: izni geri alınmış kanalın indirmesi
 * orada **eleniyor**. Yani bu dosya "izin var mı" sorusunu sormuyor — sormak, kararın ikinci
 * bir kopyasını yazmak olurdu (ADR-0001: karar oynatma anında, kapıda).
 *
 * Satıra dokunmak **yeni bir oynatma yolu açmıyor**: `Screen.Player` → `EytbPlayerScreen` →
 * kapı. Dosya yolu (URI) oynatıcıya buradan verilmiyor; `:app` yalnız video **kimliği**
 * taşıyor. Bu sayfanın indirmeyle ilgili tek ayrıcalığı, satırın **diskte** olduğunu
 * söylemesi.
 *
 * ## Bütçe
 *
 * İndirmek bütçe harcamaz (indirme bir oynatma değil, muhasebe `:playback`te). İndirilen
 * videoyu **oynatmak** harcar — çünkü oynatma aynı kapıdan ve aynı sayaçtan geçiyor. Bunun
 * için ayrı bir arayüz yok: sayaç oynatıcıda ve feed'de zaten görünüyor.
 *
 * ## Altyazı
 *
 * İndirilen dosya tek MP4 (video + ses); altyazı parçaları indirilmiyor (ticket 27 kapsamı).
 * Sayfa bunu tek satırda söylüyor — sessiz eksiklik, "altyazı bozuk" şikâyeti olarak dönerdi.
 */
@Composable
internal fun DownloadsScreen(
    container: AppContainer,
    onOpen: (videoId: String, title: String) -> Unit,
    onBack: () -> Unit,
    onSelectTab: (EytbTab) -> Unit,
) {
    // Allowlist değişimi `revision`'ı artırıyor: kanal çıkarıldığında liste **aynı karede**
    // süzülüyor (`downloadRows` kapıya soruyor).
    //
    // `rows` **anahtarsız** `remember`: anahtara `revision` vermek her ayar yazımında listeyi
    // `null`'a çekip bir karelik boşluk üretirdi. Tazeleme zaten aşağıdaki döngünün işi.
    val revision = container.revision
    var rows by remember { mutableStateOf<List<DownloadRow>?>(null) }
    // Elle yapılan eylemler (sil / iptal / devam) bu sayacı artırıyor: yoklama döngüsü
    // hemen yeniden okusun, kullanıcı 5 saniye "hiçbir şey olmadı" görmesin.
    var refresh by remember { mutableIntStateOf(0) }

    // Diske dokunan okuma **IO**'da ve **kendi kendine yoklama** biçiminde.
    //
    // Neden döngü: indirme arka planda bitiyor, sayfa açıkken bunu görmenin başka yolu yok
    // (Flow/LiveData yok; `revision` indirmeyi bilmiyor). Neden tek `LaunchedEffect`: liste
    // yapısal olarak **eşit** kalırsa (yalnız yüzde değiştiyse) Compose state'i yeniden
    // çizmez, yani ayrı bir "tick" anahtarı ikinci turda ölürdü. Sürüyor olan satır varken
    // 1 sn, yoksa 5 sn: boş sayfa diski meşgul etmesin.
    LaunchedEffect(revision, refresh) {
        while (true) {
            val loaded = withContext(Dispatchers.IO) { container.downloadRows() }
            rows = loaded
            delay(if (loaded.any { it.running }) 1_000L else 5_000L)
        }
    }

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var confirmDeleteAll by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<DownloadRow?>(null) }

    /** Tek satır silme — **onay diyaloğuyla**: indirme yeniden üretilebilir ama yeniden inmek ister. */
    fun delete(row: DownloadRow) {
        deleteTarget = row
    }

    EytbScreenScaffold(
        title = "İndirilenler",
        tab = EytbTab.Watch,
        onBack = onBack,
        onSelect = onSelectTab,
        actions = {
            val current = rows
            if (!current.isNullOrEmpty()) {
                TextButton(onClick = { confirmDeleteAll = true }) { Text("Tümünü sil") }
            }
        },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            val current = rows
            when {
                current == null -> Unit

                current.isEmpty() -> FlowEmptyState(
                    title = "Henüz indirme yok",
                    subtitle = "İndirmek için bir videoya uzun bas ve “İndir”i seç. İndirilen " +
                        "videolar ağ olmadan da açılır.",
                    action = {
                        OutlinedButton(onClick = { onSelectTab(EytbTab.Watch) }) {
                            Text("İzlemeye git")
                        }
                    },
                )

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    item(key = "subtitle-note") { DownloadSubtitleNote() }
                    items(current, key = { it.videoId }) { row ->
                        DownloadRowItem(
                            row = row,
                            dateLabel = downloadDateLabel(container, row),
                            onOpen = { onOpen(row.videoId, row.title) },
                            onCancel = {
                                container.cancelDownload()
                                refresh++
                            },
                            onStart = {
                                container.startDownload(VideoId(row.videoId))
                                refresh++
                            },
                            onDelete = { delete(row) },
                        )
                    }
                }
            }

            SnackbarHost(
                hostState = snackbar,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    // **Tümünü sil** onayı. Sayı silmeden **önce** yazılıyor: kaç videonun gittiğini
    // söylemek, sessiz toplu silmenin panzehiri (ADR-0006'nın silme onayı diliyle aynı).
    if (confirmDeleteAll) {
        // Sayı **silinecek** satırlar: süren bir indirmenin altından dosya çekilmiyor
        // (`DownloadRow.canDelete`), yani ona "silinecek" demek yalan olurdu.
        val count = rows?.count { it.canDelete } ?: 0
        AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            title = { Text("Tüm indirmeler silinsin mi?") },
            text = {
                Text(
                    "$count indirme ve dosyaları cihazdan silinecek. " +
                        "Süren bir indirme varsa önce iptal edilmeli. " +
                        "Bu işlem geri alınamaz; videolar yeniden indirilebilir.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteAll = false
                        scope.launch {
                            // Silme dosya sistemine dokunuyor: ana thread'de değil.
                            val deleted = withContext(Dispatchers.IO) { container.deleteAllDownloads() }
                            refresh++
                            snackbar.showSnackbar("$deleted indirme silindi")
                        }
                    },
                ) { Text("Sil") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteAll = false }) { Text("Vazgeç") }
            },
        )
    }

    // Tek satır onayı: kaydırma ve "Sil" düğmesi aynı diyaloğa çıkıyor — yanlışlıkla
    // kaydırma, yeniden indirme demek olmasın.
    deleteTarget?.let { row ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("İndirme silinsin mi?") },
            text = { Text("\"${row.title}\" cihazdan silinecek.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteTarget = null
                        scope.launch {
                            withContext(Dispatchers.IO) { container.deleteDownload(VideoId(row.videoId)) }
                            refresh++
                            snackbar.showSnackbar("\"${row.title}\" silindi")
                        }
                    },
                ) { Text("Sil") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Vazgeç") }
            },
        )
    }
}

/**
 * **İndirilenler** girişi: İzle başlığındaki 40 dp'lik dokunma alanı.
 *
 * Neden üst bar: beş sekme sabit (`AGENTS.md`) ve indirilen videoyu izlemek çocuğun
 * meşru isteği — "Ebeveyn" arkasına saklamak yanlış olurdu. Çevrimdışıyken feed'in
 * başlığı her hâlükârda çizildiği için giriş **her zaman** bir dokunuş uzakta.
 */
@Composable
internal fun EytbDownloadsEntry(onClick: () -> Unit) {
    // Metin değil simge: başlıkta arama alanı ve bütçe rozeti var, üçüncü bir etiket
    // (`İndirilenler`) dar ekranda başlığı sıkıştırırdı. Simgenin adı TalkBack'te.
    Box(
        modifier =
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onClick)
                .semantics { contentDescription = "İndirilenler" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = FlowGlyphs.DownloadDone,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.size(24.dp),
        )
    }
}

/** "İndirilen videolarda altyazı yok." — ticket 27'nin tek satırlık notu. */
@Composable
private fun DownloadSubtitleNote() {
    Text(
        text = "İndirilen videolarda altyazı yok.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

/**
 * Tarih etiketi — **tek biçim**: bugünse saat, başka gündeyse `gün.ay saat`
 * ([formatAttemptTime]). Saat kaynağı `container.now()` (güvenilir saat), cihaz saati değil.
 */
private fun downloadDateLabel(
    container: AppContainer,
    row: DownloadRow,
): String {
    val at = Instant.ofEpochMilli(row.dateMillis)
    return formatAttemptTime(at, container.now(), container.clock.zone)
}

/** Flow'un `MediaThumbnailDefaults.VideoWidth`'i: liste satırının sol görseli. */
private val DownloadThumbnailWidth = 152.dp

/**
 * Satır: solda görsel, sağda başlık · künye · durum + eylemler.
 *
 * ## Görsel neden **ağdan** değil
 *
 * İndirilenler sayfası çevrimdışı da açılmak zorunda; thumbnail'i ağdan istemek, uçak
 * modunda her satırı boş bırakırdı. Kayıtta thumbnail adresi **yok** ve `videoId`'den adres
 * **kurulmuyor** (ADR-0001; `:gate/ThumbnailTiers` dosya başlığı): kapının vermediği bir
 * adrese ikinci bir yol açmak olurdu. Bu yüzden yerel, boş bir yuva çiziliyor: kart zemini,
 * indirme glifi, süre rozeti. Satır "ne olduğunu" başlıkla söylüyor; görsel dekoratif.
 */
@Composable
private fun DownloadRowItem(
    row: DownloadRow,
    dateLabel: String,
    onOpen: () -> Unit,
    onCancel: () -> Unit,
    onStart: () -> Unit,
    onDelete: () -> Unit,
) {
    // Kaydırma yalnız gerçekten silinebilir satırda: süren bir indirmenin altından dosya
    // çekmek (`.part` yarışı) `DownloadRow.canDelete` ile kapalı.
    HistorySwipeToDelete(enabled = row.canDelete, onDelete = onDelete) {
        // İndirilenler satırı da **aynı** üreticiden geçiyor (ticket 68): başlık → kanal →
        // tarih → süre. Yalnız hazır satır tıklanabilir; orada düğüm tek ve Role.Button.
        // Süren bir işte satır tıklanabilir değil — "düğme" demek yalan olurdu, çocuklar okunur.
        val merged = row.status == DownloadStatus.READY
        val description = downloadRowDescription(row, dateLabel)
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (merged) {
                            Modifier.clickable(onClick = onOpen).cardSemantics(description)
                        } else {
                            // Tıklanabilir olmayan satır (sürüyor / sırada / hata): TalkBack
                            // başlık + künye + durumu **tek** düğümden okur. `cardSemantics`
                            // Role.Button der; burada düğme değil, düz satır.
                            Modifier.semantics { contentDescription = description }
                        },
                    ).padding(
                        horizontal = MediaRowDefaults.HorizontalPadding,
                        vertical = MediaRowDefaults.VerticalPadding,
                    ),
            horizontalArrangement = Arrangement.spacedBy(MediaRowDefaults.Spacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DownloadThumbnail(row)

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(MediaRowDefaults.TextSpacing),
            ) {
                Text(
                    text = row.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    // Künyede aynı başlık var: susturulmasa iki kez okunur (parity #18).
                    modifier = Modifier.cardContentHidden(),
                )
                val detail = DownloadRowText.detailText(row, dateLabel)
                if (detail.isNotBlank()) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.cardContentHidden(),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = DownloadRowText.stateText(row),
                        style = MaterialTheme.typography.labelMedium,
                        color = stateColor(row.status),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        // Durum satır künyesinde bir kez okunuyor; çocuk düğüm susturulur.
                        modifier = Modifier.weight(1f).cardContentHidden(),
                    )
                    when {
                        row.canCancel ->
                            RowAction(
                                "İptal",
                                onCancel,
                                downloadActionDescription(row.title, "İptal"),
                            )
                        row.canStart -> {
                            val label =
                                if (row.status == DownloadStatus.FAILED) "Yeniden dene" else "Devam et"
                            RowAction(label, onStart, downloadActionDescription(row.title, label))
                        }
                    }
                    if (row.canDelete) {
                        RowAction("Sil", onDelete, downloadActionDescription(row.title, "Sil"))
                    }
                }
            }
        }
    }
}

/**
 * Satırın **TalkBack künyesi** — başlık → kanal → tarih → süre → durum.
 *
 * Hazır satırda tıklanabilir düğüm, diğerlerinde düz satır bu metni yayar; başlık/künye
 * `cardContentHidden()` ile susturulduğu için cümle **bir kez** okunur. Durum da buraya
 * girdiğinden "İndirildi" / "İndiriliyor %42" / "Hata" konuşulur.
 */
internal fun downloadRowDescription(row: DownloadRow, dateLabel: String): String =
    listOf(
        cardCaption(
            title = row.title,
            channel = row.channelName,
            date = dateLabel,
            duration = formatDuration(row.durationSeconds),
        ),
        DownloadRowText.stateText(row),
    )
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(", ")

/** Satır eyleminin TalkBack adı: **hangi** indirmeye ne yapılacağını söyler. */
internal fun downloadActionDescription(title: String, label: String): String =
    when (label) {
        "İptal" -> "\"$title\" indirmesini iptal et"
        "Yeniden dene" -> "\"$title\" indirmesini yeniden dene"
        "Devam et" -> "\"$title\" indirmesini devam ettir"
        "Sil" -> "\"$title\" indirmesini sil"
        else -> "$title: $label"
    }

/** Satır eylemi — küçük metin düğmesi (48 dp dokunma hedefi korunuyor). */
@Composable
private fun RowAction(
    label: String,
    onClick: () -> Unit,
    description: String,
) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        modifier = Modifier.semantics { contentDescription = description },
    ) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** Durum rengi: `İndirildi` sakin, `İndiriliyor` vurgulu, `Hata` hata rengi. */
@Composable
private fun stateColor(status: DownloadStatus): Color =
    when (status) {
        DownloadStatus.READY -> MaterialTheme.colorScheme.onSurfaceVariant
        DownloadStatus.ACTIVE -> MaterialTheme.colorScheme.primary
        DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
        DownloadStatus.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
    }

/**
 * Yerel thumbnail yuvası: kart zemini + indirme glifi + süre rozeti.
 *
 * `VideoCardThumbnail` (kopyalanan kart bileşeni) yeniden kullanılıyor — 16:9, 16 dp köşe,
 * süre rozeti aynı yerden gelsin diye. `thumbnailUrl = null` bilinçli: yukarıdaki KDoc
 * "görsel neden ağdan değil".
 */
@Composable
private fun DownloadThumbnail(row: DownloadRow) {
    Box {
        VideoCardThumbnail(
            thumbnailUrl = null,
            durationSeconds = row.durationSeconds,
            watchProgress = null,
            width = DownloadThumbnailWidth,
            modifier = Modifier.padding(vertical = MediaRowDefaults.TextSpacing),
        )
        Icon(
            imageVector = if (row.status == DownloadStatus.READY) FlowGlyphs.DownloadDone else FlowGlyphs.Download,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier =
                Modifier
                    .align(Alignment.Center)
                    .size(28.dp)
                    .clip(RoundedCornerShape(4.dp)),
        )
    }
}
