/*
 * eytb — GPL-3.0.
 */
package dev.eytb

import dev.eytb.data.PlayerJsStore
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Player JS'inin **dosya** deposu: `filesDir/yt-playerjs` (cross-launch cold-start).
 *
 * Neden: 2 MB `base.js` her süreç yeniden başlatmasında yeniden indiriliyordu (~0.6–1.4 s).
 * Dosya adı anahtarın sha256'sıdır (URL/anahtar diskte görünmez, gizlilik aynı). En fazla
 * [_MAX_FILES] dosya tutulur; en eski `lastModified` silinir (LRU: okuma dosyaya dokunur).
 * Yazım atomik `.tmp` → rename; bozuk (geçersiz UTF-8, boş, NUL) veya okunamayan dosya
 * yok sayılır. Hata sessizdir: disk sorunu ağdan tazelemeyi engellemez.
 */
internal class FilePlayerJsStore(
    private val dir: File,
    private val maxFiles: Int = _MAX_FILES,
) : PlayerJsStore {

    override fun load(key: String): String? =
        runCatching {
            val file = fileFor(key)
            if (!file.isFile) return@runCatching null
            val bytes = file.readBytes()
            val text = decodeUtf8(bytes) ?: return@runCatching null
            if (text.isBlank() || '\u0000' in text) return@runCatching null
            touch(file)
            text
        }.getOrNull()

    override fun save(key: String, js: String) {
        if (js.isBlank() || '\u0000' in js) return
        runCatching {
            dir.mkdirs()
            val target = fileFor(key)
            val tmp = File(dir, "${target.name}.tmp")
            tmp.writeText(js, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(js, Charsets.UTF_8)
                tmp.delete()
            }
            touch(target)
            trim()
        }
    }

    private fun fileFor(key: String): File = File(dir, sha256(key) + ".js")

    /** LRU için son kullanım zamanını ilerlet (aynı ms'lik iki yazımda sıra belirsiz kalmasın). */
    private fun touch(file: File) {
        val newest = dir.listFiles { f -> f.isFile && f.name.endsWith(".js") }
            ?.maxOfOrNull { it.lastModified() } ?: 0L
        file.setLastModified(maxOf(System.currentTimeMillis(), newest + 1L))
    }

    /** En yeni [maxFiles] dosyayı bırak; eskileri sil (player güncellemesi birikmesin). */
    private fun trim() {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".js") } ?: return
        if (files.size <= maxFiles) return
        files.sortedByDescending { it.lastModified() }.drop(maxFiles).forEach { it.delete() }
    }

    private fun decodeUtf8(bytes: ByteArray): String? =
        runCatching {
            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()

    internal companion object {
        const val _MAX_FILES = 2

        fun sha256(key: String): String =
            MessageDigest
                .getInstance("SHA-256")
                .digest(key.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
    }
}
