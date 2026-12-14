/*
 * eytb — GPL-3.0. Yerel yazıcı kuralları (ticket 74, spec §8.6):
 * parmak izi dedupe, dosya/dizin tavanı, çökme döngüsü koruması.
 */

package dev.eytb.crash

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CrashStoreTest {
    @TempDir
    lateinit var tmp: File

    private var now = 1_000_000L
    private val clock = { now }

    private fun store(
        maxFiles: Int = 3,
        maxFileBytes: Long = 64L * 1024,
        dirCapBytes: Long = 192L * 1024,
        loopLimit: Int = 5,
        loopWindowMs: Long = 60_000L,
    ) = CrashStore(
        dir = File(tmp, "crash"),
        clock = clock,
        maxFiles = maxFiles,
        maxFileBytes = maxFileBytes,
        dirCapBytes = dirCapBytes,
        loopLimit = loopLimit,
        loopWindowMs = loopWindowMs,
    )

    /** `id` parmak izli, `frames` kareli rapor — gerçek rapor ~3–6 KB (§8.7). */
    private fun reportOf(
        id: String,
        frames: Int = 40,
    ): CrashReport =
        CrashReport.capture(
            throwable = boom("ağ hatası: $URL_SENTINEL"),
            threadName = "eytb-io",
            env = TestEnv.environment(),
            nowMs = now,
        ).copy(crashId = id, stack = (1..frames).map { "at dev.eytb.some.Clazz.method$it(Clazz.kt:$it)" })

    private fun dirBytes() = File(tmp, "crash").listFiles()?.sumOf { it.length() } ?: 0L

    @Test
    fun `ayni cokme tek dosyada sayilir`() {
        val s = store()
        s.write(reportOf("aaaaaaaa"))
        now += 61_000L
        val second = s.write(reportOf("aaaaaaaa"))
        now += 61_000L
        val third = s.write(reportOf("aaaaaaaa"))

        val files = File(tmp, "crash").listFiles { f -> f.name.endsWith(".txt") }!!.toList()
        assertEquals(1, files.size, "aynı parmak izi ikinci dosya açmamalı")
        assertEquals("aaaaaaaa.txt", files.single().name)
        assertEquals(3, third.count)
        assertEquals(CrashStore.Outcome.WRITTEN, second.outcome)

        // Sayaç başlıkta `×N`, gövde **yeniden yazılmadı** (aynı baytlar).
        val text = files.single().readText()
        assertTrue(text.contains("count: ×3"), "sayaç başlıkta değil: ${text.take(200)}")
        assertTrue(text.contains("---"))
        assertEquals(1, Regex("""(?m)^at dev\.eytb\.some\.Clazz\.method1\(""").findAll(text).count(), "gövde tekrar yazılmış")
    }

    @Test
    fun `tavan asilinca en eski silinir`() {
        val s = store(maxFiles = 3)
        for (id in listOf("aaa11111", "bbb22222", "ccc33333", "ddd44444")) {
            now += 1_000L
            s.write(reportOf(id))
        }
        val names = File(tmp, "crash").listFiles { f -> f.name.endsWith(".txt") }!!.map { it.name }.sorted()
        assertEquals(listOf("bbb22222.txt", "ccc33333.txt", "ddd44444.txt"), names)
        assertFalse(File(tmp, "crash/aaa11111.txt").exists(), "en eski silinmedi")
    }

    @Test
    fun `cokme dongusu disk doldurmaz`() {
        val s = store()
        // Aynı parmak izi, aynı 60 saniyelik pencere: 9 kez.
        val outcomes = (1..9).map { s.write(reportOf("eeee5555")).outcome }
        val file = File(tmp, "crash/eeee5555.txt")

        assertEquals(1, File(tmp, "crash").listFiles()!!.size, "döngü ikinci dosya açtı")
        assertTrue(file.readText().contains("count: ×9"), "sayaç artmaya devam etmeli: ${file.readText().take(120)}")
        assertEquals(List(5) { CrashStore.Outcome.WRITTEN }, outcomes.take(5))
        assertEquals(List(4) { CrashStore.Outcome.SUPPRESSED }, outcomes.drop(5))
        assertTrue(file.length() < 4096, "döngüde dosya büyüdü: ${file.length()} bayt")
        assertTrue(dirBytes() < 8 * 1024, "döngü disk büyüttü: ${dirBytes()} bayt")
    }

    @Test
    fun `cokme dongusu penceresi gecince yazma geri doner`() {
        val s = store()
        repeat(6) { s.write(reportOf("ffff6666")) }
        now += 61_000L // pencere dışında: karar sıfırlanır
        assertEquals(CrashStore.Outcome.WRITTEN, s.write(reportOf("ffff6666")).outcome)
    }

    /** 100 aynı çökme → **1 dosya, ~2 KB, başlıkta `×100`** (§8.6 son satır). */
    @Test
    fun `yuz ayni cokme tek kucuk dosya`() {
        val s = store()
        var last = CrashStore.Result(CrashStore.Outcome.WRITTEN, "", 0, null, 0)
        repeat(100) {
            now += 61_000L
            last = s.write(reportOf("9999abcd"))
        }
        val files = File(tmp, "crash").listFiles { f -> f.name.endsWith(".txt") }!!
        assertEquals(1, files.size)
        assertEquals(100, last.count)
        assertTrue(files.single().readText().contains("count: ×100"))
        assertTrue(files.single().length() < 4 * 1024, "100 çökme ${files.single().length()} bayt tuttu")
    }

    @Test
    fun `dosya tavani asilinca kirpilir ve rapor hala okunur`() {
        val s = store(maxFileBytes = 1024L)
        s.write(reportOf("7777aaaa", frames = 40))
        val file = File(tmp, "crash/7777aaaa.txt")
        assertTrue(file.length() <= 1024L + 64, "dosya tavanı delindi: ${file.length()}")
        val text = file.readText()
        assertTrue(text.contains("java.lang.IllegalStateException"), "başlık korunmalı")
        assertTrue(text.contains("kırpıldı"), "kırpma işareti yok")
        assertTrue(text.contains("crashId: "), "başlık korunmalı: ${text.take(120)}")
    }

    @Test
    fun `yazici sizinti tasimaz`() {
        val s = store()
        s.write(reportOf("5555bbbb"))
        val text = File(tmp, "crash/5555bbbb.txt").readText()
        assertFalse(text.contains("SENTINEL"))
        assertFalse(text.contains("googlevideo"))
    }
}
