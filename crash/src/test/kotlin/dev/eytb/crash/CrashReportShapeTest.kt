/*
 * eytb — GPL-3.0. Kapalı alan listesi (ticket 73, spec §8.1) ve bağımlılık yolu denetimi
 * (§8.4 #3). Bu testler **yokluğu** kanıtlar: alan eklemek bilinçli bir karar olmak zorunda,
 * sızıntı ise bir derleme hatası.
 */

package dev.eytb.crash

import org.junit.jupiter.api.Test
import java.io.File
import java.lang.reflect.Modifier
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CrashReportShapeTest {
    /** §8.1'in kapalı listesi — birebir. Yeni alan buraya da yazılmadan derlenemez. */
    private val whitelist =
        setOf(
            "crashId",
            "count",
            "firstSeenMs",
            "lastSeenMs",
            "appVersionName",
            "appVersionCode",
            "appBuildType",
            "sdkInt",
            "androidRelease",
            "deviceModel",
            "deviceMaker",
            "deviceAbi",
            "threadName",
            "exceptionClass",
            "exceptionMessage",
            "stack",
            "causes",
            "oom",
            "heapUsedMb",
            "heapMaxMb",
            "playbackContext",
        )

    private fun fieldsOf(k: Class<*>): Set<String> =
        k.declaredFields
            .filterNot { it.isSynthetic }
            .filterNot { Modifier.isStatic(it.modifiers) }
            .map { it.name }
            .toSet()

    @Test
    fun `CrashReport kapali alan kumesi tasir`() {
        assertEquals(whitelist, fieldsOf(CrashReport::class.java))
    }

    @Test
    fun `cihaz kunyesi de kapali ve kullaniciya ait alan yok`() {
        assertEquals(
            setOf(
                "appVersionName",
                "appVersionCode",
                "appBuildType",
                "sdkInt",
                "androidRelease",
                "deviceModel",
                "deviceMaker",
                "deviceAbi",
                "heapUsedMb",
                "heapMaxMb",
            ),
            fieldsOf(CrashEnvironment::class.java),
        )
    }

    /**
     * Alan **adı** düzeyinde yasak: `installId`, `sessionId`, `userId`, `account`,
     * `channelId`, `videoId`, `pin`, `query`. Bunların hiçbiri ne raporda ne künyede.
     */
    @Test
    fun `kimlik ve kullanici alanlari yok`() {
        val forbidden = listOf("install", "session", "user", "account", "channel", "video", "pin", "query", "device_id", "advertising")
        val names = fieldsOf(CrashReport::class.java) + fieldsOf(CrashEnvironment::class.java)
        val hits = names.filter { name -> forbidden.any { name.lowercase().contains(it) } }
        assertTrue(hits.isEmpty(), "yasak alan(lar): $hits")
    }

    @Test
    fun `ayni istisna ayni parmak izini uretir`() {
        val a = sentinelReport("birinci")
        val b = sentinelReport("ikinci")
        assertEquals(a.crashId, b.crashId, "açıklama değişince parmak izi değişmemeli")
        assertEquals(8, a.crashId.length)
        assertTrue(a.crashId.all { it in "0123456789abcdef" })
    }

    @Test
    fun `farkli istisna sinifi farkli parmak izi`() {
        val env = TestEnv.environment()
        val one = CrashReport.capture(IllegalStateException("x"), "eytb-io", env, 1L)
        val two = CrashReport.capture(IllegalArgumentException("x"), "eytb-io", env, 1L)
        assertFalse(one.crashId == two.crashId)
    }

    @Test
    fun `yigin ve mesaj tavani modelde uygulanir`() {
        val long = "İ".repeat(500)
        val report = sentinelReport(long)
        assertEquals(CrashReport.MAX_MESSAGE_CHARS, report.exceptionMessage!!.length)
        assertTrue(report.stack.size <= CrashReport.MAX_FRAMES + 1)
    }
}

/**
 * §8.4 #3 — **derleme sınırı testi**. `:crash`'in build dosyasında hiçbir `project(...)`
 * bağımlılığı olamaz; `:policy`/`:lists`/`:data-index`/`:gate` de `:crash`'e bağlanamaz.
 * `ChannelId`, `VideoId`, `AllowList` tipleri `:crash` classpath'inde **yok**.
 */
class ModuleIsolationTest {
    private val root: File = projectRoot()

    @Test
    fun `crash modulu hicbir projeye bagimli degil`() {
        val build = File(root, "crash/build.gradle.kts")
        assertTrue(build.isFile, "bulunamadı: ${build.path}")
        // Yorumlar ayıklanır: KDoc bu modülün bağımlılıksız olduğunu **anlatırken**
        // modül adlarını anmak zorunda; kural kod hakkında, yorum hakkında değil.
        val code = code(build.readText())
        assertFalse(code.contains("project("), "':crash' bir projeye bağlanmış")
        assertFalse(code.contains(":policy"))
        assertFalse(code.contains(":lists"))
        assertFalse(code.contains(":gate"))
        assertFalse(code.contains(":data-index"))
        assertFalse(code.contains(":data-extractor"))
        assertFalse(code.contains("androidx"), ":crash Android'e bağlanmamalı")
        assertFalse(code.contains("okhttp"), "ağ yığını :crash'e giremez (§8.5)")
    }

    @Test
    fun `kural modulleri crash modulune baglanmaz`() {
        val guarded = listOf("policy", "lists", "data-index", "gate", "data-extractor", "auth")
        val offenders = mutableListOf<String>()
        for (module in guarded) {
            val build = File(root, "$module/build.gradle.kts")
            if (!build.isFile) continue
            if (code(build.readText()).contains(":crash")) offenders += module
        }
        assertTrue(offenders.isEmpty(), "şu modüller ':crash'e bağlanıyor: $offenders")
    }

    /** Kaynak düzeyinde de: `:crash` altında `dev.eytb.policy`/`lists`/`gate` importu yok. */
    @Test
    fun `crash kaynagi kural tiplerini import etmiyor`() {
        val sources = File(root, "crash/src/main/kotlin")
        assertTrue(sources.isDirectory)
        val imports =
            sources
                .walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .flatMap { file ->
                    file.readLines()
                        .filter { it.trimStart().startsWith("import ") }
                        .map { file.name to it.trim() }
                }.toList()
        val bad =
            imports.filter { (_, line) ->
                listOf("dev.eytb.policy", "dev.eytb.lists", "dev.eytb.gate", "dev.eytb.index", "dev.eytb.auth", "android.", "androidx.")
                    .any { line.contains(it) }
            }
        assertTrue(bad.isEmpty(), "sızan import(lar): $bad")
    }

    @Test
    fun `settings crash modulunu icerir`() {
        val settings = File(root, "settings.gradle.kts").readText()
        assertTrue(settings.contains("include(\":crash\")"), "':crash' settings.gradle.kts'te yok")
    }

    /** Kotlin/Gradle satır yorumlarını ayıklar: kural kod hakkında, açıklama hakkında değil. */
    private fun code(text: String): String =
        text.lineSequence()
            .filterNot { it.trimStart().startsWith("//") }
            .joinToString("\n")

    private fun projectRoot(): File {
        var dir = File(System.getProperty("user.dir")).absoluteFile
        while (true) {
            if (File(dir, "settings.gradle.kts").isFile) return dir
            dir = dir.parentFile ?: error("repo kökü bulunamadı (settings.gradle.kts)")
        }
    }
}
