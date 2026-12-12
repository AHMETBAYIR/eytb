package dev.eytb.gate

import dev.eytb.policy.AllowList
import dev.eytb.policy.BudgetLedger
import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import dev.eytb.policy.Minutes
import dev.eytb.policy.PolicyEngine
import dev.eytb.policy.Schedule
import dev.eytb.policy.TrustedClock
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * **İçerik kapısı**'nın değişmezi: kanalı **kanal allowlist**'te olmayan bir video
 * hiçbir yoldan oynanamaz. Buradaki her test, kapının bir çıkış yolunu kapatıyor.
 */
class GatedContentSourceTest {

    private val izinli = ChannelId("kanal-izinli")
    private val yabanci = ChannelId("kanal-yabanci")
    private val video = VideoId("video-1")

    private val zone: ZoneId = ZoneId.of("Europe/Istanbul")
    private val now: LocalDateTime = LocalDateTime.of(2026, 12, 14, 12, 0)

    /** Her gün 00:00-23:59 açık; bütçe bol. Kapının *zaman* değil *üyelik* testi için. */
    private fun motor(
        allowList: AllowList = AllowList(setOf(izinli)),
        budget: Minutes? = Minutes(120),
    ): PolicyEngine {
        val schedule = Schedule.everyDay(6, 0, 23, 59)
        val clock = TrustedClock(
            zone = zone,
            wallNow = { now.atZone(zone).toInstant() },
            monotonicNow = { Duration.ZERO },
        )
        return PolicyEngine(allowList, schedule, budget, BudgetLedger(), clock)
    }

    private fun summary(channel: ChannelId, id: String) = VideoSummary(
        videoId = VideoId(id),
        channelId = channel,
        title = "başlık $id",
        durationSeconds = 60,
        thumbnailUrl = null,
        isShort = false,
    )

    private fun streamsFor(channel: ChannelId) = VideoStreams(
        videoId = video,
        channelId = channel,
        title = "başlık",
        durationSeconds = 60,
        audioUrl = "https://media.example/audio",
        videoUrl = "https://media.example/video",
    )

    @Test
    fun `allowlist disi kanalin feed'i icin kaynaga hic gidilmez`() {
        val kaynak = RecordingSource()
        val kapi = GatedContentSource(kaynak, motor())

        val sonuc = kapi.channelUploads(yabanci, page = 0)

        assertEquals(emptyList<VideoSummary>(), sonuc)
        assertEquals(0, kaynak.totalCalls, "allowlist dışı kanal için ağ isteği bile olmamalı")
    }

    @Test
    fun `allowlist disi kanalin videosu icin oynatilabilir adres verilmez`() {
        val kaynak = RecordingSource().apply { streamsResult = streamsFor(yabanci) }
        val kapi = GatedContentSource(kaynak, motor())

        val hata = assertThrows<ContentDenied> { kapi.streams(video) }

        assertEquals(DenyReason.CHANNEL_NOT_ALLOWED, hata.reason)
    }

    @Test
    fun `allowlist'teki kanalin videosu icin adres verilir`() {
        val kaynak = RecordingSource().apply { streamsResult = streamsFor(izinli) }
        val kapi = GatedContentSource(kaynak, motor())

        val sonuc = kapi.streams(video)

        assertEquals("https://media.example/audio", sonuc.audioUrl)
    }

    @Test
    fun `feed baska kanallarin videolarini sizdirmaz`() {
        val kaynak = RecordingSource().apply {
            uploadsResult = listOf(summary(izinli, "a"), summary(yabanci, "b"), summary(izinli, "c"))
        }
        val kapi = GatedContentSource(kaynak, motor())

        val sonuc = kapi.channelUploads(izinli, page = 0)

        assertEquals(listOf(VideoId("a"), VideoId("c")), sonuc.map { it.videoId })
    }

    @Test
    fun `ilgili videolar allowlist disina cikmaz`() {
        val kaynak = RecordingSource().apply {
            relatedResult = listOf(summary(yabanci, "x"), summary(izinli, "y"))
        }
        val kapi = GatedContentSource(kaynak, motor())

        assertEquals(listOf(VideoId("y")), kapi.related(video).map { it.videoId })
    }

    @Test
    fun `bos allowlist hicbir sey dondurmez`() {
        val kaynak = RecordingSource().apply {
            uploadsResult = listOf(summary(izinli, "a"))
            relatedResult = listOf(summary(izinli, "a"))
            streamsResult = streamsFor(izinli)
        }
        val kapi = GatedContentSource(kaynak, motor(allowList = AllowList.EMPTY))

        assertEquals(emptyList<VideoSummary>(), kapi.channelUploads(izinli, page = 0))
        assertEquals(emptyList<VideoSummary>(), kapi.related(video))
        assertThrows<ContentDenied> { kapi.streams(video) }
    }

    @Test
    fun `butce tukendiginde indirilmis icerik dahil adres verilmez`() {
        val kaynak = RecordingSource().apply { streamsResult = streamsFor(izinli) }
        val kapi = GatedContentSource(kaynak, motor(allowList = AllowList(setOf(izinli)), budget = Minutes(0)))

        val hata = assertThrows<ContentDenied> { kapi.streams(video) }

        assertEquals(DenyReason.BUDGET_EXHAUSTED, hata.reason)
    }

    @Test
    fun `kaynak hata firlatirsa bu izin degildir`() {
        val kaynak = RecordingSource().apply { failOnStreams = true }
        val kapi = GatedContentSource(kaynak, motor())

        assertThrows<IllegalStateException> { kapi.streams(video) }
    }

    @Test
    fun `kanal cozme ebeveyn modunda serbesttir`() {
        val kaynak = RecordingSource().apply {
            channelResult = ChannelSummary(yabanci, "yabancı kanal", null)
        }
        val kapi = GatedContentSource(kaynak, motor())

        // Allowlist'te olmasa da ebeveyn kanalı eklemek için çözebilmeli.
        assertEquals("yabancı kanal", kapi.resolveChannel("@yabanci")?.name)
    }

    @Test
    fun `karar verilemeyen durumda kapali kalir`() {
        val kaynak = RecordingSource().apply { streamsResult = streamsFor(izinli) }
        // Bütçe yapılandırılmamış: sınırsız izleme varsayılamaz.
        val kapi = GatedContentSource(kaynak, motor(budget = null))

        val hata = assertThrows<ContentDenied> { kapi.streams(video) }

        assertEquals(DenyReason.NO_BUDGET_CONFIGURED, hata.reason)
    }

    /** Çağrıları sayan sahte kaynak: "kaynaga hiç gidilmedi" iddiasını kanıtlar. */
    private class RecordingSource : ContentSource {
        var totalCalls = 0
        var uploadsResult: List<VideoSummary> = emptyList()
        var relatedResult: List<VideoSummary> = emptyList()
        var streamsResult: VideoStreams? = null
        var channelResult: ChannelSummary? = null
        var failOnStreams = false

        override fun channelUploads(channel: ChannelId, page: Int): List<VideoSummary> {
            totalCalls++
            return uploadsResult
        }

        override fun streams(video: VideoId): VideoStreams {
            totalCalls++
            if (failOnStreams) throw IllegalStateException("kaynak patladı")
            return streamsResult ?: throw IllegalStateException("streamsResult ayarlanmadı")
        }

        override fun related(video: VideoId): List<VideoSummary> {
            totalCalls++
            return relatedResult
        }

        override fun resolveChannel(handleOrUrl: String): ChannelSummary? = channelResult

        override fun searchChannels(query: String): List<ChannelSummary> =
            listOfNotNull(channelResult)
    }
}
