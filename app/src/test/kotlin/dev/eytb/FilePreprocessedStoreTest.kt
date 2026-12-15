package dev.eytb

import java.io.File
import java.nio.file.Files
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** `preprocessed_player` dosya deposu (ADR-0027) — saf JVM. */
class FilePreprocessedStoreTest {

    private fun tempDir(): File = Files.createTempDirectory("preproc-store").toFile()

    @Test
    fun `yazilan blob ayni anahtarla okunur, olmayan anahtar null`() {
        val dir = tempDir()
        val store = FilePreprocessedStore(dir)
        assertNull(store.load("k1"))
        store.save("k1", "PREPROCESSED_BLOB")
        assertEquals("PREPROCESSED_BLOB", store.load("k1"))
        assertNull(store.load("k2"))
    }

    @Test
    fun `en fazla iki dosya tutulur, en eski elenir`() {
        val dir = tempDir()
        val store = FilePreprocessedStore(dir, maxFiles = 2)
        val base = 1_700_000_000_000L
        store.save("a", "A")
        File(dir, "a.js").setLastModified(base)
        store.save("b", "B")
        File(dir, "b.js").setLastModified(base + 1_000)
        store.save("c", "C")
        File(dir, "c.js").setLastModified(base + 2_000)
        store.save("d", "D") // trim tetiklenir
        File(dir, "d.js").setLastModified(base + 3_000)
        val left = dir.listFiles()!!.filter { it.name.endsWith(".js") }.map { it.name }.sorted()
        assertEquals(listOf("c.js", "d.js"), left)
        assertEquals("C", store.load("c"))
        assertEquals("D", store.load("d"))
        assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test
    fun `bos blob yuklenmez`() {
        val dir = tempDir()
        val store = FilePreprocessedStore(dir)
        store.save("k", "")
        assertNull(store.load("k"))
    }
}
