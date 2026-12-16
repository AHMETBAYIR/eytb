package dev.eytb

import java.io.File
import java.nio.file.Files
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Player JS dosya deposu (cross-launch cold-start) — saf JVM. */
class FilePlayerJsStoreTest {

    private fun tempDir(): File = Files.createTempDirectory("playerjs-store").toFile()

    @Test
    fun `yazilan player js ayni anahtarla okunur, olmayan anahtar null`() {
        val dir = tempDir()
        val store = FilePlayerJsStore(dir)
        assertNull(store.load("abc-player_ias"))
        store.save("abc-player_ias", "var player = 1;")
        assertEquals("var player = 1;", store.load("abc-player_ias"))
        assertNull(store.load("abc-player_es6"))
    }

    @Test
    fun `en fazla iki dosya tutulur, en eski elenir, tmp kalmaz`() {
        val dir = tempDir()
        val store = FilePlayerJsStore(dir, maxFiles = 2)
        val base = 1_700_000_000_000L
        store.save("a", "A")
        File(dir, dir.listFiles()!!.single { it.name.endsWith(".js") }.name).setLastModified(base)
        store.save("b", "B")
        dir.listFiles()!!.single { it.name.endsWith(".js") && it.readText() == "B" }.setLastModified(base + 1_000)
        store.save("c", "C")
        dir.listFiles()!!.single { it.name.endsWith(".js") && it.readText() == "C" }.setLastModified(base + 2_000)
        store.save("d", "D") // trim tetiklenir: a ve b elenir
        dir.listFiles()!!.single { it.name.endsWith(".js") && it.readText() == "D" }.setLastModified(base + 3_000)
        val left = dir.listFiles()!!.filter { it.name.endsWith(".js") }
        assertEquals(2, left.size)
        assertEquals(setOf("C", "D"), left.map { it.readText() }.toSet())
        assertEquals("C", store.load("c"))
        assertEquals("D", store.load("d"))
        assertNull(store.load("a"))
        assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test
    fun `bos ve bozuk dosya yok sayilir`() {
        val dir = tempDir()
        val store = FilePlayerJsStore(dir)
        store.save("k", "")
        assertNull(store.load("k"))
        store.save("k", "var x = 1;")
        val file = dir.listFiles()!!.single { it.name.endsWith(".js") }
        file.writeBytes(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00, 0x01))
        assertNull(store.load("k"), "geçersiz UTF-8/NUL bozuk dosya yok sayılmalı")
        // Okunamayan (dizin) yolu da istisna fırlatmaz.
        assertNull(FilePlayerJsStore(File(dir, "not-a-dir"), maxFiles = 1).load("k"))
    }

    @Test
    fun `dosya adi anahtarin sha256sidir, anahtar diskte gorunmez`() {
        val dir = tempDir()
        val store = FilePlayerJsStore(dir)
        store.save("https://www.youtube.com/s/player/secret/base.js", "x")
        val file = dir.listFiles()!!.single()
        assertFalse(file.name.contains("secret"))
        assertEquals(64 + ".js".length, file.name.length)
        assertTrue(file.name.endsWith(".js"))
    }
}
