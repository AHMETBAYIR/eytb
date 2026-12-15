/*
 * eytb — GPL-3.0.
 */
package dev.eytb

import dev.eytb.data.PreprocessedStore
import java.io.File

/**
 * `preprocessed_player` çıktısının **dosya** deposu (ADR-0027): `filesDir/yt-preprocessed`.
 *
 * Neden: ~2.9 MB ön-işlenmiş player AST'si süreç ölümünde kayboluyordu; her yeniden başlatmada
 * ilk yedek çözüm WebView'da player'ı baştan ayrıştırıyordu (~0.6–3 s). Dosya adı player JS'in
 * sha256'sıdır; en fazla [_MAX_FILES] dosya tutulur (player güncellenince eski dosya elenir).
 * Hata sessizdir: yazılamazsa çözücü bellekteki yolla çalışmaya devam eder.
 */
internal class FilePreprocessedStore(
    private val dir: File,
    private val maxFiles: Int = _MAX_FILES,
) : PreprocessedStore {

    override fun load(key: String): String? =
        runCatching {
            File(dir, "$key.js").takeIf { it.isFile }?.readText()?.takeIf { it.isNotEmpty() }
        }.getOrNull()

    override fun save(key: String, preprocessed: String) {
        runCatching {
            dir.mkdirs()
            val target = File(dir, "$key.js")
            val tmp = File(dir, "$key.tmp")
            tmp.writeText(preprocessed)
            if (!tmp.renameTo(target)) {
                target.writeText(preprocessed)
                tmp.delete()
            }
            trim()
        }
    }

    /** En yeni [maxFiles] dosyayı bırak; eskileri sil (player güncellemesi birikmesin). */
    private fun trim() {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".js") } ?: return
        if (files.size <= maxFiles) return
        files.sortedByDescending { it.lastModified() }.drop(maxFiles).forEach { it.delete() }
    }

    internal companion object {
        const val _MAX_FILES = 2
    }
}
