/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/shared/card/MediaVideoCard.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared.card

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.eytb.gate.VideoSummary

/*
 * Özellik çıkarımı: Flow'daki `VideoCardLayout.Row` (yan yana), `VideoCardDensity` (3 sütun
 * yoğun kart), `FeedCardSpec` (ızgara planı), `reason`/`whyShown` (öneri gerekçesi) ve
 * `VideoCardDefaults.AvatarSize` çıkarıldı — eytb'de tek sütun, tek yoğunluk, avatar yok.
 * `Video` → `VideoSummary` eşlemesi: id, başlık, kanal, süre, thumbnail, izleme ilerlemesi.
 * Görüntüleme, beğeni, yorum, co-watch, oynatma listesi ve indirme durumu **yok**.
 */

object VideoCardDefaults {
    /** The card's side inset, and the gap between its thumbnail and text. */
    val Inset: Dp = 12.dp

    /**
     * A **dense** (grid) card's side inset: two of them make the 8 dp gap between thumbnails
     * (`FW MediaVideoCard.kt:37`) — kopyalandı, sayı Flow'dan.
     */
    val DenseInset: Dp = 4.dp

    /** The gap above and below a card's content — Flow's 8 dp row rhythm. */
    val RowVerticalPadding: Dp = 8.dp

    /** The gap between a stacked card's title and the line under it. */
    val StackedTextSpacing: Dp = 6.dp

    /** Yoğun kartta başlık–künye arası: `FW VideoCardStacked.kt` `DenseTextSpacing`. */
    val DenseTextSpacing: Dp = 2.dp

    /** Yoğun kartta künyenin üstündeki boşluk: `FW VideoCardStacked.kt` `DenseDetailsTopPadding`. */
    val DenseDetailsTopPadding: Dp = 6.dp
}

/**
 * One video as a card. Every screen that lists videos draws them through here, so a video looks
 * and behaves the same wherever it appears.
 *
 * `channelName`, `uploadedLabel` and `watchProgress` come from the app, not from [VideoSummary]:
 * the gate's summary carries ids, the title, the duration, the thumbnail and the publication
 * instant only; the label is a rendering of that instant against the current time
 * ([dev.eytb.gate.uploadedAtText]) and the resume position belongs to the playback layer.
 *
 * `uploadedLabel` was added for ticket 19: a channel page lists one channel's videos, so the
 * channel name is redundant there and the *date* is the useful second line. The feed still
 * passes `null` for it (its metadata line is `channel · date` once ticket 13 lands).
 *
 * `trailing` eklendi (ticket 21): akışta "listeye ekle" için **görünür** bir yol gerekiyor
 * ve künye satırını çizen tek yer bu kart. Varsayılanı `null`, yani diğer çağrı yerleri
 * değişmiyor.
 *
 * `dense` eklendi (ticket 17): ızgara düzeni iki sütuna sığsın diye Flow'un yoğun kartı —
 * yan iç boşluk 12→4 dp, başlık `cardTitleSmall`, künye 1 satır, thumbnail köşesi 12 dp.
 * Varsayılan `false` = bugünkü liste görünümü; kararı çağıran veriyor (`EytbRoot`),
 * kart kendi kendine "hangi düzen" sorusunu sormuyor.
 *
 * `onLongClick` eklendi (ticket 31): uzun basma hızlı eylemler menüsünü açar. Varsayılanı
 * `null`, yani menüsü olmayan yüzeyler (ör. arama sonucu) değişmiyor.
 */
@Composable
fun MediaVideoCard(
    video: VideoSummary,
    channelName: String?,
    watchProgress: Float?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    uploadedLabel: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    dense: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    VideoCardStacked(
        video = video,
        channelName = channelName,
        uploadedLabel = uploadedLabel,
        watchProgress = watchProgress,
        onClick = onClick,
        modifier = modifier,
        contentDescription = contentDescription,
        trailing = trailing,
        dense = dense,
        onLongClick = onLongClick,
    )
}
