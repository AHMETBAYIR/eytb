package dev.eytb

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Ticket 15 — "yalnız **ebeveyn modu**'nda çalışır; çocuk modunda görünmez".
 *
 * Bu depoda `androidTest` yok (Compose semantiği emülatörsüz okunamıyor), bu yüzden kanıt
 * **yüzey sayısı** üzerinden veriliyor: içe aktarma tek bir çağrı noktasından çiziliyor
 * ([ParentScreen]) ve o ekran yalnız `unlocked` iken kuruluyor ([EytbRoot]). İkinci bir
 * çağrı noktası eklemek, çocuk modunda da görünen ikinci bir yüzey demek olurdu — test
 * bunu kırar. Kural metin değil, çağrı grafiği: `ImportSection(container)` bir kez.
 */
class ChannelImportSurfaceTest {
    private fun appSources(): List<File> {
        val root =
            listOf(File("src/main/kotlin/dev/eytb"), File("app/src/main/kotlin/dev/eytb"))
                .firstOrNull { it.isDirectory }
        requireNotNull(root) {
            "app kaynakları bulunamadı (cwd=${File("").absolutePath})"
        }
        return root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    @Test
    fun `cocuk modunda gorunmez`() {
        val sources = appSources()

        // 1) Çizim tek yerden: ParentScreen. Yeni bir çağrı = çocuk modunda olası yüzey.
        // (2026-12-17: hedef profil parametresi eklendi → `ImportSection(container = …, profileId = …)`.)
        val callSites =
            sources
                .filter { file ->
                    file.name != "ImportSection.kt" && "ImportSection(" in file.readText()
                }
                .map { it.name }
                .sorted()
        assertEquals(listOf("ParentScreen.kt"), callSites)
        val parent = sources.single { it.name == "ParentScreen.kt" }.readText()
        assertEquals(
            1,
            Regex("""ImportSection\(""").findAll(parent).count(),
            "içe aktarma ParentScreen'de tek çağrı olmalı",
        )
        assertTrue(
            "profileId = editingProfile.id" in parent && "profileName = editingProfile.name" in parent,
            "içe aktarma seçili hedef profile yazmalı",
        )

        // 2) Ebeveyn ekranı yalnız kilit açıkken kuruluyor; kilit kapalıyken PIN kapısı çiziliyor.
        val root = sources.single { it.name == "EytbRoot.kt" }.readText()
        assertTrue(
            root.contains("Screen.Parent -> if (unlocked)"),
            "ebeveyn rotası kilit denetiminden geçmiyor",
        )
        assertTrue(
            root.contains("} else {\n            PinGateScreen("),
            "kilit kapalıyken PIN kapısı çizilmiyor",
        )
    }
}
