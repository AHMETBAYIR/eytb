/*
 * eytb — GPL-3.0.
 */
package dev.eytb.ui.flow.ui.components.shared

import java.io.File
import java.security.MessageDigest

/**
 * Görsel (thumbnail/avatar) **disk LRU önbelleği** — saf `java.io`, JVM testli.
 *
 * Neden: `RemoteImage` yalnız 48 bitmap'lik bellek LRU'su tutuyordu; feed'de aşağı kaydırıp
 * geri dönünce (ya da süreç yeniden başlayınca) thumbnail'ler **yeniden ağdan** iniyordu.
 * Disk dosya adı URL'nin sha256'sıdır (URL diskte görünmez, gizlilik aynı). Toplam boyut
 * `maxBytes`'ı aşınca en eski `lastModified`'lı dosyalar silinir; okuma dokunur (son kullanım).
 *
 * Hata sessizdir: disk okuma/yazma başarısız olursa ağdan tazeleme yine çalışır.
 */
internal class ImageDiskCache(
    private val dir: File,
    private val maxBytes: Long = MAX_BYTES,
) {
    fun key(url: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(url.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun fileFor(url: String): File = File(dir, key(url) + ".img")

    /** Diskte varsa baytlar döner ve dosyaya dokunur (LRU son kullanım). */
    fun read(url: String): ByteArray? {
        val file = fileFor(url)
        if (!file.isFile) return null
        return runCatching {
            val bytes = file.readBytes()
            file.setLastModified(System.currentTimeMillis())
            bytes
        }.getOrNull()
    }

    /** Baytları yazar (atomik: `.tmp` → rename) ve gerekirse LRU tahliyesi yapar. */
    fun write(url: String, bytes: ByteArray) {
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, key(url) + ".tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(fileFor(url))) {
                fileFor(url).writeBytes(bytes)
                tmp.delete()
            }
            evictIfNeeded()
        }
    }

    internal fun evictIfNeeded() {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".img") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        for (old in files.sortedBy { it.lastModified() }) {
            if (total <= maxBytes) break
            val len = old.length()
            if (old.delete()) total -= len
        }
    }

    companion object {
        /** 16 MB — birkaç yüz thumbnail'a yeter, önbellek temizliğini küçük tutar. */
        const val MAX_BYTES: Long = 16L * 1024 * 1024

        /** Decode hedefi: en büyük kenar bu değeri aşarsa `inSampleSize` 2'nin kuvvetleriyle artar. */
        const val MAX_DECODE_DIMENSION: Int = 720

        /** `bytes` için `inSampleSize` (2'nin kuvveti) — en büyük kenar ≤ [maxDimension]. */
        fun sampleSizeFor(width: Int, height: Int, maxDimension: Int = MAX_DECODE_DIMENSION): Int {
            val largest = maxOf(width, height)
            var sample = 1
            while (largest / sample > maxDimension) sample *= 2
            return sample
        }
    }
}
