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
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Canlı yayın da kapıdan geçer** (ticket 37, ADR-0001).
 *
 * Canlı desteği yeni bir içerik yolu **açmadı**: canlı sekmesi bir *liste* (izin değil),
 * oynatma ise aynı [ContentSource.streams] çağrısı. Bu sınıf iki iddiayı kilitliyor:
 *
 * 1. Allowlist dışı kanalın canlı sekmesi **hiç sorulmaz** (`delegate` çağrılmaz) — ağ isteği
 *    bile yok; satırlar kanal bazında süzülür (canlı sekme başka kanal karıştırabilir).
 * 2. Canlı bir akış da olsa kapı kararı değişmez: izin yoksa `ContentDenied`, izin varsa
 *    `isLive` bayrağı **korunur** (kapı bayrağı yorumlamaz, kararı verir).
 */
class LiveGateTest {

    private val izinli = ChannelId("kanal-izinli")
    private val yabanci = ChannelId("kanal-yabanci")
    private val zone: ZoneId = ZoneId.of("Europe/Istanbul")
    private val now: LocalDateTime = LocalDateTime.of(2026, 12, 13, 12, 0)

    private fun motor(): PolicyEngine {
        val clock = TrustedClock.fresh(
            zone = zone,
            wallNow = { now.atZone(zone).toInstant() },
            elapsedNow = { Duration.ZERO },
        )
        return PolicyEngine(
            profile = Profile(
                id = ProfileId.DEFAULT,
                name = "Çocuk",
                position = 0,
                allowList = AllowList(setOf(izinli)),
                budget = Minutes(120),
                window = Window(TimeOfDay(6, 0), TimeOfDay(23, 59)),
            ),
            ledger = BudgetLedger(),
            clock = clock,
        )
    }

    private fun liveSummary(channel: ChannelId, id: String) = VideoSummary(
        videoId = VideoId(id),
        channelId = channel,
        title = "Canlı yayın",
        durationSeconds = -1,
        thumbnailUrl = null,
        isShort = null,
        isLive = true,
    )

    private fun track(url: String, isVideoOnly: Boolean, itag: Int) = StreamTrack(
        url = url,
        itag = itag,
        mimeType = if (isVideoOnly) "video/mp4" else "audio/mp4",
        codecs = if (isVideoOnly) "avc1.4d401f" else "mp4a.40.2",
        bitrate = 1_000_000,
        durationMs = null,
        initRange = null,
        indexRange = null,
        isVideoOnly = isVideoOnly,
    )

    /** Canlı bir `VideoStreams`: aralık yok, DASH manifesti yok, HLS var. */
    private fun liveStreams(channel: ChannelId) = VideoStreams(
        videoId = VideoId("canli-1"),
        channelId = channel,
        title = "Canlı yayın",
        durationSeconds = 0,
        audio = track("https://media.example/a", isVideoOnly = false, itag = 140),
        video = track("https://media.example/v", isVideoOnly = true, itag = 134),
        audioDashManifest = "",
        videoDashManifest = "",
        isLive = true,
        liveHlsUrl = "https://manifest.example/live.m3u8",
    )

    private class FakeSource(
        private val live: Map<ChannelId, List<VideoSummary>>,
        private val streams: VideoStreams,
    ) : ContentSource {
        var liveCalls = 0
            private set

        override fun channelUploads(channel: ChannelId, cursor: UploadsCursor?): UploadsPage =
            UploadsPage(emptyList(), next = null)

        override fun latestUploads(channel: ChannelId, max: Int): List<VideoSummary> = emptyList()

        override fun channelLive(channel: ChannelId): List<VideoSummary> {
            liveCalls += 1
            return live[channel].orEmpty()
        }

        override fun streams(video: VideoId, option: String?): VideoStreams = streams

        override fun related(video: VideoId): List<VideoSummary> = emptyList()

        override fun resolveChannel(handleOrUrl: String): ChannelSummary? = null

        override fun searchChannels(query: String): List<ChannelSummary> = emptyList()
    }

    @Test
    fun `allowlist disi kanalin canli sekmesi hic sorulmaz`() {
        val fake = FakeSource(mapOf(yabanci to listOf(liveSummary(yabanci, "canli-1"))), liveStreams(yabanci))
        val gate = GatedContentSource(fake, motor())

        assertAll(
            { assertTrue(gate.channelLive(yabanci).isEmpty()) },
            // Kaynağa hiç gidilmiyor: ağ isteği bile yok.
            { assertEquals(0, fake.liveCalls) },
        )
    }

    @Test
    fun `canli sekmesi kanal bazinda suzulur`() {
        // Kanal yanıtı başka kanalların canlılarını karıştırabilir; tek satır sızmamalı.
        val fake = FakeSource(
            mapOf(izinli to listOf(liveSummary(izinli, "canli-1"), liveSummary(yabanci, "canli-2"))),
            liveStreams(izinli),
        )
        val gate = GatedContentSource(fake, motor())

        val rows = gate.channelLive(izinli)
        assertAll(
            { assertEquals(1, rows.size) },
            { assertEquals(VideoId("canli-1"), rows.first().videoId) },
            { assertTrue(rows.all { it.isLive }) },
        )
    }

    @Test
    fun `canli akis da kapiya tabi ve bayrak korunur`() {
        val fake = FakeSource(
            mapOf(izinli to listOf(liveSummary(izinli, "canli-1"))),
            liveStreams(izinli),
        )
        val gate = GatedContentSource(fake, motor())

        val streams = gate.streams(VideoId("canli-1"))
        assertAll(
            { assertTrue(streams.isLive, "kapı canlı bayrağını düşürdü") },
            { assertEquals("https://manifest.example/live.m3u8", streams.liveHlsUrl) },
            // Canlıda bayt aralığı yok → indirme sunulmaz (tek karar noktası).
            { assertFalse(streams.downloadable) },
        )
    }

    @Test
    fun `allowlist disi kanalin canlisi reddedilir`() {
        // Yeni içerik yolu yok: canlı da olsa kapı `ContentDenied` fırlatır, adres üretilmez.
        val fake = FakeSource(emptyMap(), liveStreams(yabanci))
        val gate = GatedContentSource(fake, motor())

        assertThrows(ContentDenied::class.java) { gate.streams(VideoId("canli-1")) }
    }
}
