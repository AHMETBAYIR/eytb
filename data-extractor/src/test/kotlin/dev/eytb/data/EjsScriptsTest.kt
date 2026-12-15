package dev.eytb.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.StringReader
import java.security.MessageDigest
import java.util.Properties

/**
 * yt-dlp-ejs çözücü scriptlerinin bütünlük kaydı: [UPSTREAM.txt] içindeki sürüm ve sha256
 * değerleri kaynak dosyalarla eşleşmeli. Scriptler yanlışlıkla/elle değiştirilirse test kırmızı
 * olur; bilinçli güncellemede `UPSTREAM.txt` da güncellenir (yordam dosyanın başında).
 */
class EjsScriptsTest {

    private fun resource(name: String): ByteArray =
        EjsScriptsTest::class.java.getResourceAsStream("/dev/eytb/data/ejs/$name")
            ?.use { it.readBytes() }
            ?: error("kaynak yok: $name")

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    @Test
    fun `upstream kaydi scriptlerin sha256 degeriyle eslesir`() {
        val props = Properties()
        props.load(StringReader(resource("UPSTREAM.txt").toString(Charsets.UTF_8)))
        val version = props.getProperty("version")
        assertTrue(!version.isNullOrBlank(), "UPSTREAM.txt version alanı boş")
        for (kind in listOf("lib", "core")) {
            val file = props.getProperty(kind) ?: error("UPSTREAM.txt $kind alanı yok")
            val expected = props.getProperty("$kind.sha256") ?: error("UPSTREAM.txt $kind.sha256 yok")
            assertEquals(expected, sha256(resource(file)), "$file sha256 UPSTREAM.txt ile uyuşmuyor")
        }
    }

    @Test
    fun `scriptler ve lisans kaynaklarda ve makul boyutta`() {
        assertTrue(resource("yt.solver.lib.min.js").size > 50_000)
        assertTrue(resource("yt.solver.core.min.js").size > 5_000)
        assertTrue(resource("LICENSE").size > 100)
        // Çözücü protokolünün işaretleri (boş/yanlış dosya yerine gerçek script).
        assertTrue(String(resource("yt.solver.core.min.js"), Charsets.UTF_8).contains("jsc"))
    }
}
