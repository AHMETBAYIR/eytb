/*
 * eytb — GPL-3.0. Veli ekranının "Tanılama" kartının **arka ucu** (ticket 76), kaynak:
 * docs/research/crash-reporting-privacy.md §8.7 (dışa aktarma biçimi) ve §8.6 (sayaç).
 *
 * Kart kendi işini yapmaz: sayı, dosya listesi ve dışa aktarma **burada** üretilir, `:app`
 * yalnız `FileProvider` + `ACTION_SEND` niyetini kurar. Sebep test edilebilirlik değil,
 * **tek üretici** olması: redaksiyonun kanıtı, çıkan dosyanın baytlarının bu sınıftan
 * geçtiğini göstermekle verilir.
 *
 * Ağ yok: `:crash` modülünde `INTERNET` izni, OkHttp, WorkManager yok (§8.5). Dışa aktarılan
 * dosyayı **veli** bir yere gönderir; uygulama hiçbir adresi bilmez.
 */

package dev.eytb.crash

import java.io.File

/**
 * Veli kartının tek satırlık özeti — **dosyalardan** okunur, bellekten değil.
 *
 * @param fileCount `crash/` dizinindeki dosya sayısı (parmak izi başına bir dosya, §8.6).
 * @param totalSeen başlıklardaki `×N` sayaçlarının toplamı ("toplam 3 kez").
 * @param lastSeenMs en yeni kaydın anı; `null` = hiç kayıt yok.
 */
data class CrashDigest(
    val fileCount: Int,
    val totalSeen: Int,
    val lastSeenMs: Long?,
    val bytes: Long,
)

/**
 * Tanılama raporuna giren **tam** (redakte edilmiş) çökme kaydı (2026-12-17).
 *
 * Özet sayıları yetmiyordu: veli/ürün sahibi "hangi istisna, hangi yığın, hangi çıkış
 * nedeni" görmek istedi. Metin zaten [CrashStore]'un redaksiyonlu yolundan geçti; dışa
 * aktarma yolunda bir kez daha [CrashRedactor]'dan geçirilir (derinlemesine savunma).
 */
data class CrashRecord(
    val fileName: String,
    val text: String,
)

/**
 * "Tanılama" kartının arka ucu: özet, dışa aktarma, silme.
 *
 * Dışa aktarma **yeniden üretmez**: diskteki (zaten redakte edilmiş) raporları okur ve
 * her satırı **tekrar** [CrashRedactor]'dan geçirir. İki savunma birden:
 * 1. Tek üretici — dosyaları yazan kod [CrashStore]'un redaksiyonlu yoludur.
 * 2. Derinlemesine savunma — dosya elle değiştirilse/bozulsa bile sızan satır maskelenir.
 * Test: `disa aktarim ayni redaktorden gecer` (sentinel iki yönlü doğrulanır).
 *
 * **Silme gerçekten siler**: `crash/` dizini ve dışa aktarma dizini boşaltılır. İçe aktarma
 * damgası ([ExitInfoImporter]'ın `marker`'ı) **bilinçli olarak** silinmez: silinseydi bir
 * sonraki açılış aynı `ApplicationExitInfo` kayıtlarını geri yazar ve veli "sildim ama geri
 * geldi" derdi. Alanların sahibi velidir (§8.7).
 */
class Diagnostics(
    private val store: CrashStore,
    private val exportDir: File,
) {
    fun digest(): CrashDigest {
        val files = store.files()
        var total = 0
        var last: Long? = null
        for (file in files) {
            val header = runCatching { CrashReportText.readHeader(file.readText()) }.getOrNull()
            total += header?.count ?: 1
            val stamp = header?.lastSeenMs ?: runCatching { file.lastModified() }.getOrDefault(0L)
            if (last == null || stamp > last!!) last = stamp
        }
        return CrashDigest(
            fileCount = files.size,
            totalSeen = total,
            lastSeenMs = last,
            bytes = files.sumOf { runCatching { it.length() }.getOrDefault(0L) },
        )
    }

    /** Diskteki redakte raporlar — veli göndermeden önce **ne gideceğini** görür (§8.3). */
    fun files(): List<File> = store.files()

    /** Tanılama raporu için tam kayıtlar (en yeni önce, redakte edilmiş metin). */
    fun records(): List<CrashRecord> =
        store.files().map { file ->
            val raw = runCatching { file.readText() }.getOrNull().orEmpty()
            val text =
                if (raw.isBlank()) {
                    ""
                } else {
                    CrashRedactor.redactLines(raw.lineSequence().toList()).joinToString("\n")
                }
            CrashRecord(fileName = file.name, text = text)
        }

    /**
     * Dışa aktarılacak **tek** metin; kayıt yoksa `null` (boş dosya paylaşmak yanıltıcı olur).
     */
    fun render(): String? {
        val files = store.files()
        if (files.isEmpty()) return null
        val builder = StringBuilder()
        builder.appendLine("# eytb tanılama")
        builder.appendLine("# ${files.size} kayıt · bu dosya cihazdan yalnız senin seçtiğin yere gider")
        files.forEachIndexed { index, file ->
            builder.appendLine("# --- kayıt ${index + 1}/${files.size}: ${file.name}")
            runCatching { file.readText() }.getOrNull()?.let { body ->
                CrashRedactor.redactLines(body.lineSequence().toList()).forEach { builder.appendLine(it) }
            }
        }
        return builder.toString()
    }

    /**
     * [EXPORT_NAME] adıyla tek dosya yazar; **önceki dışa aktarmaları siler** (veli elinde
     * tek dosya tutsun, eskimiş kopya kalmasın). Kayıt yoksa `null`.
     */
    fun write(): File? {
        val text = render() ?: return null
        if (!exportDir.exists() && !exportDir.mkdirs()) return null
        exportDir.listFiles()?.forEach { it.delete() }
        val target = File(exportDir, EXPORT_NAME)
        val tmp = File(exportDir, EXPORT_NAME + ".tmp")
        runCatching {
            tmp.writeText(text)
            if (!tmp.renameTo(target)) {
                target.writeText(text)
                tmp.delete()
            }
        }.onFailure { return null }
        return target
    }

    /** Kartın "Sil" düğmesi: çökme dosyaları **ve** dışa aktarma kopyaları. Silinen sayısı döner. */
    fun clear(): Int {
        val crashes = store.files().size
        store.clear()
        val exports = exportDir.listFiles()?.count { it.isFile } ?: 0
        exportDir.listFiles()?.forEach { it.delete() }
        return crashes + exports
    }

    companion object {
        /** Sabit ad: veli ekranı ile `FileProvider` yolu **tek** dosya üzerinde buluşur. */
        const val EXPORT_NAME = "eytb-tanilama.txt"

        /** Dışa aktarma dizini — `res/xml/crash_paths.xml` ile **aynı** yol (tek yer). */
        const val EXPORT_DIR = "crash-exports"
    }
}
