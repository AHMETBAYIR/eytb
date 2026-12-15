/*
 * eytb — GPL-3.0. Ticket 80: **tek dosya tanılama raporu** (düz metin, UTF-8).
 *
 * Kaynak: `.scratch/eytb-v1/issues/80-tanilama-raporu-tek-dosya.md`. Rapor cihazda
 * üretilir ve `FileProvider` + `ACTION_SEND` ile velinin seçtiği hedefe gider; bu dosyada
 * hiçbir ağ bağımlılığı ve Android tipi yoktur — girdi düz değerlerden oluşur.
 *
 * **Asla yazılmaz:** izleme geçmişi, video başlığı, arama terimi, profil adı. Bu kural
 * yapısal: [buildDiagnosticsReport] yalnız sayıları, ayarları ve izinli kanal adı/kimliğini
 * okur; [NeverPrinted] alanı bilinçli olarak hiç okunmaz (gizlilik sentinelleri oradan geçer).
 */

package dev.eytb

import dev.eytb.crash.CrashDigest

/**
 * Rapora **asla** yazılmayan serbest metinler.
 *
 * Üretimde boş kalır; sentinel testleri (`DiagnosticsReportTest`) buraya başlık/terim/ad
 * koyup çıktıda olmadığını doğrular. Amaç, "yanlışlıkla geçirilse bile yazılmaz" iddiasını
 * kodda okunur kılmak — [ReportInput]'un geri kalanı zaten yalnız sayı ve ayar taşır.
 */
internal data class NeverPrinted(
    val watchJournalTitles: List<String> = emptyList(),
    val videoTitles: List<String> = emptyList(),
    val searchTerms: List<String> = emptyList(),
    val profileNames: List<String> = emptyList(),
)

/** İzinli kanalın rapordaki satırı: veli adı ve kimliği birlikte görür. */
internal data class ChannelEntry(
    val name: String,
    val id: String,
)

/**
 * Raporun **tek** girdisi — düz değerler ve listeler (Android tipi yok).
 *
 * Pencere/bütçe bölümü ayar düzeyindedir + bugünün toplam kullanımı; **izleme geçmişi
 * değildir**. İndeks ve indirme bölümleri yalnız sayı taşır; başlık/terim alanı yoktur.
 */
internal data class ReportInput(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val buildType: String,
    val deviceModel: String,
    val androidRelease: String,
    val sdkInt: Int,
    val profileCount: Int,
    val channels: List<ChannelEntry>,
    val windowStart: String?,
    val windowEnd: String?,
    val dailyBudgetMinutes: Long?,
    val usedTodayMinutes: Long?,
    val remainingTodayMinutes: Long?,
    val crashFileCount: Int,
    val crashTotalSeen: Int,
    val crashLastSeenMs: Long?,
    val exitReasons: Map<String, Int>,
    val indexedChannels: Int,
    val indexedVideos: Int,
    val downloadsReady: Int,
    val downloadsFailed: Int,
    val downloadsActive: Int,
    val downloadsHidden: Int = 0,
    val failureCounts: Map<String, Int>,
    val nowMs: Long,
    val neverPrinted: NeverPrinted = NeverPrinted(),
)

/** Bölüm başlıkları — sabit ve testli; velinin okuyacağı tam metinler. */
internal object DiagnosticsReportTexts {
    const val HEADER = "eytb tanılama raporu"
    const val VERSION = "Sürüm ve derleme"
    const val DEVICE = "Cihaz"
    const val PROFILES = "Profiller"
    const val CHANNELS = "Kanallar"
    const val SCHEDULE = "Program penceresi ve bütçe"
    const val CRASHES = "Çökme raporları"
    const val EXITS = "Çıkış nedenleri"
    const val INDEX_DOWNLOADS = "İndeks ve indirmeler"
    const val FAILURES = "Hata sayaçları"
}

/**
 * Tek düz metin rapor (UTF-8) — **saf fonksiyon**, Android ve ağ yok.
 *
 * Bölümler sırasıyla: sürüm/derleme, cihaz, profiller (sayı), kanallar (ad + kimlik),
 * pencere/bütçe, çökme özeti, çıkış nedenleri, indeks/indirme sayıları, hata sayaçları.
 */
internal fun buildDiagnosticsReport(input: ReportInput): String =
    buildString {
        appendLine("# ${DiagnosticsReportTexts.HEADER}")
        appendLine(DiagnosticsTexts.NOTHING_SENT)
        appendLine()

        appendLine("## ${DiagnosticsReportTexts.VERSION}")
        appendLine("${input.packageName} ${input.versionName} (${input.versionCode}) · ${input.buildType}")
        appendLine()

        appendLine("## ${DiagnosticsReportTexts.DEVICE}")
        appendLine("Model: ${input.deviceModel}")
        appendLine("Android: ${input.androidRelease} (API ${input.sdkInt})")
        appendLine()

        appendLine("## ${DiagnosticsReportTexts.PROFILES}")
        appendLine("Profil sayısı: ${input.profileCount}")
        appendLine()

        appendLine("## ${DiagnosticsReportTexts.CHANNELS}")
        val channels = input.channels.sortedWith(compareBy({ it.name.lowercase() }, { it.id }))
        if (channels.isEmpty()) {
            appendLine("- (izinli kanal yok)")
        } else {
            channels.forEach { channel -> appendLine("- ${channel.name} (${channel.id})") }
        }
        appendLine()

        appendLine("## ${DiagnosticsReportTexts.SCHEDULE}")
        if (input.windowStart != null && input.windowEnd != null) {
            appendLine("Pencere: ${input.windowStart}–${input.windowEnd}")
        } else {
            appendLine("Pencere: tanımsız")
        }
        appendLine("Günlük bütçe: ${input.dailyBudgetMinutes?.let { "$it dk" } ?: "tanımsız"}")
        appendLine("Bugün kullanılan: ${input.usedTodayMinutes?.let { "$it dk" } ?: "bilinmiyor"}")
        input.remainingTodayMinutes?.let { appendLine("Bugün kalan: $it dk") }
        appendLine()

        appendLine("## ${DiagnosticsReportTexts.CRASHES}")
        appendLine(
            DiagnosticsTexts.summary(
                CrashDigest(
                    fileCount = input.crashFileCount,
                    totalSeen = input.crashTotalSeen,
                    lastSeenMs = input.crashLastSeenMs,
                    bytes = 0L,
                ),
                input.nowMs,
            ),
        )
        appendLine()

        appendLine("## ${DiagnosticsReportTexts.EXITS}")
        val exits = input.exitReasons.filterValues { it > 0 }.toSortedMap()
        if (exits.isEmpty()) {
            appendLine("Kayıtlı çıkış nedeni yok.")
        } else {
            exits.forEach { (reason, count) -> appendLine("- $reason: $count") }
        }
        appendLine()

        appendLine("## ${DiagnosticsReportTexts.INDEX_DOWNLOADS}")
        appendLine("İndeks: kanal: ${input.indexedChannels}, aranabilir video: ${input.indexedVideos}")
        val hidden = if (input.downloadsHidden > 0) ", ${input.downloadsHidden} gizli" else ""
        appendLine(
            "İndirme: ${input.downloadsReady} hazır, ${input.downloadsFailed} başarısız, " +
                "${input.downloadsActive} sürüyor$hidden",
        )
        appendLine()

        appendLine("## ${DiagnosticsReportTexts.FAILURES}")
        val failures = input.failureCounts.filterValues { it > 0 }.toSortedMap()
        if (failures.isEmpty()) {
            appendLine("Hata kaydı yok.")
        } else {
            failures.forEach { (kind, count) -> appendLine("- $kind: $count") }
        }
    }
