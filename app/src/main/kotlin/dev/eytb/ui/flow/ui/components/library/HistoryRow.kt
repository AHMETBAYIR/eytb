/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/library/HistoryComponents.kt
 *         (bölüm başlığı + satır gövdesi) ve ui/components/shared/MediaRow.kt
 * eytb'ye uyarlanmıştır: paket, veri modeli (`WatchRow`), özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.library

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.eytb.formatDuration
import dev.eytb.formatDuration
import dev.eytb.playback.WatchRow
import dev.eytb.ui.flow.ui.components.shared.MediaRow
import dev.eytb.ui.flow.ui.components.shared.MediaRowDefaults
import dev.eytb.ui.flow.ui.components.shared.card.cardCaption
import dev.eytb.ui.flow.ui.components.shared.card.VideoCardThumbnail

/*
 * Özellik çıkarımı (ADR-0005 kural 1) — Flow'un `HistoryEntryRow`'undan **çıkarılanlar**:
 *
 * - `musicQueue` + `onMusicClick`: eytb'de müzik kuyruğu yok, ve kuyruk "sıradaki" üretir
 *   (ticket 20: geçmiş öneri motoru değildir).
 * - `onShortsQueue` / `ShortsHistoryRow` / `MediaShortCard`: dikey shorts akışı kapsam dışı
 *   (`spec §Kapsam dışı`), ve shorts satırı yatay bir şerit = gezinme yüzeyi.
 * - `LibraryMediaListRow` + `VideoQuickActionsBottomSheet`: sheet'in içinde **paylaş** ve
 *   "linki kopyala" var (`utils.youtubeWatchUrl`) — uygulama dışına çıkan canlı bir yol.
 *   ADR-0001'in tek filtresi tam olarak bu: izin verilmeyen bir videoya yol açan özellik
 *   kopyalanmaz. Satır bu yüzden kendi silmesini yapıyor, paylaşma yuvası yok.
 * - `HistoryFilterRow` (içerik türü / sıralama / yıl süzgeci) ve arama alanı: ikinci bir
 *   arama yolu (ticket 06'nın işi) ve karar verilmemiş süzgeçler; burada **yok**.
 * - `isMusic`, `durationSeconds`, `thumbnailWidth` parametreleri: satır tek tür video.
 *
 * **Korunanlar** Flow'dan birebir: satır yerleşimi (`MediaRow`), 2 satır başlık, kanal adı,
 * süre rozeti + 3 dp ilerleme (thumbnail bileşeni), bölüm başlığı tipografisi
 * (`titleMedium` SemiBold, 16 dp yatay / 12 dp dikey boşluk).
 */

/** Flow'un `MediaThumbnailDefaults.VideoWidth` değeri: liste satırının sol görseli. */
internal val HistoryThumbnailWidth: Dp = 152.dp

/**
 * Bir **bölüm başlığı** — "Devam et" / "Daha önce izlenenler".
 *
 * Flow'un `HistorySectionHeader`'ı tarih grupları için ("Bugün", "Dün", "Salı"); eytb'de
 * gruplama **iki bölüm**: yarıda kalanlar ve geri kalan. Tarih gruplaması bilinçli olarak
 * kopyalanmadı: satır zaten "3 gün önce izlendi" diyor, ikinci bir tarih ekseni listeyi
 * iki kez bölerdi.
 */
@Composable
internal fun HistorySectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

/**
 * Tek geçmiş satırı: solda küçük thumbnail (süre rozeti + ilerleme), 2 satır başlık,
 * "kanal · 3 gün önce izlendi".
 *
 * [dimmed] bitmiş satırlar için: listede **kalır** (ticket: "bitirilmişler altta, soluk")
 * ama başlanmamış gibi okunmaz. `alpha` yalnız çizimi etkiler; TalkBack aynı içeriği okur.
 *
 * [watchedLabel] çağırandan gelir (`uploadedAtText` + " izlendi"): "3 gün önce" metninin
 * tek kaynağı `:gate`'deki ölçülmüş yardımcı, burada ikinci bir biçimlendirme yazılmıyor.
 */
@Composable
internal fun HistoryRow(
    row: WatchRow,
    channelName: String?,
    watchedLabel: String,
    thumbnailUrl: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
) {
    val supporting = listOfNotNull(channelName?.takeIf { it.isNotBlank() }, watchedLabel)
        .joinToString(dev.eytb.DOT)

    // Rozet **kalan** süreyi yazar ("ne kadar kaldı" çocuğun sorusu). Bitmiş satırda kalan
    // `0`'dır: orada toplam süre yazılıyor, yoksa her bitmiş satırın köşesinde `--:--`
    // dururdu (ekranda ölçüldü — ilk sürümde tam bu oldu).
    val remainingMs = (row.durationMs - row.positionMs).coerceAtLeast(0L)
    val badgeSeconds = (if (remainingMs > 0L) remainingMs else row.durationMs) / 1000L

    MediaRow(
        title = row.title.ifBlank { row.video.value },
        modifier = modifier.graphicsLayer { alpha = if (dimmed) DIMMED_ALPHA else 1f },
        subtitle = supporting,
        // Geçmiş satırı da **aynı** üreticiden geçiyor (ticket 68): başlık → kanal → tarih →
        // süre. Rozet kalan süreyi yazdığı için künye de onu söyler; görsel ile konuşulan
        // çelişmesin.
        contentDescription =
            cardCaption(
                title = row.title.ifBlank { row.video.value },
                channel = channelName,
                date = watchedLabel,
                duration = formatDuration(badgeSeconds),
            ),
        onClick = onClick,
        onLongClick = onLongClick,
        thumbnail = {
            VideoCardThumbnail(
                thumbnailUrl = thumbnailUrl,
                durationSeconds = badgeSeconds,
                watchProgress = row.fraction,
                // Görsel dekoratif (parity #18): satır başlığı ve süre rozeti zaten okunur,
                // görsel de aynı künyeyi söylüyordu — TalkBack iki kez okuyordu.
                width = HistoryThumbnailWidth,
                modifier = Modifier.padding(vertical = MediaRowDefaults.TextSpacing),
            )
        },
    )
}

/** Bitmiş satırın solukluğu: okunur kalır, öne çıkmaz. */
private const val DIMMED_ALPHA = 0.55f
