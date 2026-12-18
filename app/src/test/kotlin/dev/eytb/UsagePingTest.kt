package dev.eytb

import com.grack.nanojson.JsonParser
import java.io.File
import java.security.SecureRandom
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Anonim kullanım sayacı sözleşmesi (ADR-0041) — saf mantık + kaynak kablolaması. */
class UsagePingTest {

    @Test
    fun `gonderim karari - varsayilan acik gunluk sinir ve ag kapisi`() {
        val url = "https://usage.example.com/ping"
        assertTrue(UsagePing.shouldSend(true, false, url, null, "2026-12-18"))
        assertTrue(UsagePing.shouldSend(true, false, url, "2026-12-17", "2026-12-18"))
        assertFalse(UsagePing.shouldSend(true, false, url, "2026-12-18", "2026-12-18"), "günde en fazla 1")
        assertFalse(UsagePing.shouldSend(false, false, url, null, "2026-12-18"), "anahtar kapalı")
        assertFalse(UsagePing.shouldSend(true, true, url, null, "2026-12-18"), "çevrimdışı")
        assertFalse(UsagePing.shouldSend(true, false, "", null, "2026-12-18"), "uç nokta yok")
        assertFalse(UsagePing.shouldSend(true, false, "http://usage.example.com/ping", null, "2026-12-18"))
    }

    @Test
    fun `uc nokta yalniz https ve gecerli host`() {
        assertTrue(UsagePing.endpointUsable("https://usage.example.com/ping"))
        assertTrue(UsagePing.endpointUsable(" https://usage.example.com/ping "))
        assertFalse(UsagePing.endpointUsable("http://usage.example.com/ping"))
        assertFalse(UsagePing.endpointUsable("https://"))
        assertFalse(UsagePing.endpointUsable(""))
    }

    @Test
    fun `kurulum kimligi 32 hex rastgele ve cihaz kimliginden bagimsiz`() {
        val a = UsagePing.newInstallId(SecureRandom())
        val b = UsagePing.newInstallId(SecureRandom())
        assertTrue(Regex("[0-9a-f]{32}").matches(a))
        assertTrue(UsagePing.isValidInstallId(a))
        assertNotEquals(a, b)
        assertFalse(UsagePing.isValidInstallId("123"))
        assertFalse(UsagePing.isValidInstallId("Z".repeat(32)))
    }

    @Test
    fun `yuk yalniz dort alan icerir ve hassas alan tasimaz`() {
        val id = "0123456789abcdef0123456789abcdef"
        val json = UsagePing.payloadJson(id, "0.12.24", 45L, 36)
        val obj = JsonParser.`object`().from(json)
        assertEquals(setOf("id", "version", "versionCode", "api"), obj.keys)
        assertEquals(id, obj.getString("id"))
        assertEquals("0.12.24", obj.getString("version"))
        assertEquals(45L, obj.getLong("versionCode"))
        assertEquals(36L, obj.getLong("api").toLong())
        listOf(
            "video", "channel", "history", "profile", "pin", "androidId", "advertising",
            "device", "title", "url", "email", "location", "imei", "mac",
        ).forEach { forbidden ->
            assertFalse(json.contains(forbidden, ignoreCase = true), "yasak alan sızdı: $forbidden")
        }
    }

    @Test
    fun `varsayilan acik ve arayuz kablolamasi`() {
        val store = repoFile("app/src/main/kotlin/dev/eytb/ParentStore.kt").readText()
        assertTrue("fun usageCounterEnabled(): Boolean = prefs.getBoolean(KEY_USAGE_COUNTER, true)" in store)
        assertTrue("const val KEY_USAGE_COUNTER = \"usage_counter_enabled\"" in store)
        assertTrue("fun saveUsageCounterEnabled(enabled: Boolean)" in store)
        assertTrue("fun usageInstallId(): String" in store)
        assertTrue("KEY_USAGE_INSTALL_ID" in store)
        assertTrue("fun usagePingDay(): String?" in store)
        assertTrue("fun saveUsagePingDay(day: String)" in store)

        val screen = repoFile("app/src/main/kotlin/dev/eytb/ParentScreen.kt").readText()
        assertTrue("\"Anonim kullanım sayacı\"" in screen)
        assertTrue("container.usageCounterEnabled()" in screen)
        assertTrue("container.saveUsageCounterEnabled(enabled)" in screen)
        assertTrue("checked = usageCounterOn" in screen)
        assertTrue("sunucu IP saklamaz" in screen)

        val container = repoFile("app/src/main/kotlin/dev/eytb/AppContainer.kt").readText()
        assertTrue("fun startUsagePing()" in container)
        assertTrue("UsagePing.payloadJson(" in container)
        assertTrue("UsagePing.shouldSend(" in container)
        assertTrue("store.saveUsagePingDay(today)" in container)
        assertTrue("\"Content-Type\" to listOf(\"application/json\")" in container)
        assertTrue("UsagePing.endpoint()" in container)
        assertTrue("if (!store.usageCounterEnabled()) return" in container)

        val app = repoFile("app/src/main/kotlin/dev/eytb/EytbApplication.kt").readText()
        assertTrue(Regex("startUsagePing\\(\\)").findAll(app).count() >= 2, "açılış + önplan kenarı")
    }

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return File(dir ?: error("repo kökü yok"), relative)
    }
}
