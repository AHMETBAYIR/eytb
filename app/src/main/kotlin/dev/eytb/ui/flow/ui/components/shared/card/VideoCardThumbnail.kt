/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/shared/card/VideoCardThumbnail.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared.card

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.eytb.formatDuration
import dev.eytb.ui.flow.ui.components.shared.MediaTextBadge
import dev.eytb.ui.flow.ui.components.shared.RemoteImage
import dev.eytb.ui.flow.ui.components.shared.ThumbnailWatchProgress

/*
 * Özellik çıkarımı: Flow'un `MediaThumbnail`'i Coil + `videoId` tabanlı YouTube kare
 * çözümleme + DeArrow arka planı + hatırlatma/yaklaşan rozetleri içeriyor. eytb'de görsel
 * yükleyici bağımlılığı yok (Coil eklenmedi): yükleme tek yerden, [RemoteImage] üzerinden
 * yapılır.
 *
 * Kalanlar birebir Flow'un yerleşimi: 16:9, köşe `MaterialTheme.shapes.large` (=16 dp),
 * sağ altta süre rozeti 8 dp içeride, alt kenarda 3 dp izleme ilerlemesi.
 */

private val BadgePadding = 8.dp
private const val THUMBNAIL_ASPECT = 16f / 9f

/**
 * A card's thumbnail: the 16:9 still, the duration badge and the watch-progress bar.
 *
 * The image is decorative because the card's title already names the video.
 *
 * [width] `null` = kart gibi tam genişlik (feed, kanal sayfası). Sabit genişlik, **liste
 * satırı**nın 152 dp'lik küçük görseli için: aynı çizim iki yerde ayrı yazılmasın diye
 * parametre eklendi (Flow'un `width: Dp` parametresinin eytb'deki karşılığı — kaynakta
 * zorunluydu, burada varsayılanı tam genişlik).
 */
@Composable
internal fun VideoCardThumbnail(
    thumbnailUrl: String?,
    durationSeconds: Long,
    watchProgress: Float?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    width: Dp? = null,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier =
            modifier
                .then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
                .aspectRatio(THUMBNAIL_ASPECT)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        RemoteImage(
            url = thumbnailUrl,
            contentDescription = contentDescription,
            modifier = Modifier.fillMaxSize(),
        )

        MediaTextBadge(
            text = formatDuration(durationSeconds),
            modifier = Modifier.padding(BadgePadding).align(Alignment.BottomEnd),
        )

        ThumbnailWatchProgress(
            progress = watchProgress,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}
