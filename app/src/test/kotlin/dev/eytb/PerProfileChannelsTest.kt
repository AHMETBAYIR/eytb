package dev.eytb

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Profil başına kanal ekleme** (2026-12-17, kullanıcı bildirimi: "profil başına kanal ekleme
 * sorunlu çalışıyor, ebeveyn denetim sayfasında daha kolay yap"). Ebeveyn ekranı artık hedef
 * profili seçip açık profili değiştirmeden o profilin kanallarını ekler/kaldırır/tavanlar;
 * ekleme, içe aktarma ve kanal listesi aynı hedefe okur/yazar.
 */
class PerProfileChannelsTest {

    private fun source(path: String): String =
        listOf(File("src/main/kotlin/dev/eytb/$path"), File("app/src/main/kotlin/dev/eytb/$path"))
            .firstOrNull { it.isFile }?.readText()
            ?: error("kaynak bulunamadı: $path")
    private fun repoSource(path: String): String = File(repoRoot(), path).readText()

    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return dir ?: error("repo kökü bulunamadı")
    }

    @Test
    fun `depo ve container profil parametreli kanal islemleri sunar`() {
        val store = repoSource("app/src/main/kotlin/dev/eytb/ParentStore.kt")
        listOf(
            "fun addChannel(profile: ProfileId, id: ChannelId, name: String): Boolean",
            "fun removeChannel(profile: ProfileId, id: ChannelId)",
            "fun cap(profile: ProfileId, id: ChannelId): Minutes?",
            "fun saveCap(profile: ProfileId, id: ChannelId, minutes: Minutes?): Boolean",
        ).forEach { assertTrue(it in store, "ParentStore eksik: $it") }
        // Eski (aktif profil) imzalar korunur: mevcut çağıranlar kırılmaz.
        assertTrue("fun addChannel(id: ChannelId, name: String): Boolean = addChannel(activeProfileId(), id, name)" in store)
        assertTrue("fun removeChannel(id: ChannelId) = removeChannel(activeProfileId(), id)" in store)

        val holder = repoSource("app/src/main/kotlin/dev/eytb/ChannelHolder.kt")
        listOf(
            "fun allowlist(profile: ProfileId): List<ChannelId>",
            "fun addChannel(",
            "profile: ProfileId = c.store.activeProfileId()",
            "fun removeChannel(",
            "fun importChannels(",
            "fun channelCap(",
            "fun saveChannelCap(",
            "c.store.addChannel(profile, summary.channelId, summary.name)",
            "c.store.removeChannel(profile, id)",
            "c.store.saveCap(profile, id, minutes)",
            "c.store.allowlistIds(profile)",
        ).forEach { assertTrue(it in holder, "ChannelHolder eksik: $it") }

        val container = repoSource("app/src/main/kotlin/dev/eytb/AppContainer.kt")
        listOf(
            "fun allowlist(profile: ProfileId): List<ChannelId> = channels.allowlist(profile)",
            "fun channelLabel(profile: ProfileId, id: ChannelId): String",
            "profile: ProfileId = store.activeProfileId()",
            "channels.addChannel(summary, profile)",
            "channels.removeChannel(id, profile)",
            "channels.saveChannelCap(id, minutes, profile)",
            "channels.importChannels(text, profile)",
        ).forEach { assertTrue(it in container, "AppContainer eksik: $it") }
    }

    @Test
    fun `ebeveyn ekrani hedef profil secimi ve tum kanal kartlarinda ayni hedefi kullanir`() {
        val parent = repoSource("app/src/main/kotlin/dev/eytb/ParentScreen.kt")
        // Seçici: profiller çip olarak listelenir, seçim açık profili değiştirmez.
        assertTrue("EytbSectionTitle(\"Kanal ekleme profili\")" in parent)
        assertTrue("FilterChip(" in parent)
        assertTrue("onClick = { editingProfileId = profile.id }" in parent)
        assertTrue("val editingProfile = profiles.firstOrNull { it.id == editingProfileId } ?: activeProfile" in parent)
        assertTrue("Şu an düzenlenen: \${editingProfile.name}" in parent)
        assertTrue("switchProfile(" !in parent, "hedef seçimi açık profile dokunmamalı")

        // Ekleme / kanal listesi / tavanlar / kaldırma / içe aktarma: hepsi editingProfile.
        assertTrue("val channels = remember(revision, editingProfile.id) { container.allowlist(editingProfile.id) }" in parent)
        assertTrue("val target = editingProfile" in parent)
        assertTrue("val added = container.addChannel(summary, target.id)" in parent)
        assertTrue("container.channelLabel(editingProfile.id, id)" in parent)
        assertTrue("container.channelCap(id, editingProfile.id)" in parent)
        assertTrue("container.saveChannelCap(id, minutes, editingProfile.id)" in parent)
        assertTrue("container.removeChannel(id, editingProfile.id)" in parent)
        assertTrue("profileId = editingProfile.id" in parent)
        assertTrue("EytbSectionTitle(\"Kanallar — \${editingProfile.name}\")" in parent)
        assertTrue("Eklenen kanal \\\"\${editingProfile.name}\\\" profiline yazılır." in parent)

        // Kart sırası: seçici + kanal ekle + içe aktar, kanal listesinden önce gelir (kolaylık).
        val selectorAt = parent.indexOf("Kanal ekleme profili")
        val addAt = parent.indexOf("kanal ekle\n")
        val listAt = parent.indexOf("mevcut kanallar")
        assertTrue(selectorAt in 0 until addAt, "seçici kanal ekle'den önce")
        assertTrue(addAt in 0 until listAt, "kanal ekle kartı kanal listesinden önce")

        val importSection = repoSource("app/src/main/kotlin/dev/eytb/ImportSection.kt")
        assertTrue("container.importChannels(pasted, profileId)" in importSection)
        assertTrue("Eklenen kanallar \\\"\$profileName\\\" profiline yazılır." in importSection)
    }
}
