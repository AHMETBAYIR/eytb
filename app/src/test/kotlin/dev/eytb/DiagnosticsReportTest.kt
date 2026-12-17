/*
 * eytb — GPL-3.0. Ticket 80 cihazsız kanıtı: **tek dosya tanılama raporu**.
 *
 * Rapor `buildDiagnosticsReport(ReportInput)` ile **saf** üretiliyor; Android yalnız
 * toplama ve `FileProvider` + `ACTION_SEND` paylaşımında. Bu dosya dört şeyi sabitliyor:
 * 1. Dokuz bölüm başlığı da var (boş kayıtta bile);
 * 2. Gizlilik sentinel'leri: geçmiş başlığı, video başlığı, arama terimi, profil adı asla yok;
 * 3. Kanal **adı + kimliği** var, profil yalnız **sayı**;
 * 4. Rapor üreticisinde ağ tipi yok, toplayıcı geçmiş/başlık/arama okumuyor.
 */

package dev.eytb

import dev.eytb.crash.CrashRecord
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiagnosticsReportTest {

    private val nowMs = 1_700_000_000_000L
    private val dayMs = 24L * 60 * 60 * 1000

    /** Kararlı bölüm başlıkları — veli raporu okuyunca gördüğü tam metinler. */
    private val headings =
        listOf(
            "Sürüm ve derleme",
            "Cihaz",
            "Profiller",
            "Kanallar",
            "Program penceresi ve bütçe",
            "Çökme raporları",
            "Çıkış nedenleri",
            "İndeks ve indirmeler",
            "Hata sayaçları",
        )

    private fun sampleInput(): ReportInput =
        ReportInput(
            packageName = "dev.eytb",
            versionName = "0.1.0",
            versionCode = 1L,
            buildType = "debug",
            deviceModel = "Pixel 7",
            androidRelease = "14",
            sdkInt = 34,
            profileCount = 2,
            channels =
                listOf(
                    ChannelEntry(name = "Eğitim Kanalı", id = "UCegitim123"),
                    ChannelEntry(name = "Bilim Kanalı", id = "UCbilim456"),
                ),
            windowStart = "08:00",
            windowEnd = "20:00",
            dailyBudgetMinutes = 90L,
            usedTodayMinutes = 30L,
            remainingTodayMinutes = 60L,
            crashFileCount = 2,
            crashTotalSeen = 3,
            crashLastSeenMs = nowMs - 2 * dayMs,
            exitReasons = mapOf("ANR" to 1, "CRASH" to 2),
            indexedChannels = 3,
            indexedVideos = 2872,
            downloadsReady = 2,
            downloadsFailed = 0,
            downloadsActive = 1,
            downloadsHidden = 0,
            failureCounts = mapOf("ağ hatası" to 2, "kodek hatası" to 1),
            nowMs = nowMs,
            deviceMaker = "Google",
            deviceAbi = "arm64-v8a",
            crashRecords =
                listOf(
                    CrashRecord(
                        fileName = "abcdef12.txt",
                        text = "exception: java.lang.IllegalStateException\nmessage: örnek\n---\nat dev.eytb.X.y(X.kt:12)",
                    ),
                ),
            failureEvents =
                listOf(
                    FailureEntry(
                        atMs = nowMs - 60_000L,
                        kind = "akış hatası",
                        videoId = "dQw4w9WgXcQ",
                        title = "Örnek Video",
                        sourcePath = "HLS_VOD",
                        option = "video-18",
                        positionMs = 15_000L,
                        detail = "errorCode=ERROR_CODE_IO_BAD_HTTP_STATUS(2004) http=403",
                    ),
                ),
        )

    private fun emptyInput(): ReportInput =
        sampleInput().copy(
            profileCount = 0,
            channels = emptyList(),
            windowStart = null,
            windowEnd = null,
            dailyBudgetMinutes = null,
            usedTodayMinutes = 0L,
            remainingTodayMinutes = null,
            crashFileCount = 0,
            crashTotalSeen = 0,
            crashLastSeenMs = null,
            exitReasons = emptyMap(),
            indexedChannels = 0,
            indexedVideos = 0,
            downloadsReady = 0,
            downloadsFailed = 0,
            downloadsActive = 0,
            downloadsHidden = 0,
            failureCounts = emptyMap(),
            crashRecords = emptyList(),
            failureEvents = emptyList(),
        )

    private fun source(name: String): String =
        listOf(File("src/main/kotlin/dev/eytb/$name"), File("app/src/main/kotlin/dev/eytb/$name"))
            .firstOrNull { it.isFile }
            ?.readText()
            ?: error("kaynak bulunamadı: $name (çalışma dizini ${File(".").absolutePath})")

    private fun stripComments(text: String): String =
        text.replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("""//[^\n]*"""), "")

    private fun assertAllHeadings(report: String) {
        headings.forEach { heading ->
            assertTrue(report.contains("## $heading"), "bölüm başlığı eksik: $heading")
        }
        val count = Regex("""^## """, RegexOption.MULTILINE).findAll(report).count()
        assertEquals(headings.size, count, "tam olarak ${headings.size} bölüm başlığı olmalı")
    }

    @Test
    fun `rapor bolum basliklarini tasir`() {
        val report = buildDiagnosticsReport(sampleInput())
        assertAllHeadings(report)
        assertTrue(report.contains(DiagnosticsTexts.NOTHING_SENT), "otomatik gönderilmeme vaadi raporda da olmalı")
        assertTrue(report.contains("dev.eytb 0.1.0 (1) · debug"), "derleme kimliği sürüm + tür taşımalı")
        assertTrue(report.contains("Pixel 7"))
        assertTrue(report.contains("14 (API 34)"))
        assertTrue(report.contains("ABI: arm64-v8a"))
    }

    @Test
    fun `cokme kayitlari tam ayrinti ve yiginla rapora girer`() {
        val stack = "java.lang.IllegalStateException: boom\n\tat dev.eytb.CrashX.run(CrashX.kt:42)"
        val report =
            buildDiagnosticsReport(
                emptyInput().copy(
                    crashFileCount = 1,
                    crashTotalSeen = 2,
                    crashLastSeenMs = nowMs,
                    crashRecords = listOf(CrashRecord(fileName = "abc12345.txt", text = stack)),
                ),
            )
        assertTrue(report.contains("### Çökme kaydı 1/1 — abc12345.txt"), "çökme kaydı başlığı yok")
        assertTrue(report.contains("java.lang.IllegalStateException: boom"), "istisna mesajı yok")
        assertTrue(report.contains("at dev.eytb.CrashX.run(CrashX.kt:42)"), "yığın karesi yok")
        assertTrue(report.contains("  # eytb crash report") || report.contains("  java.lang.IllegalStateException"), "kayıt girintili olmalı")
    }

    @Test
    fun `oynatma hatasi video kimligi baslik yolu ve ayrintisiyla yazilir`() {
        val report =
            buildDiagnosticsReport(
                emptyInput().copy(
                    failureCounts = mapOf("akış hatası" to 1),
                    failureEvents =
                        listOf(
                            FailureEntry(
                                atMs = nowMs,
                                kind = "akış hatası",
                                videoId = "abc123DEF45",
                                title = "İlginç Video",
                                sourcePath = "HLS_VOD",
                                option = "video-18",
                                positionMs = 125_000L,
                                detail = "errorCode=ERROR_CODE_IO_BAD_HTTP_STATUS(2004) http=403",
                            ),
                        ),
                ),
            )
        assertTrue(report.contains("### Son oynatma hataları (en yeni önce)"), "başlık yok")
        listOf(
            "abc123DEF45",
            "\"İlginç Video\"",
            "yol: HLS_VOD",
            "kalite: video-18",
            "konum: 125 sn",
            "errorCode=ERROR_CODE_IO_BAD_HTTP_STATUS(2004) http=403",
            "2023-11-14 22:13:20 UTC",
        ).forEach { assertTrue(report.contains(it), "ayrıntı eksik: $it\n$report") }
    }

    @Test
    fun `ayrintisiz eski sayaclar icin not dusulur`() {
        val report =
            buildDiagnosticsReport(
                emptyInput().copy(failureCounts = mapOf("akış hatası" to 13)),
            )
        assertTrue(report.contains("- akış hatası: 13"))
        assertTrue(report.contains("Ayrıntılı arıza kaydı yok"), "eski sayaçlar için açıklama yok")
    }

    @Test
    fun `gecmis rapora girmez`() {
        val sentinel = "Gizli Baslik 42"
        val input = sampleInput().copy(neverPrinted = NeverPrinted(watchJournalTitles = listOf(sentinel, "Gizli Video 7")))
        val report = buildDiagnosticsReport(input)
        assertFalse(report.contains(sentinel), "izleme geçmişi başlığı rapora girmemeli")
        assertFalse(report.contains("Gizli Video 7"))
        // Rapor yine kullanılabilir: bütün bölümler yerinde.
        assertAllHeadings(report)
    }

    @Test
    fun `video basligi rapora girmez`() {
        val sentinel = "Gizli Video Basligi 77"
        val input = sampleInput().copy(neverPrinted = NeverPrinted(videoTitles = listOf(sentinel)))
        val report = buildDiagnosticsReport(input)
        assertFalse(report.contains(sentinel), "video başlığı rapora girmemeli")
        assertTrue(report.contains("## İndeks ve indirmeler"))
        assertTrue(report.contains("İndirme: 2 hazır, 0 başarısız, 1 sürüyor"), "indirmeler yalnız sayı")
    }

    @Test
    fun `arama terimi rapora girmez`() {
        val sentinel = "gizli arama terimi 99"
        val input = sampleInput().copy(neverPrinted = NeverPrinted(searchTerms = listOf(sentinel)))
        val report = buildDiagnosticsReport(input)
        assertFalse(report.contains(sentinel), "arama terimi rapora girmemeli")
        assertTrue(report.contains("## Hata sayaçları"))
    }

    @Test
    fun `kanal adi ve kimligi raporda`() {
        val report = buildDiagnosticsReport(sampleInput())
        assertTrue(report.contains("Eğitim Kanalı"), "kanal adı görünmeli")
        assertTrue(report.contains("UCegitim123"), "kanal kimliği görünmeli")
        assertTrue(report.contains("Bilim Kanalı"))
        assertTrue(report.contains("UCbilim456"))
    }

    @Test
    fun `profil adlari raporda yok`() {
        val sentinel = "Ali Veli"
        val input = sampleInput().copy(neverPrinted = NeverPrinted(profileNames = listOf(sentinel)))
        val report = buildDiagnosticsReport(input)
        assertTrue(report.contains("Profil sayısı: 2"), "profil yalnız sayı olarak yazılmalı")
        assertFalse(report.contains(sentinel), "profil adı rapora girmemeli")
    }

    @Test
    fun `bos kayitta rapor tum bolumleri tasir`() {
        val report = buildDiagnosticsReport(emptyInput())
        assertAllHeadings(report)
        assertTrue(report.contains("Kayıtlı çökme yok."))
        assertTrue(report.contains("izinli kanal yok"))
        assertTrue(report.contains("Pencere: tanımsız"))
        assertTrue(report.contains("Günlük bütçe: tanımsız"))
        assertTrue(report.contains("Kayıtlı çıkış nedeni yok."))
        assertTrue(report.contains("İndirme: 0 hazır, 0 başarısız, 0 sürüyor"))
        assertTrue(report.contains("Hata kaydı yok."))
        // UTF-8 gidiş-dönüş: Türkçe karakterler bozulmadan yazılabilmeli.
        assertEquals(report, report.toByteArray(Charsets.UTF_8).decodeToString())
    }

    @Test
    fun `rapor ureticisi ag tipi kullanmaz`() {
        val builder = source("DiagnosticsReport.kt")
        listOf("android.net", "android/net", "okhttp", "java.net", "HttpURLConnection", "INTERNET", "Socket", "URL(")
            .forEach { forbidden ->
                assertFalse(builder.contains(forbidden, ignoreCase = true), "rapor üreticisinde ağ izi olmamalı: $forbidden")
            }
        assertFalse(Regex("""^import\s+android\.""", RegexOption.MULTILINE).containsMatchIn(builder), "rapor üreticisi Android tipi içermemeli")

        // `neverPrinted` alanına hiç dokunulmaz: sentinel yalnız veri olarak taşınır, yazılmaz.
        val start = builder.indexOf("fun buildDiagnosticsReport(")
        assertTrue(start >= 0, "buildDiagnosticsReport bulunmalı")
        val body = stripComments(builder.substring(start))
        listOf("neverPrinted", "watchJournal", "videoTitles", "searchTerms", "profileNames")
            .forEach { forbidden ->
                assertFalse(body.contains(forbidden), "rapor gövdesi yasak alana dokunmamalı: $forbidden")
            }
    }

    @Test
    fun `rapor toplayicisi gecmis baslik ve arama okumaz`() {
        val container = source("AppContainer.kt")
        val start = container.indexOf("fun diagnosticsReportInput()")
        val end = container.indexOf("fun exportDiagnostics()")
        assertTrue(start >= 0 && end > start, "toplayıcı ve dışa aktarma AppContainer'da art arda olmalı")
        val body = stripComments(container.substring(start, end))
        val forbiddenCalls =
            Regex("""\b(watchRows|continueWatching|history|deleteHistory|clearHistory|videoSearch|search|searchWithLimit)\s*\(""")
        assertNull(forbiddenCalls.find(body), "toplayıcı geçmiş/arama çağırmamalı: ${forbiddenCalls.find(body)?.value}")
        listOf("OkHttp", "HttpURLConnection", "java.net", "INTERNET")
            .forEach { forbidden ->
                assertFalse(body.contains(forbidden), "toplayıcıda yasak iz olmamalı: $forbidden")
            }
        assertTrue(body.contains("recentFailures()"), "ayrıntılı arıza kaydı rapordan okunmalı")
        assertTrue(body.contains("diagnostics.records()"), "tam çökme kayıtları rapordan okunmalı")
        assertFalse(body.contains("watchRows("), "geçmiş satırları okunmamalı")

        val exportStart = container.indexOf("fun exportDiagnostics()")
        val nextFun = container.indexOf("\n    fun ", exportStart + 1)
        val exportBody = stripComments(container.substring(exportStart, if (nextFun > 0) nextFun else container.length))
        assertTrue(exportBody.contains("buildDiagnosticsReport("), "dışa aktarma rapor üreticisine bağlı olmalı")
        assertTrue(exportBody.contains("Charsets.UTF_8"), "rapor UTF-8 yazılmalı")
        assertTrue(exportBody.contains("Diagnostics.EXPORT_NAME"), "dosya adı tek sabitten gelmeli")
        assertFalse(exportBody.contains("diagnostics.write()"), "eski çökme-only yazıcı kullanılmamalı")
    }

    @Test
    fun `disa aktarma bos kayitta da acik`() {
        val section = source("DiagnosticsSection.kt")
        assertEquals(1, Regex("""enabled = hasRecords""").findAll(section).count(), "yalnız Sil düğmesi kayda bağlı kapalı olmalı")
        assertTrue(
            Regex("""OutlinedButton\(\s*enabled = hasRecords,\s*onClick = \{\s*confirmDelete""").containsMatchIn(section),
            "kayda bağlı kapalı düğme Sil olmalı",
        )
        assertTrue(
            Regex("""OutlinedButton\(\s*onClick = \{\s*scope\.launch""").containsMatchIn(section),
            "Dışa aktar artık çökme kaydı olmasa da açık olmalı",
        )
        assertTrue(section.contains("DiagnosticsTexts.NOTHING_SENT"))
    }
}
