/*
 * Kaynak: Flow (GPL-3.0), ui/components/home/ContinueWatchingShelf.kt
 *         ve ui/components/shared/FeedStrip.kt (şerit genişliği)
 * eytb'ye uyarlanmıştır: paket, veri modeli (`WatchRow`), özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.eytb.playback.WatchRow
import dev.eytb.policy.ChannelId
import dev.eytb.ui.flow.ui.components.shared.card.VideoCardThumbnail
import dev.eytb.ui.flow.ui.components.shared.card.cardCaption
import dev.eytb.ui.flow.ui.components.shared.card.cardContentHidden
import dev.eytb.ui.flow.ui.components.shared.card.cardSemantics
import dev.eytb.ui.flow.ui.components.shared.pressScale
import dev.eytb.ui.flow.ui.components.shared.thumbnailGradientOverlay

/*
 * Özellik çıkarımı — Flow'dan **kopyalanmayanlar** ve nedenleri:
 *
 * - Satırdaki `X` (geçmişten sil) ve "Tümünü gör" oku: hedefleri ticket 20'de geliyor;
 *   bugün çalışmayan bir düğme ölü koddur. Silme ticket 20'nin işi.
 * - `VideoCollaboratorResolver`, `distinctByNonBlankKeyOrSelf`, d-pad gezinmesi, başlıktaki
 *   `PlayCircle` ikonu: eytb'de ortak çalışan kanal, d-pad ve şerit ikonu yok.
 *
 * Uzun basma **var** (ticket 31): şerit kartı hızlı eylemler menüsünü açar. Ticket 12'de bu
 * satır "Flow'un menüsü paylaş ve dış bağlantı taşıyor" gerekçesiyle çıkarılmıştı; kopyalanan
 * menü artık **paylaşım taşımıyor** (yalnız pano + kapıdan indirme + kanal sayfası), o yüzden
 * yasak gerekçesi düştü ve ürün kararı (ticket 31 kabul kriteri) uzun basmayı istiyor.
 * Geçmiş **satırında** (Geçmiş sekmesi) uzun basma yok: geçmiş silmek ebeveynin işi.
 *
 * Geometri Flow'dan **birebir**: kart 350 dp tavanlı ve ekran genişliğinden türetilir
 * (`feedStripCardWidth`), LazyRow yan boşluğu 12 dp, kartlar arası 10 dp, başlık
 * `titleMedium` bold. Kart içi de Flow'un: thumbnail (16 dp köşe) + **kalan süre** rozeti +
 * 3 dp ilerleme + iki satır başlık + tek satır kanal adı.
 */

/** Kart genişliği tavanı; Flow'un `ContinueWatchingShelfDefaults.CardWidth` değeri. */
private val ShelfCardWidth: Dp = 350.dp

/**
 * Şerit başlığı — **tek kaynak** (`GLOSSARY.md`).
 *
 * Kavramın adı **yarıda kalan**'dır, UI etiketi **"Kaldığın yerden"**. "Tekrar izle" o
 * kavramın *sözlükteki başlığı*, bitmiş bir videoyu yeniden izleme terimi — şerit başlığı
 * olarak kullanılınca ekranda yanlış şeyi söylüyordu (cihazda görüldü 2026-12-14: şerit
 * "Tekrar izle" yazıyordu). Başlığı buradan başka yerde yazmak bu kararı ikiye böler.
 */
internal const val CONTINUE_WATCHING_TITLE = "Kaldığın yerden"

/**
 * Şerit kartı **kaydırdığı** genişlikten türetilir, sabitlenmez: telefonda bir kart + bir
 * sonrakinin ucu görünür, tablette aynı biçimde üç kart. Flow'un `feedStripCardWidth`'i;
 * `compactWidth` dalı çıkarıldı (eytb'de sabit genişlik isteyen bir şerit yok).
 */
internal fun stripCardWidth(availableWidth: Dp): Dp {
    val divisor = if (availableWidth < CompactStripWidth) COMPACT_STRIP_DIVISOR else WIDE_STRIP_DIVISOR
    return (availableWidth / divisor).coerceIn(StripCardMinWidth, StripCardMaxWidth)
}

private const val COMPACT_STRIP_DIVISOR = 1.3f
private const val WIDE_STRIP_DIVISOR = 2.6f
private val CompactStripWidth = 600.dp
private val StripCardMinWidth = 260.dp
private val StripCardMaxWidth = 380.dp

/**
 * **"Kaldığın yerden"** (kavram: **yarıda kalan**) — otomatik oynatmanın **yerine** geçen şerit
 * (ticket 12). Başlık [CONTINUE_WATCHING_TITLE]'dan gelir.
 *
 * Neden autoplay değil: "sıradaki video" üretmek, izin verilmeyen bir videoya giden en kolay
 * yol olurdu. Bu şerit yalnız **geriye** bakar: çocuğun kendi bıraktığı yerler, allowlist
 * içinden. Kaydırılacak bir şey verir, yeni içerik keşfi vermez.
 *
 * Boşsa hiçbir şey çizilmez (yer kaplamaz). Süzme **burada değil**:
 * `AppContainer.continueWatching` → `dev.eytb.playback.continueWatching`, çünkü ikinci bir
 * filtre yolu ADR-0001'i atlatan bir yoldur.
 */
@Composable
internal fun ContinueWatchingShelf(
    rows: List<WatchRow>,
    channelName: (ChannelId) -> String?,
    onOpen: (videoId: String, title: String) -> Unit,
    /** Uzun basma: hızlı eylemler menüsü (ticket 31). `null` = şerit yalnız tıklanır. */
    onLongClick: ((WatchRow) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (rows.isEmpty()) return

    Column(modifier = modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = CONTINUE_WATCHING_TITLE,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val cardWidth = stripCardWidth(maxWidth).coerceAtMost(ShelfCardWidth)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(rows, key = { it.video.value }) { row ->
                    ContinueWatchingCard(
                        row = row,
                        channelName = channelName(row.channel),
                        cardWidth = cardWidth,
                        onClick = { onOpen(row.video.value, row.title) },
                        onLongClick = onLongClick?.let { long -> { long(row) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun ContinueWatchingCard(
    row: WatchRow,
    channelName: String?,
    cardWidth: Dp,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    // Rozet Flow'daki gibi **kalan** süreyi yazar: çocuğun sorusu "ne kadar kaldı".
    val remainingSeconds = ((row.durationMs - row.positionMs).coerceAtLeast(0L)) / 1000L
    // Künye **tek** metin (parity #18): başlık → kanal → kalan süre. Bugün aynı bilgi
    // thumbnail'ın `contentDescription`'ında ve altındaki iki satırda **iki kez** okunuyordu.
    val caption =
        cardCaption(
            title = row.title,
            channel = channelName,
            duration = "kalan ${formatDuration(remainingSeconds)}",
        )

    Column(
        modifier =
            Modifier
                .width(cardWidth)
                .pressScale(interaction, pressedScale = 0.98f)
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    onLongClick = onLongClick,
                    onClick = onClick,
                )
                .cardSemantics(caption),
    ) {
        VideoCardThumbnail(
            thumbnailUrl = watchThumbnailUrl(row.video.value),
            durationSeconds = remainingSeconds,
            watchProgress = row.fraction,
            // Şeritte köşe `shapes.medium` (12 dp): 350 dp'lik bir kartta 16 dp köşe
            // Flow'un ölçüsünden sapıyordu.
            cornerRadius = 12.dp,
            // Dekoratif: künye kartın tek düğümünde.
            // Gradyan örtü: kalan süre rozeti açık karelerde okunmuyordu.
            modifier = Modifier.fillMaxWidth().thumbnailGradientOverlay(),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = row.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.cardContentHidden(),
        )
        if (!channelName.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = channelName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.cardContentHidden(),
            )
        }
    }
}

/**
 * Thumbnail **saklanmaz**, `videoId`'den türetilir (Flow'un `ThumbnailUrlResolver`'ı).
 *
 * Gerekçe: yazma anında elimizde thumbnail yok — `VideoStreams` onu taşımıyor. İkinci bir
 * kopya tutmak yalnız bayat bir kopya riski olurdu. `hqdefault` seçildi, `hq720` değil:
 * her videoda var.
 *
 * Bu bir **görsel** adrestir, içerik adresi değil: buradan hiçbir video oynatılmaz, oynatma
 * yolu tek (kapı). Host extractor'ın kullandığı host'un aynısı (`i.ytimg.com/vi/<id>/`).
 */
internal fun watchThumbnailUrl(videoId: String): String =
    "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
