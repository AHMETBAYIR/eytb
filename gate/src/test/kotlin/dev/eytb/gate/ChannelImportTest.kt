package dev.eytb.gate

import dev.eytb.policy.ChannelId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Ticket 15 — kanal listesi içe aktarma. Kanıt **karar düzeyinde**: yazma allowlist
 * deposunun işi, buradaki sözleşme "hangi satır çözüldü, hangisi yazılabilir kimlik".
 */
class ChannelImportTest {
    private val a = "UCa" + "a".repeat(21)
    private val b = "UCb" + "b".repeat(21)
    private val c = "UCc" + "c".repeat(21)

    private fun summary(id: String, name: String = "Kanal $id") = ChannelSummary(ChannelId(id), name, null)

    private val known =
        mapOf(
            "https://www.youtube.com/channel/$a" to summary(a, "Alfa"),
            "https://www.youtube.com/@beta" to summary(b, "Beta"),
            // Handle da çözülür: extractor `@beta`yı kanal adresine normalize ediyor.
            "@beta" to summary(b, "Beta"),
            "https://www.youtube.com/channel/UCgamma" to summary(c, "Gama"),
        )

    private fun resolver(log: MutableList<String> = mutableListOf()) = { line: String ->
        log += line
        known[line]
    }

    private fun newPipeJson(vararg urls: String) =
        """{"app_version":"0.22.0","app_version_int":992,"subscriptions":[""" +
            urls.withIndex().joinToString(",") { (i, url) ->
                """{"service_id":0,"url":"$url","name":"K$i"}"""
            } +
            "]}"

    @Test
    fun `newpipe json ice aktarilir`() {
        val log = mutableListOf<String>()
        val report =
            ChannelImport.run(
                newPipeJson("https://www.youtube.com/channel/$a", "https://www.youtube.com/@beta"),
                existing = emptySet(),
                resolve = resolver(log),
            )

        // Kanallar JSON'dan çıkarıldı, sırası korundu ve ada göre raporlandı.
        assertEquals(listOf(a, b), report.added.map { it.channelId.value })
        assertEquals(listOf("Alfa", "Beta"), report.added.map { it.name })
        assertEquals(0, report.duplicateCount)
        assertEquals(emptyList(), report.unresolved)
        assertEquals("2 eklendi, 0 zaten vardı, 0 çözülemedi", report.summary)
        // Yamuk JSON değil, gerçek dosya biçimi: kök `subscriptions` dizisi okundu.
        assertEquals(2, log.size)
    }

    @Test
    fun `newpipe json youtube disi abonelik ice aktarilmaz`() {
        val log = mutableListOf<String>()
        val json =
            """{"subscriptions":[{"service_id":0,"url":"https://www.youtube.com/@beta"},""" +
                """{"service_id":1,"url":"https://soundcloud.com/biri"}]}"""
        val report = ChannelImport.run(json, existing = emptySet(), resolve = resolver(log))

        assertEquals(listOf(b), report.added.map { it.channelId.value })
        // SoundCloud satırı nuclei hiç sorulmadı: YouTube kanalı değil, "çözülemedi" de değil.
        assertEquals(listOf("https://www.youtube.com/@beta"), log)
        assertEquals(emptyList(), report.unresolved)

        // Bozuk JSON sessizce yutulmaz: düz metin olarak okunur, satır raporlanır.
        val broken = ChannelImport.run("""{"subscriptions":[{"url":""", emptySet()) { null }
        assertEquals(listOf("""{"subscriptions":[{"url":"""), broken.unresolved)
    }

    @Test
    fun `duz metin liste ice aktarilir`() {
        val text =
            """
            # yorum satırı
            https://www.youtube.com/channel/$a
            @beta

            // ikinci yorum
            https://www.youtube.com/channel/UCgamma
            """.trimIndent()

        val report = ChannelImport.run(text, existing = emptySet(), resolve = resolver())

        assertEquals(listOf(a, b, c), report.added.map { it.channelId.value })
        assertEquals("3 eklendi, 0 zaten vardı, 0 çözülemedi", report.summary)
    }

    @Test
    fun `cozulemeyen satir sessizce yutulmaz`() {
        val text = "https://www.youtube.com/@beta\nhttps://www.youtube.com/@yokboyle\nrubbish"
        val report = ChannelImport.run(text, existing = emptySet(), resolve = resolver())

        assertEquals(listOf(b), report.added.map { it.channelId.value })
        // İki satır **adıyla** raporlanıyor; "1 çözülemedi" tek başına yeterli değil.
        assertEquals(listOf("https://www.youtube.com/@yokboyle", "rubbish"), report.unresolved)
        assertEquals("1 eklendi, 0 zaten vardı, 2 çözülemedi", report.summary)

        // Çözücü istisna fırlatsa da satır kaybolmaz.
        val thrown =
            ChannelImport.run("patlayan", emptySet()) { error("ağ yok") }
        assertEquals(listOf("patlayan"), thrown.unresolved)
        assertTrue(thrown.added.isEmpty())
    }

    @Test
    fun `ayni kanal iki kez eklenmez`() {
        val first = ChannelImport.run("https://www.youtube.com/@beta", emptySet(), resolver())
        assertEquals(1, first.added.size)

        // İkinci tur: aynı satır → eklenen yok, "zaten vardı" 1. Yazma idempotent.
        val second =
            ChannelImport.run(
                "https://www.youtube.com/@beta",
                first.added.map { it.channelId }.toSet(),
                resolver(),
            )
        assertEquals(emptyList(), second.added)
        assertEquals(1, second.duplicateCount)
        assertEquals("0 eklendi, 1 zaten vardı, 0 çözülemedi", second.summary)

        // Aynı kanal **tek dosyada** iki kez: biri eklenir, biri tekrar sayılır.
        val same =
            ChannelImport.run(
                "@beta\nhttps://www.youtube.com/@beta",
                emptySet(),
                resolver(),
            )
        assertEquals(1, same.added.size)
        assertEquals(1, same.duplicateCount)
    }

    @Test
    fun `yarim cozulmus kimlik yazilmaz`() {
        // Extractor `/c/` ve `/user/` yolunu çözemeyince çözülmemiş parçayı kimlik sanıyor;
        // kimlik doğrulaması bu üç biçimi de reddetmeli.
        val halfResolved =
            mapOf(
                "https://www.youtube.com/c/kirpik" to summary("kirpik"),
                "https://www.youtube.com/user/kanal" to summary("channel/UC" + "d".repeat(22)),
                "https://www.youtube.com/channel/UCkisa" to summary("UCkisa"),
            )

        for ((line, summary) in halfResolved) {
            val report = ChannelImport.run(line, emptySet()) { summary }
            assertEquals(emptyList(), report.added, "yarım kimlik yazıldı: $line")
            assertEquals(listOf(line), report.unresolved)
            assertTrue(report.summary.startsWith("0 eklendi"))
        }

        assertTrue(ChannelImport.isChannelId(a))
        assertTrue(!ChannelImport.isChannelId("UCkisa"))
        assertTrue(!ChannelImport.isChannelId("channel/$a"))
        assertTrue(!ChannelImport.isChannelId("$a/featured"))
        assertTrue(!ChannelImport.isChannelId("@beta"))

        // Boş girdi: ne eklenen ne raporlanan satır var — sessiz "0 çözülemedi" doğru.
        assertNull(ChannelImport.parse("").firstOrNull())
    }
}
