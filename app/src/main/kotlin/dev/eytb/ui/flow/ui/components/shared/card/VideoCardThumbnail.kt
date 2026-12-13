/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/shared/card/VideoCardThumbnail.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared.card

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import dev.eytb.formatDuration
import dev.eytb.ui.flow.ui.components.shared.MediaTextBadge
import dev.eytb.ui.flow.ui.components.shared.ThumbnailWatchProgress
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * Özellik çıkarımı: Flow'un `MediaThumbnail`'i Coil + `videoId` tabanlı YouTube kare
 * çözümleme + DeArrow arka planı + hatırlatma/yaklaşan rozetleri içeriyor. eytb'de görsel
 * yükleyici bağımlılığı yok (Coil eklenmedi): 16:9 bir bitmapten ibaret tek ihtiyaç için
 * `HttpURLConnection` + `BitmapFactory` yeterli (aynı yaklaşım `ParentScreen.ChannelAvatar`).
 *
 * Kalanlar birebir Flow'un yerleşimi: 16:9, köşe `MaterialTheme.shapes.large` (=16 dp),
 * sağ altta süre rozeti 8 dp içeride, alt kenarda 3 dp izleme ilerlemesi.
 */

private val BadgePadding = 8.dp
private const val THUMBNAIL_ASPECT = 16f / 9f

/** Thumbnails are small and repeat while scrolling; 48 entries is a few MB at most. */
private val thumbnailCache = LruCache<String, androidx.compose.ui.graphics.ImageBitmap>(48)

/**
 * A card's thumbnail: the 16:9 still, the duration badge and the watch-progress bar.
 *
 * The image is decorative because the card's title already names the video.
 */
@Composable
internal fun VideoCardThumbnail(
    thumbnailUrl: String?,
    durationSeconds: Long,
    watchProgress: Float?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .aspectRatio(THUMBNAIL_ASPECT)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        RemoteThumbnail(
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

/**
 * Flow'un `AsyncImage` çağrısının yerine geçen tek loader: ağdan indir, bellekte tut.
 * Hata sessizdir (boş yüzey kalır) — bir thumbnail yüzünden feed düşmez.
 */
@Composable
private fun RemoteThumbnail(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    var bitmap by remember(url) { mutableStateOf(url?.let(thumbnailCache::get)) }

    LaunchedEffect(url) {
        if (url.isNullOrBlank() || bitmap != null) return@LaunchedEffect
        bitmap =
            withContext(Dispatchers.IO) {
                runCatching {
                    val connection =
                        (URL(url).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 8_000
                            readTimeout = 8_000
                            instanceFollowRedirects = true
                        }
                    connection.inputStream.use { stream ->
                        BitmapFactory.decodeStream(stream)?.asImageBitmap()
                    }
                }.getOrNull()?.also { thumbnailCache.put(url, it) }
            }
    }

    val current = bitmap
    if (current != null) {
        Image(
            bitmap = current,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    }
}
