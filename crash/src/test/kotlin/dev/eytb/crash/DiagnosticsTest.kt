/*
 * eytb — GPL-3.0. Ticket 76'nın cihazsız kanıtı: "Tanılama" kartının arka ucu.
 *
 * Kart bir Compose yüzeyi; sınanan şey **üretici**: özet sayıları, dışa aktarma metni ve
 * silme. Üçünün de tek bir sözleşmesi var — veli ne görüyorsa o gidiyor, ve "Sil" dediğinde
 * gerçekten siliniyor.
 */

package dev.eytb.crash

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiagnosticsTest {
    private val now = 1_700_000_000_000L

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

    private fun fixture(): Triple<CrashStore, java.io.File, Diagnostics> {
        val root = Files.createTempDirectory("eytb-diag").toFile()
        val store = CrashStore(root.resolve("crash"))
        return Triple(store, root, Diagnostics(store, root.resolve("crash-exports")))
    }

    private fun seed(store: CrashStore, message: String) {
        store.write(
            CrashReport.capture(
                java.io.IOException(message),
                "eytb-io",
                env,
                now - 2 * 24 * 60 * 60 * 1000L,
            ),
        )
    }

    private fun seedFirst(store: CrashStore) {
        store.write(CrashReport.capture(java.io.IOException("birinci"), "eytb-io", env, now - 60_000L))
    }

    /** İkinci kayıt **ayrı bir çağrı yeri**: parmak izi (sınıf + ilk uygulama karesi) ayrı olmalı. */
    private fun seedSecond(store: CrashStore) {
        store.write(CrashReport.capture(java.io.IOException("ikinci"), "eytb-io", env, now - 30_000L))
    }

    /**
     * **Dışa aktarma aynı redaktörden geçer.** İki yön:
     * 1. sentinel'ler (URL, video kimliği, kanal kimliği, e-posta, yol) dosyada **yok**;
     * 2. rapor çöpe çevrilmemiş — `java.io.IOException` ve kare okunur kalıyor.
     * Ayrıca dışa aktarma **tek** dosya: ikinci kez basmak eskisini bırakmaz.
     */
    @Test
    fun `disa aktarim ayni redaktorden gecer`() {
        val (store, root, diagnostics) = fixture()
        seed(
            store,
            "https://rr3---sn-4g5e6nsl.googlevideo.com/videoplayback?expire=1&id=SENTINEL-ID&sig=SENTINEL-SIG " +
                "dQw4w9WgXcQ UC7f3aQqKANAL9c1bXyZ2mNx SENTINEL@example.com /data/data/dev.eytb/files/SENTINEL.db",
        )

        val file = assertNotNull(diagnostics.write(), "kayıt varken dosya üretilmeli")
        val text = file.readText()

        listOf("SENTINEL", "googlevideo.com", "dQw4w9WgXcQ", "UC7f3aQqKANAL9c1bXyZ2mNx").forEach { secret ->
            assertFalse(text.contains(secret), "dışa aktarılan dosyada sızan değer: $secret")
        }
        assertTrue(text.contains("java.io.IOException"), "rapor okunur kalmalı (ikinci yön)")
        assertTrue(text.contains("<url>"), "URL maskesi görünür olmalı")
        assertEquals(Diagnostics.EXPORT_NAME, file.name)

        // Tek dosya sözü: iki kez "Dışa aktar" → dizinde hâlâ 1 dosya.
        diagnostics.write()
        val exports = root.resolve("crash-exports").listFiles()!!.filter { it.isFile }
        assertEquals(1, exports.size, "eski dışa aktarma birikmez: ${exports.map { it.name }}")
    }

    /** **Silme gerçekten siler**: çökme dosyaları *ve* dışa aktarma kopyası. */
    @Test
    fun `tam kayitlar redakte edilmis metni ve dosya adini tasir`() {
        val (store, _, diagnostics) = fixture()
        seed(
            store,
            "https://rr3---sn-4g5e6nsl.googlevideo.com/videoplayback?expire=1&id=SENTINEL-ID&sig=SENTINEL-SIG " +
                "dQw4w9WgXcQ",
        )
        val record = diagnostics.records().single()
        assertTrue(record.fileName.endsWith(".txt"))
        assertTrue(record.text.contains("java.io.IOException"), "istisna sınıfı okunur kalmalı")
        assertTrue(record.text.contains("<url>"), "URL maskesi görünmeli")
        listOf("SENTINEL", "googlevideo.com", "dQw4w9WgXcQ").forEach { secret ->
            assertFalse(record.text.contains(secret), "kayıtta sızan değer: $secret")
        }
    }

    @Test
    fun `oynatma baglami satirinda video kimligi gorunur adres gizlenir`() {
        val report =
            CrashReport.capture(
                IllegalStateException("boom"),
                "main",
                env,
                now,
                playbackContext = "video=dQw4w9WgXcQ · title=\"Örnek\" · yol=HLS_VOD · kaynak=https://rr1---sn-x.googlevideo.com/x?sig=GIZLI",
            )
        val rendered = CrashReportText.render(report)
        assertTrue(rendered.contains("playback: video=dQw4w9WgXcQ · title=\"Örnek\" · yol=HLS_VOD"), "oynatma bağlamı okunur kalmalı")
        val redacted = CrashRedactor.redactLines(rendered.lineSequence().toList()).joinToString("\n")
        assertTrue(redacted.contains("playback: video=dQw4w9WgXcQ"), "yeniden redaksiyon video kimliğini silmemeli")
        assertFalse(redacted.contains("googlevideo.com"), "URL sızmamalı")
        assertFalse(redacted.contains("GIZLI"), "imza sızmamalı")
    }

    @Test
    fun `silme gercekten siler`() {
        val (store, root, diagnostics) = fixture()
        seedFirst(store)
        seedSecond(store)
        assertNotNull(diagnostics.write())
        assertEquals(2, diagnostics.digest().fileCount)
        assertEquals(2, store.files().size)

        val removed = diagnostics.clear()

        assertEquals(3, removed, "2 çökme + 1 dışa aktarma")
        assertEquals(0, store.files().size)
        assertTrue(root.resolve("crash").listFiles()?.isEmpty() != false)
        assertNull(
            diagnostics.write(),
            "silindikten sonra dışa aktarılacak bir şey yok: boş dosya paylaşılmaz",
        )
        assertEquals(0, diagnostics.digest().fileCount)
        assertEquals(0, diagnostics.digest().totalSeen)
        assertNull(diagnostics.digest().lastSeenMs)
    }

    /** Kartın satırı **dosyalardan** okunur: 2 dosya, toplam 3 görülme, en yenisi 2 gün önce. */
    @Test
    fun `ozet sayilari dosyalardan gelir`() {
        val (_, _, diagnostics) = fixture()
        val store = CrashStore(Files.createTempDirectory("eytb-diag2").toFile())
        val dir = store.dir
        val older = now - 5 * 24 * 60 * 60 * 1000L
        val newer = now - 2 * 24 * 60 * 60 * 1000L

        // İki dosya: biri ×2, biri ×1 — sayaç başlıklardan okunur, dosya sayısından değil.
        // Aynı `throwable` iki kez yazılıyor: parmak izi (sınıf + ilk kare) aynı olsun, yani
        // "aynı çökme iki kez" gerçekten aynı kayıt olsun (ayrı satırda üretmek ayrı dosya açar).
        val repeated = IllegalStateException("a")
        CrashStore(dir, clock = { older }, loopLimit = 100).let { s ->
            val report = CrashReport.capture(repeated, "main", env, older)
            s.write(report)
            s.write(report)
        }
        CrashStore(dir, clock = { newer }, loopLimit = 100).write(
            CrashReport.capture(IllegalArgumentException("b"), "main", env, newer),
        )

        val digest = Diagnostics(store, Files.createTempDirectory("eytb-diag3").toFile()).digest()
        assertEquals(2, digest.fileCount)
        assertEquals(3, digest.totalSeen)
        assertEquals(newer, digest.lastSeenMs)
        assertTrue(digest.bytes > 0)
        // Boş kenar: hiç kayıt yokken özet "var" demez.
        assertEquals(0, diagnostics.digest().fileCount)
    }
}
