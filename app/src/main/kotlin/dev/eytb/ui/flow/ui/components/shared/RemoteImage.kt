package dev.eytb.ui.flow.ui.components.shared

import android.graphics.BitmapFactory
import android.util.Log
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
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import java.io.File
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
// Bellek LRU'su **bitmap baytına göre** sınırlı (24 MB): 48 * 1280x720 ARGB ≈ 170 MB'a kadar
// çıkabiliyordu. Küçük thumbnail'lar (480x360) ~0.7 MB; 24 MB onlarca kart demek.
private val imageCache =
    object : LruCache<String, ImageBitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.asAndroidBitmap().allocationByteCount / 1024).coerceAtLeast(1)
    }

/** Disk önbelleği süreç başına tek (uygulama `cacheDir`'ı; sistem gerekirse temizler). */
@Volatile private var diskCache: ImageDiskCache? = null

private fun diskCacheFor(baseDir: File): ImageDiskCache =
    diskCache ?: ImageDiskCache(File(baseDir, "remote-image-cache")).also { diskCache = it }

/**
 * Baytlardan küçültülmüş bitmap: en büyük kenar [ImageDiskCache.MAX_DECODE_DIMENSION]'ı
 * aşarsa `inSampleSize` 2'nin kuvvetiyle artar (1280px → 640px; bellek 4× azalır).
 */
private fun decodeThumbnail(bytes: ByteArray): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val sample =
        ImageDiskCache.sampleSizeFor(
            bounds.outWidth.coerceAtLeast(1),
            bounds.outHeight.coerceAtLeast(1),
        )
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}

@Composable
internal fun RemoteImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    onError: (() -> Unit)? = null,
) {
    var bitmap by remember(url) { mutableStateOf(url?.let(imageCache::get)) }
    val context = LocalContext.current.applicationContext

    LaunchedEffect(url) {
        if (url.isNullOrBlank() || bitmap != null) return@LaunchedEffect
        val (decoded, fromDisk) =
            withContext(Dispatchers.IO) {
                val cache = diskCacheFor(context.cacheDir)
                // 1) Disk (LRU): süreç yeniden başlasa / kart geri gelse bile ağa çıkmaz.
                val cachedBytes = cache.read(url)
                val cached = cachedBytes?.let(::decodeThumbnail)
                if (cached != null) {
                    return@withContext cached to true
                }
                // 2) Ağ: baytları indir → diske yaz → küçülterek decode et.
                val fresh =
                    runCatching {
                        val connection =
                            (URL(url).openConnection() as HttpURLConnection).apply {
                                connectTimeout = 8_000
                                readTimeout = 8_000
                                instanceFollowRedirects = true
                            }
                        connection.inputStream.use { it.readBytes() }
                    }.getOrNull()
                if (fresh == null) {
                    null to false
                } else {
                    cache.write(url, fresh)
                    decodeThumbnail(fresh) to false
                }
            }
        bitmap = decoded
        // Hata sessizdir (boş yüzey) ama çağıran **bilebilir**: kanal avatarı düşük
        // çözünürlükle bir kez daha deniyor (`ChannelAvatar`), thumbnail denemiyor.
        if (decoded == null) onError?.invoke() else imageCache.put(url, decoded)
        // Ölçüm izi (URL yok, yalnız kaynak): `adb logcat -d | grep EytbThumb`.
        if (decoded != null) Log.d("EytbThumb", if (fromDisk) "kaynak=disk" else "kaynak=ag")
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
