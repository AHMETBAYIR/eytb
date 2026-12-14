/*
 * eytb — GPL-3.0. Ticket 75 cihazsız kanıtı: `ApplicationExitInfo` köprüsü.
 *
 * Üç soru, üç test — ve her biri **yanlış yönü** de sınar (ticket 73'ün sentinel dersinin
 * aynısı: "her şeyi sil" çözümü tek yönlü testten geçerdi).
 */

package dev.eytb.crash

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExitInfoTest {
    private val env =
        CrashEnvironment(
            appVersionName = "1.2.3",
            appVersionCode = 45L,
            appBuildType = "debug",
            sdkInt = 34,
            androidRelease = "14",
            deviceModel = "Pixel",
            deviceMaker = "Google",
            deviceAbi = "arm64-v8a",
            heapUsedMb = 12,
            heapMaxMb = 256,
        )

    private val now = 1_700_000_000_000L

    private fun record(
        reason: String,
        trace: String? = null,
        description: String? = null,
        stamp: Long = now,
    ) = ExitInfoRecord(
        timestampMs = stamp,
        reason = reason,
        description = description,
        importance = 100,
        status = 0,
        trace = trace,
    )

    private fun store(): CrashStore = CrashStore(Files.createTempDirectory("eytb-exit").toFile())

    /**
     * **Aynı kapalı alan listesi**: çıkış kaydının metni ile gerçek bir istisnanın metni
     * aynı başlık anahtarlarını taşır — yeni alan eklenmiyor, var olanlar boş bırakılmıyor.
     */
    @Test
    fun `exit info kaydi ayni kapali alan listesini kullanir`() {
        val exit =
            CrashReportText
                .render(ExitInfoImporter.toReport(record("ANR", description = "Input dispatching timed out"), env))
        val thrown =
            CrashReportText.render(
                CrashReport.capture(
                    IllegalStateException("gerçek"),
                    "main",
                    env,
                    now,
                ),
            )

        assertEquals(headerKeys(thrown), headerKeys(exit), "kapalı alan listesi aynı olmalı")

        // Alanlar **boş bırakılmadı**: tür söylüyor ne olduğunu, thread sabit, sayaç 1.
        assertTrue(exit.contains("exception: ProcessExit:ANR"))
        assertTrue(exit.contains("thread: process"))
        assertTrue(exit.contains("count: ×1"))
        assertTrue(exit.contains("oom: false"))
        // Kapalı künye + platform açıklaması aynı `message` alanında.
        assertTrue(exit.contains("message: reason=ANR importance=100 status=0 Input dispatching timed out"))
    }

    /** OOM ayrımı tek bayrağa düşer: `LOW_MEMORY` → `oom: true`, diğer her sebep `false`. */
    @Test
    fun `low memory oom olarak isaretlenir`() {
        val oom = ExitInfoImporter.toReport(record("LOW_MEMORY"), env)
        assertTrue(oom.oom)
        assertFalse(ExitInfoImporter.toReport(record("CRASH_NATIVE"), env).oom)
        assertEquals("ProcessExit:LOW_MEMORY", oom.exceptionClass)
    }

    /**
     * **API < 30: yol kapalı** (ticket 75 kabulü: `<30 api'de yol kapali`). Okuyucu hiç
     * çağrılmıyor — "0 kayıt" bile uydurulmuyor (fail-closed). 30'da ise çağrılıyor:
     * kapı tek yönlü değil.
     */
    @Test
    fun `api 30 altinda yol kapali`() {
        var called = false
        val closed =
            ExitInfoPath.read(sdkInt = 29) {
                called = true
                listOf(record("ANR"))
            }

        assertTrue(closed.isEmpty(), "API < 30'da liste boş olmalı")
        assertFalse(called, "okuyucu hiç çağrılmamalı: veri yok, uydurma yok")

        val open = ExitInfoPath.read(sdkInt = ExitInfoPath.MIN_SDK) { listOf(record("ANR")) }
        assertEquals(1, open.size, "API 30'da aynı çağrı kaydı döndürür")
    }

    /**
     * **Trace redaktörden geçer** (§8.4 #5). İki yön: sentinel sızmaz, *ve* döküm çöpe
     * çevrilmez (uygulama karesi okunur kalır).
     */
    @Test
    fun `trace de redaktorden gecer`() {
        val trace =
            """
            ----- pid 1234 at 2026-12-14 10:00:00 -----
            "main" prio=5 tid=1 Native
              | group="main" sCount=1 ucsCount=0
              at dev.eytb.playback.Decoder.wait(Decoder.kt:42)
              at android.os.MessageQueue.nativePollOnce(Native Method)
            url https://rr3---sn-4g5e6nsl.googlevideo.com/videoplayback?expire=1&id=SENTINEL-ID&sig=SENTINEL-SIG
            video dQw4w9WgXcQ kanal UC7f3aQqKANAL9c1bXyZ2mNx mail SENTINEL@example.com
            dosya /data/data/dev.eytb/files/SENTINEL.db
            """.trimIndent()

        val report = ExitInfoImporter.toReport(record("ANR", trace = trace, description = "https://x.googlevideo.com/videoplayback?id=SENTINEL-ID&sig=SENTINEL-SIG"), env)
        val dump = report.stack.joinToString("\n") + "\n" + report.exceptionMessage

        listOf("SENTINEL", "googlevideo.com", "dQw4w9WgXcQ", "UC7f3aQqKANAL9c1bXyZ2mNx").forEach { secret ->
            assertFalse(dump.contains(secret), "trace'te sızan değer: $secret")
        }
        // İkinci yön: redaksiyon dökümü çöpe çevirmedi.
        assertTrue(dump.contains("at dev.eytb.playback.Decoder.wait(Decoder.kt:42)"), "uygulama karesi korunur")
        assertTrue(dump.contains("nativePollOnce"), "sistem karesi korunur")
        assertTrue(dump.contains("<url>"))
    }

    /** 16 KB tavanı: ANR dökümü megabayt olabilir, dosya tavanı (64 KB) delinemez. */
    @Test
    fun `trace tavanindan sonrasi kesilir`() {
        val filler = (1..4000).joinToString("\n") { "  at dev.eytb.Karesi$it.koş(Karesi.kt:$it)" }
        val trace = filler + "\nTAIL-SENTINEL"
        val report = ExitInfoImporter.toReport(record("ANR", trace = trace), env)

        assertFalse(report.stack.joinToString("\n").contains("TAIL-SENTINEL"), "16 KB sonrası okunmaz")
        assertTrue(report.stack.size <= CrashReport.MAX_FRAMES + 1, "kare tavanı korunur: ${report.stack.size}")
        assertTrue(report.stack.last().endsWith("more"), "kesik olduğu yazılır: ${report.stack.last()}")
    }

    /** Seçim: 7 günden eski okunmaz, en çok 5 kayıt, damgadan eski kayıt **yeniden sayılmaz**. */
    @Test
    fun `secim penceresi tavan ve damga`() {
        val store = store()
        val marker = Files.createTempDirectory("eytb-exit-marker").toFile().resolve("marker.txt")
        val day = 24L * 60 * 60 * 1000
        val records =
            listOf(
                record("CRASH", stamp = now - 10 * day), // pencere dışı
                record("ANR", stamp = now - 1000),
                record("CRASH_NATIVE", stamp = now - 2000),
                record("SIGNALED", stamp = now - 3000),
                record("OTHER", stamp = now - 4000),
                record("CRASH", stamp = now - 5000),
                record("CRASH", stamp = now - 6000), // tavan dışı (6. uygun kayıt)
            )

        val first = ExitInfoImporter(store, marker, clock = { now }).import(records, env)
        assertEquals(5, first.imported, "en çok 5 kayıt")
        assertTrue(first.skipped >= 2, "pencere/tavan dışı atlanır")
        assertEquals(now - 1000, first.lastImportedMs)

        // İkinci açılış: aynı kayıtlar **yeniden** içe aktarılmaz (yoksa sayaç şişerdi).
        val second = ExitInfoImporter(store, marker, clock = { now }).import(records, env)
        assertEquals(0, second.imported)
        assertEquals(first.files, second.files, "Sil sonrası dirilmenin panzehiri: damga")

        // "Sil" crash/ dizinini boşaltır ama damga kalır → eski kayıt geri yazılmaz.
        store.clear()
        val third = ExitInfoImporter(store, marker, clock = { now }).import(records, env)
        assertEquals(0, third.imported, "silinen kayıt geri gelmemeli")
        assertTrue(store.files().isEmpty())
    }

    /** Aynı sebep tekrarı tek dosyada `×N` olur (§8.6), beş ayrı dosya açmaz. */
    @Test
    fun `ayni sebep tek dosyada sayilir`() {
        val store = store()
        val marker = Files.createTempDirectory("eytb-exit-marker2").toFile().resolve("marker.txt")
        val records = (1..4).map { record("ANR", stamp = now - it * 1000L) }
        val outcome = ExitInfoImporter(store, marker, clock = { now }).import(records, env)

        assertEquals(4, outcome.imported)
        assertEquals(1, outcome.files, "parmak izi başına tek dosya")
        val header = CrashReportText.readHeader(store.files().single().readText())
        assertEquals(4, header?.count)
    }

    private fun headerKeys(text: String): List<String> =
        text.substringBefore(CrashReportText.SEPARATOR)
            .lineSequence()
            .filter { it.startsWith("-") || it.contains(": ") }
            .filterNot { it.startsWith(" ") }
            .map { it.substringBefore(": ") }
            .toList()
}
