package dev.eytb.ui.flow.ui.components.shared

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Ağdan görsel indiren **tek** yer — Flow'daki `AsyncImage` (Coil) çağrılarının eytb'deki
 * karşılığı.
 *
 * eytb'ye görsel yükleyici bağımlılığı (Coil) eklenmedi: ihtiyaç birkaç küçük bitmap
 * (thumbnail, kanal avatarı). `HttpURLConnection` + `BitmapFactory` + küçük bir LRU yeterli.
 *
 * Hata **sessizdir**: bir görselin yüklenememesi yüzünden liste düşmez, boş yüzey kalır.
 * Bu, çevrimdışı davranışının görsel yarısıdır (ticket 19: "liste çevrimdışıyken de açılır").
 */
private val imageCache = LruCache<String, ImageBitmap>(48)

@Composable
internal fun RemoteImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    onError: (() -> Unit)? = null,
) {
    var bitmap by remember(url) { mutableStateOf(url?.let(imageCache::get)) }

    LaunchedEffect(url) {
        if (url.isNullOrBlank() || bitmap != null) return@LaunchedEffect
        val decoded =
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
                }.getOrNull()
            }
        bitmap = decoded
        // Hata sessizdir (boş yüzey) ama çağıran **bilebilir**: kanal avatarı düşük
        // çözünürlükle bir kez daha deniyor (`ChannelAvatar`), thumbnail denemiyor.
        if (decoded == null) onError?.invoke() else imageCache.put(url, decoded)
    }

    val current = bitmap
    if (current != null) {
        Image(
            bitmap = current,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier,
        )
    }
}
