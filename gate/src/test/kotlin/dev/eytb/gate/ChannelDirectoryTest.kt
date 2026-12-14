package dev.eytb.gate

import dev.eytb.policy.AllowList
import dev.eytb.policy.BudgetLedger
import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import dev.eytb.policy.PolicyEngine
import dev.eytb.policy.Profile
import dev.eytb.policy.ProfileId
import dev.eytb.policy.TimeOfDay
import dev.eytb.policy.TrustedClock
import dev.eytb.policy.VideoId
import dev.eytb.policy.Window
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Ticket 49 — **içe aktarma ölü doğdu**: `importChannels` kanalı kapılı kaynaktan
 * (`GatedContentSource.resolveChannel`) çözüyordu, kapı da haklı olarak "kanal izinli
 * değil" diyordu. Buradaki testler geri dönüşü kapatıyor: içe aktarma **gerçek** kapı
 * kurulmuşken çalışır, çünkü çözmeleme [ChannelDirectory]'den gelir; kapı ise içeriği
 * süzmeye **devam eder**.
 */
class ChannelDirectoryTest {

    private val izinli = ChannelId("UC" + "i".repeat(22))
    private val veritasium = ChannelId("UC" + "v".repeat(22))
    private val taklit = ChannelId("UC" + "t".repeat(22))

    private val video = VideoId("video-1")
    private val zone: ZoneId = ZoneId.of("Europe/Istanbul")
    private val now: LocalDateTime = LocalDateTime.of(2026, 12, 14, 12, 0)

    /** Her gün 06:00-23:59 açık, bütçe bol: testin konusu **üyelik**, zaman değil. */
    private fun motor(allow: Set<ChannelId>): PolicyEngine =
        PolicyEngine(
            profile =
                Profile(
                    id = ProfileId.DEFAULT,
                    name = "Çocuk",
                    position = 0,
                    allowList = AllowList(allow),
                    budget = Minutes(120),
                    window = Window(TimeOfDay(6, 0), TimeOfDay(23, 59)),
                ),
            ledger = BudgetLedger(),
            clock =
                TrustedClock.fresh(
                    zone = zone,
                    wallNow = { now.atZone(zone).toInstant() },
                    elapsedNow = { Duration.ZERO },
                ),
        )

    /**
     * Gerçek extractor'ın yerine geçen **künye** kaynağı: iki kanal çözer, üçüncüyü
     * çözmez. `resolveChannel` sayacı önemli — dizin bu metodu **hiç** çağırmamalı.
     */
    private class FakeSource : ContentSource {
        var resolveCalls = 0
        var uploadsFor: ChannelId? = null

        override fun resolveChannel(handleOrUrl: String): ChannelSummary? {
            resolveCalls++
            return null
        }

        override fun searchChannels(query: String): List<ChannelSummary> = emptyList()

        override fun channelUploads(channel: ChannelId, cursor: UploadsCursor?): UploadsPage =
            UploadsPage(emptyList(), null)

        override fun latestUploads(channel: ChannelId, max: Int): List<VideoSummary> =
            if (channel == uploadsFor) {
                listOf(VideoSummary(VideoId("video-1"), channel, "başlık", 60, null, null))
            } else {
                emptyList()
            }

        override fun streams(video: VideoId, option: String?): VideoStreams =
            throw IllegalStateException("bu test akış istemez")

        override fun related(video: VideoId): List<VideoSummary> = emptyList()
    }

    /** Test dizini: **kapıyı hiç görmez**, yalnız satır → künye. `/c/` yolunu çözmez. */
    private class HandlesDirectory(private val known: Map<String, ChannelLookup>) : ChannelDirectory {
        override fun lookupChannel(input: String): ChannelLookup? = known[input.trim()]
    }

    private fun directory(unlocked: Boolean = true): ChannelDirectory {
        val known =
            mapOf(
                "@veritasium" to ChannelLookup(veritasium, "Veritasium"),
                "https://www.youtube.com/@veritasium" to ChannelLookup(veritasium, "Veritasium"),
                "@taklit" to ChannelLookup(taklit, "Taklit"),
            )
        return ParentModeChannelDirectory(delegate = HandlesDirectory(known), isUnlocked = { unlocked })
    }

    /** Üretimdeki eşleme ([dev.eytb.AppContainer.importChannels]) — tek satır, aynı kural. */
    private fun importFrom(
        directory: ChannelDirectory,
        text: String,
        allow: Set<ChannelId>,
    ): ImportReport =
        ChannelImport.run(text, existing = allow) { line ->
            directory.lookupChannel(line)?.let { ChannelSummary(it.id, it.name, null) }
        }

    @Test
    fun `ice aktarma yeni kanali ekler`() {
        val allow = mutableSetOf(izinli)
        val source = FakeSource()
        source.uploadsFor = veritasium
        // **Gerçek** kapı, sahte çözücü yok: içerik kararı her çağrıda yeniden kuruluyor.
        val gated = GatedContentSource(source, { motor(allow) })

        // Başlangıç: kanal allowlist'te değil, kapı içeriği vermiyor.
        assertEquals(emptyList(), gated.latestUploads(veritasium))

        val report = importFrom(directory(), "https://www.youtube.com/@veritasium", allow)
        assertEquals(1, report.added.size, "içe aktarma yeni kanalı eklemeliydi: ${report.summary}")
        assertEquals(veritasium, report.added.single().channelId)
        assertEquals("Veritasium", report.added.single().name)
        assertTrue(ChannelImport.isChannelId(report.added.single().channelId.value))

        for (summary in report.added) allow += summary.channelId

        // Yazma sonrası: aynı kapı, aynı kaynak, tek değişen allowlist.
        assertEquals(2, allow.size)
        assertEquals(1, gated.latestUploads(veritasium).size)
        // Çözmeleme **kapıdan geçmedi**: kapılı kaynağın çözücüsü hiç çağrılmadı.
        assertEquals(0, source.resolveCalls, "içe aktarma ContentSource.resolveChannel çağırmamalı")
    }

    @Test
    fun `kanal dizini icerik dondurmez`() {
        // Alanlar **tam olarak** kimlik + ad. Video/akış/süre/indirme alanı eklenirse bu düşer.
        val alanlar = ChannelLookup::class.java.declaredFields.map { it.name }.toSet()
        assertEquals(setOf("id", "name"), alanlar)
        // Dönen türlerde de içerik yok (dönüş tipi eklentisi aynı yoldan sızabilirdi).
        val yasak = listOf("video", "stream", "duration", "download", "manifest", "url")
        val donenler =
            ChannelLookup::class.java.declaredMethods.map { it.name to it.returnType.name }
        for ((ad, tur) in donenler) {
            for (kelime in yasak) {
                assertTrue(
                    !tur.lowercase().contains(kelime),
                    "ChannelLookup.$ad() içerik türü döndürüyor: $tur",
                )
            }
        }
        // Arayüzün **tek** metodu var: ikinci bir metot içerik yolu açardı.
        val methods = ChannelDirectory::class.java.declaredMethods.filter { it.parameterCount > 0 }
        assertEquals(1, methods.size, "ChannelDirectory tek metot olmalı: lookupChannel")
        assertEquals(ChannelLookup::class.java, methods.single().returnType)
    }

    @Test
    fun `ice aktarma cocuk modunda cagrilamaz`() {
        val cocuk = directory(unlocked = false)
        assertNull(cocuk.lookupChannel("@veritasium"), "kilit kapalıyken künye verilmemeli")
        // Sonuç: hiçbir satır çözülmez, allowlist'e hiçbir şey yazılmaz.
        val report = importFrom(cocuk, "@veritasium", emptySet())
        assertEquals(0, report.added.size)
        assertEquals(listOf("@veritasium"), report.unresolved)

        // Kilit açıkken aynı dizin çözer: fark yalnız kilitten geliyor.
        assertEquals("Veritasium", directory(unlocked = true).lookupChannel("@veritasium")?.name)
    }

    @Test
    fun `ice aktarma ayni kanali iki kez eklemez`() {
        val allow = mutableSetOf(izinli)
        val ilk = importFrom(directory(), "@veritasium", allow)
        for (summary in ilk.added) allow += summary.channelId
        assertEquals(setOf(izinli, veritasium), allow)

        // İkinci tur: satır yeniden çözülür ama yazılmaz — idempotent.
        val ikinci = importFrom(directory(), "https://www.youtube.com/@veritasium", allow)
        assertEquals(0, ikinci.added.size)
        assertEquals(1, ikinci.duplicateCount)
        assertEquals(2, allow.size)
    }

    @Test
    fun `cozulemeyen satir listelenir`() {
        val allow = mutableSetOf(izinli)
        val report =
            importFrom(
                directory(),
                "https://www.youtube.com/c/bilinmeyen\n@veritasium\nhttps://youtube.com/user/eski",
                allow,
            )
        assertEquals(1, report.added.size)
        assertEquals(listOf(veritasium), report.added.map { it.channelId })
        // Satır **adıyla** görünür: sessiz yutma yok, veli düzeltip yeniden deneyebilir.
        assertEquals(
            listOf(
                "https://www.youtube.com/c/bilinmeyen",
                "https://youtube.com/user/eski",
            ),
            report.unresolved,
        )
        for (summary in report.added) allow += summary.channelId
        assertTrue(veritasium in allow)
        assertTrue(taklit !in allow)
    }
}
