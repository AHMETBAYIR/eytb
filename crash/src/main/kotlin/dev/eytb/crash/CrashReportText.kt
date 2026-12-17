/*
 * eytb — GPL-3.0.
 *
 * Kaynak: Flow (GPL-3.0), app/src/main/java/io/github/aedev/flow/utils/
 *         FlowCrashReportFormatter.kt — başlık bloğu (`CRASH REPORT - …` + ayırıcı çizgi,
 *         :44-50), "Thread/Exception/Message" üçlüsü (:52-57), "Device Info" bölümü (:60-62)
 *         ve `topStackFrames` fikri (:70-79) uyarlandı; sayaç gösterimi `×${entry.count}`
 *         (`appendBreadcrumbs`, :98) → burada `×N` başlık satırı.
 * Ayrıntı: docs/ATTRIBUTION.md ("Ticket 73/74 — çökme raporu").
 *
 * Kopyalanmayanlar: serbest metin breadcrumb bölümü ("State/Cache Updates Before Crash"),
 * `SimpleDateFormat`/`Locale.US` çifti (yerel saat dilimi cihazda değişebilir; burada
 * **ISO-8601 UTC** — bütçe saati değil, duvar saati, saat sıçraması burada zararsız),
 * ve `Final Output`/`Full Stack Trace` ikili çıktısı (aynı yığını iki kez yazmak dosyayı
 * iki katına çıkarır; tavan 64 KB).
 */

package dev.eytb.crash

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * İnsan-okur **düz metin** (JSON değil): veli okuyabilmeli ve yapıştırabilmeli (§8.7).
 *
 * Biçim iki parçalı ve **makine-parse edilebilir**: `key: value` başlığı, `---`, gövde.
 * [CrashStore] sayacı başlıktan okur, gövdeyi yeniden yazmaz.
 */
object CrashReportText {
    const val SEPARATOR = "---"
    private const val PREFIX = "# eytb crash report"

    private val TIME = DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC)

    fun render(report: CrashReport): String =
        buildString {
            appendLine(PREFIX)
            appendLine("crashId: ${report.crashId}")
            // `×N` — spec §8.6'nın adı; ayrıştırıcı `×` işaretini kırpar.
            appendLine("count: ×${report.count}")
            appendLine("firstSeen: ${TIME.format(Instant.ofEpochMilli(report.firstSeenMs))}")
            appendLine("lastSeen: ${TIME.format(Instant.ofEpochMilli(report.lastSeenMs))}")
            appendLine("app: ${report.appVersionName} (${report.appVersionCode}) ${report.appBuildType}")
            appendLine("device: ${report.deviceModel} (${report.deviceMaker}) ${report.deviceAbi}")
            appendLine("android: ${report.androidRelease} SDK ${report.sdkInt}")
            appendLine("thread: ${report.threadName}")
            appendLine("exception: ${report.exceptionClass}")
            appendLine("message: ${oneLine(report.exceptionMessage ?: "none")}")
            appendLine("oom: ${report.oom}")
            appendLine("heap: ${report.heapUsedMb} / ${report.heapMaxMb} MB")
            report.playbackContext?.let { appendLine("playback: ${oneLine(it)}") }
            if (report.causes.isNotEmpty()) {
                appendLine("causes:")
                report.causes.forEach { appendLine("  ${it.exceptionClass}: ${oneLine(it.message ?: "none")}") }
            }
            appendLine(SEPARATOR)
            report.stack.forEach { appendLine(it) }
        }

    /** Dosya başlığından sayaç ve zaman damgaları — dedupe bunlara dayanır. */
    fun readHeader(text: String): Header? {
        if (!text.startsWith(PREFIX)) return null
        val head = text.substringBefore(SEPARATOR)
        var count = 1
        var first: Long? = null
        var last: Long? = null
        head.lineSequence().forEach { line ->
            when {
                line.startsWith("count: ") ->
                    count = line.removePrefix("count: ").trim().removePrefix("×").toIntOrNull() ?: 1
                line.startsWith("firstSeen: ") -> first = parseTime(line.removePrefix("firstSeen: "))
                line.startsWith("lastSeen: ") -> last = parseTime(line.removePrefix("lastSeen: "))
            }
        }
        return Header(count, first, last)
    }

    data class Header(
        val count: Int,
        val firstSeenMs: Long?,
        val lastSeenMs: Long?,
    )

    private fun parseTime(raw: String): Long? = runCatching { Instant.parse(raw.trim()).toEpochMilli() }.getOrNull()

    /** Mesaj tek satıra indirilir: başlık `key: value` olarak **parse edilebilir** kalsın. */
    private fun oneLine(raw: String): String = raw.replace('\n', ' ').replace('\r', ' ').trim()
}
