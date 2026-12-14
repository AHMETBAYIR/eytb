/*
 * eytb — GPL-3.0. Yerel yazıcı (ticket 74), docs/research/crash-reporting-privacy.md §8.6.
 *
 * Kaynak: Flow (GPL-3.0), FlowCrashHandler.kt — `saveCrashToFile` (:169-197) fikri:
 * tek dosyaya ekleme, 500 KB aşılınca `.old`'a itme, `try/finally` ve `use{}`.
 * **Fark bilinçli ve §8.6'da gerekçeli:** Flow tek günlüğü 500 KB'a kadar büyütüp aynı
 * çökmeyi 100 kez saklıyor; burada parmak izi başına **tek dosya** ve sayaç var
 * (100 aynı çökme → 1 dosya, ~2 KB). `.old` rotasyonu **kopyalanmadı**.
 */

package dev.eytb.crash

import java.io.File

/**
 * Çökme dosyaları — **ağ yok, hiçbir yere gönderilmez**.
 *
 * Kurallar (§8.6):
 * - [maxFiles] dosya, parmak izi başına bir tane; başlıktaki `count` artar, gövde aynı kalır.
 * - [maxFileBytes] dosya tavanı, [dirCapBytes] dizin tavanı. Taşma → **en eski** silinir.
 * - Çökme döngüsü: aynı `crashId` [loopWindowMs] içinde [loopLimit]'ten fazla görülürse
 *   gövde **yazılmaz**, yalnız sayaç artar ([Outcome.SUPPRESSED]). Disk dolmaz.
 *
 * Saat enjekte edilir: 60 saniyelik pencere ve "en eski" kararı testte deterministik.
 */
class CrashStore(
    val dir: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxFiles: Int = 3,
    private val maxFileBytes: Long = 64L * 1024,
    private val dirCapBytes: Long = 192L * 1024,
    private val loopLimit: Int = 5,
    private val loopWindowMs: Long = 60_000L,
) {
    enum class Outcome {
        /** Dosya yazıldı (yeni ya da sayaç güncellendi). */
        WRITTEN,

        /** Döngü koruması: gövde yazılmadı, sayaç diske işlendi. */
        SUPPRESSED,
    }

    data class Result(
        val outcome: Outcome,
        val crashId: String,
        val count: Int,
        val file: File?,
        val bytes: Long,
    )

    /** Aynı parmak izinin son görülme anları — yalnız bellekte, 60 sn'lik pencere için. */
    private val recent = HashMap<String, ArrayDeque<Long>>()

    /**
     * Raporu diske işler. Bu sınıftaki hiçbir metot istisna fırlatmaz: **handler içindeki
     * istisna sonsuz döngü olur** (§8.5), bu yüzden hepsi `runCatching` içinde.
     */
    fun write(report: CrashReport): Result =
        runCatching { writeUnguarded(report) }
            .getOrElse { Result(Outcome.SUPPRESSED, report.crashId, report.count, null, 0L) }

    private fun writeUnguarded(report: CrashReport): Result {
        if (!dir.exists() && !dir.mkdirs()) {
            return Result(Outcome.SUPPRESSED, report.crashId, report.count, null, 0L)
        }

        val target = File(dir, fileName(report.crashId))
        val previous = target.takeIf { it.isFile }?.let { existing ->
            runCatching { CrashReportText.readHeader(existing.readText()) }.getOrNull()
        }

        val now = clock()
        val merged =
            report.copy(
                count = (previous?.count ?: 0) + 1,
                firstSeenMs = previous?.firstSeenMs ?: report.firstSeenMs,
                lastSeenMs = now,
            )

        val suppressed = hitLoopGuard(report.crashId, now)

        // Gövde zaten diskte aynı: yalnız başlığı tazeler. 100 aynı çökme → 1 dosya.
        val text = cap(CrashReportText.render(merged), maxFileBytes)
        writeAtomically(target, text)

        if (!suppressed) prune()

        return Result(
            outcome = if (suppressed) Outcome.SUPPRESSED else Outcome.WRITTEN,
            crashId = report.crashId,
            count = merged.count,
            file = target,
            bytes = target.length(),
        )
    }

    /** Pencere içinde [loopLimit]'ten fazla görüldüyse yazma durur; sayaç artmaya devam eder. */
    private fun hitLoopGuard(
        crashId: String,
        now: Long,
    ): Boolean {
        val stamps =
            synchronized(recent) {
                val deque = recent.getOrPut(crashId) { ArrayDeque() }
                while (deque.isNotEmpty() && now - deque.first() > loopWindowMs) deque.removeFirst()
                deque.addLast(now)
                deque.size
            }
        return stamps > loopLimit
    }

    /** En eski `lastSeen` (başlıktan; okunamazsa `lastModified`) silinir. */
    private fun prune() {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(SUFFIX) }?.toList() ?: return
        if (files.isEmpty()) return
        val byAge = files.sortedBy(::lastSeenOf)

        val kept = ArrayDeque(byAge)
        while (kept.size > maxFiles) kept.removeFirst().delete()

        var total = kept.sumOf { it.length() }
        while (total > dirCapBytes && kept.isNotEmpty()) {
            val oldest = kept.removeFirst()
            total -= oldest.length()
            oldest.delete()
        }
    }

    private fun lastSeenOf(file: File): Long =
        runCatching { CrashReportText.readHeader(file.readText())?.lastSeenMs }.getOrNull()
            ?: file.lastModified()

    private fun writeAtomically(
        target: File,
        text: String,
    ) {
        val tmp = File(dir, target.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.writeText(text)
            tmp.delete()
        }
    }

    /** Dosya tavanı: satır sınırında kes, UTF-8'i ortadan bölme. */
    private fun cap(
        text: String,
        limit: Long,
    ): String {
        if (text.toByteArray(Charsets.UTF_8).size.toLong() <= limit) return text
        val builder = StringBuilder()
        for (line in text.lineSequence()) {
            if ((builder.length + line.length + 1).toLong() > limit - 32) break
            builder.appendLine(line)
        }
        builder.appendLine("… (kırpıldı: dosya tavanı ${limit} bayt)")
        return builder.toString()
    }

    private fun fileName(crashId: String): String = crashId.replace(Regex("[^0-9a-zA-Z_-]"), "_") + SUFFIX

    /** Veli ekranının göreceği liste — en yeni önce. */
    fun files(): List<File> =
        (dir.listFiles { f -> f.isFile && f.name.endsWith(SUFFIX) }?.toList() ?: emptyList())
            .sortedByDescending(::lastSeenOf)

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }

    private companion object {
        const val SUFFIX = ".txt"
    }
}
