package dev.eytb

import dev.eytb.ui.flow.ui.components.shared.ImageDiskCache
import java.io.File
import java.nio.file.Files
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Disk LRU görsel önbelleği + decode örnekleme hesabı — saf JVM. */
class ImageDiskCacheTest {

    private fun tempDir(): File = Files.createTempDirectory("img-cache").toFile()

    @Test
    fun `yazilan bayt ayni url ile okunur, olmayan url null`() {
        val dir = tempDir()
        val cache = ImageDiskCache(dir)
        assertNull(cache.read("https://i.ytimg.com/vi/x/hq.jpg"))
        val bytes = byteArrayOf(1, 2, 3, 4, 5)
        cache.write("https://i.ytimg.com/vi/x/hq.jpg", bytes)
        assertArrayEquals(bytes, cache.read("https://i.ytimg.com/vi/x/hq.jpg"))
        assertNull(cache.read("https://i.ytimg.com/vi/other/hq.jpg"))
    }

    @Test
    fun `dosya adi url degil url ozetidir ve ayni url ayni anahtari alir`() {
        val dir = tempDir()
        val cache = ImageDiskCache(dir)
        val url = "https://i.ytimg.com/vi/abc/secret-name.jpg"
        cache.write(url, byteArrayOf(9))
        val files = dir.listFiles()!!.filter { it.name.endsWith(".img") }
        assertEquals(1, files.size)
        assertFalse(files[0].name.contains("secret"))
        assertEquals(cache.key(url), cache.key(url))
        assertTrue(cache.key(url).length == 64)
    }

    @Test
    fun `boyut siniri asilinca en eski dosyalar silinir`() {
        val dir = tempDir()
        // 10 bayt sinir, her dosya 4 bayt → en fazla 2 dosya kalır.
        val cache = ImageDiskCache(dir, maxBytes = 10)
        val base = 1_700_000_000_000L
        cache.write("u1", ByteArray(4))
        cache.fileFor("u1").setLastModified(base)
        cache.write("u2", ByteArray(4))
        cache.fileFor("u2").setLastModified(base + 1_000)
        cache.write("u3", ByteArray(4))
        cache.fileFor("u3").setLastModified(base + 2_000)
        cache.evictIfNeeded()
        // Toplam 12 > 10 → en eski (u1) silinir; kalan 8 ≤ 10.
        assertFalse(cache.fileFor("u1").exists())
        assertTrue(cache.fileFor("u2").exists())
        assertTrue(cache.fileFor("u3").exists())
    }

    @Test
    fun `ayni url yeniden yazilinca tek dosya kalir`() {
        val dir = tempDir()
        val cache = ImageDiskCache(dir)
        cache.write("u", byteArrayOf(1))
        cache.write("u", byteArrayOf(2, 3))
        assertEquals(1, dir.listFiles()!!.count { it.name.endsWith(".img") })
        assertArrayEquals(byteArrayOf(2, 3), cache.read("u"))
    }

    @Test
    fun `decode ornekleme boyutu en buyuk kenari 720ye indirir`() {
        assertEquals(1, ImageDiskCache.sampleSizeFor(480, 360))
        assertEquals(2, ImageDiskCache.sampleSizeFor(1280, 720))
        assertEquals(4, ImageDiskCache.sampleSizeFor(1920, 1080))
        assertEquals(8, ImageDiskCache.sampleSizeFor(3840, 2160))
        assertEquals(1, ImageDiskCache.sampleSizeFor(720, 405))
    }
}
