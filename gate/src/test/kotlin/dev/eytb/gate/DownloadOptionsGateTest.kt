package dev.eytb.gate

import dev.eytb.policy.AllowList
import dev.eytb.policy.BudgetLedger
import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import dev.eytb.policy.Minutes
import dev.eytb.policy.PolicyEngine
import dev.eytb.policy.Profile
import dev.eytb.policy.ProfileId
import dev.eytb.policy.TimeOfDay
import dev.eytb.policy.TrustedClock
import dev.eytb.policy.VideoId
import dev.eytb.policy.Window
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * İndirme seçenekleri **kapıdan** geçer (ticket 33).
 *
 * Değişmez (ADR-0001): kanalı allowlist'te olmayan bir videonun seçenek listesi de
 * verilmez — liste, reddin görünmez bir kopyası olamaz. Ve liste **kimlik** taşır: seçilen
 * kimlik indirme anında `streams(video, id)` ile **yeniden** kapıdan geçer.
 */
class DownloadOptionsGateTest {

    private val izinli = ChannelId("kanal-izinli")
    private val yabanci = ChannelId("kanal-yabanci")
    private val video = VideoId("video-1")

    private val zone: ZoneId = ZoneId.of("Europe/Istanbul")
    private val now: LocalDateTime = LocalDateTime.of(2026, 12, 14, 12, 0)

    private val secenekler = listOf(
        DownloadOption(
            id = "video-137",
            kind = DownloadOption.Kind.VIDEO_AUDIO,
            codec = "av01",
            height = 1080,
            bitrateKbps = 2_400,
            approxBytes = 42_000_000,
        ),
        DownloadOption(
            id = "audio-140",
            kind = DownloadOption.Kind.AUDIO,
            codec = "mp4a",
            height = null,
            bitrateKbps = 128,
            approxBytes = 3_000_000,
        ),
    )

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

    private fun track(url: String, isVideoOnly: Boolean, itag: Int) = StreamTrack(
        url = url,
        itag = itag,
        mimeType = if (isVideoOnly) "video/mp4" else "audio/mp4",
        codecs = if (isVideoOnly) "av01.0.08M.08" else "mp4a.40.2",
        bitrate = 1_000_000,
        durationMs = 60_000,
        initRange = ByteRange(0, 738),
        indexRange = ByteRange(739, 806),
        isVideoOnly = isVideoOnly,
        height = if (isVideoOnly) 1080 else 0,
    )

    private fun streamsFor(channel: ChannelId) = VideoStreams(
        videoId = video,
        channelId = channel,
        title = "başlık",
        durationSeconds = 60,
        audio = track("https://media.example/audio", isVideoOnly = false, itag = 140),
        video = track("https://media.example/video", isVideoOnly = true, itag = 137),
        audioDashManifest = "<MPD/>",
        videoDashManifest = "<MPD/>",
        downloadOptions = secenekler,
    )

    /**
     * Sahte kaynak: **iki ayrı** liste sunuyor.
     *
     * `streams().downloadOptions` = ürünün yolu; `downloadOptions()` = tuzak. Kapı ikincisini
     * çağırırsa test kırmızı olur — liste kanal kimliği taşımadığı için o yol yetki veremez.
     */
    private class SahteKaynak(
        private val streams: VideoStreams,
        private val dogrudanListe: List<DownloadOption>,
    ) : ContentSource {
        var directCalls: Int = 0
            private set

        override fun channelUploads(channel: ChannelId, cursor: UploadsCursor?): UploadsPage =
            UploadsPage(emptyList(), next = null)

        override fun latestUploads(channel: ChannelId, max: Int): List<VideoSummary> = emptyList()

        override fun streams(video: VideoId, option: String?): VideoStreams = streams

        override fun related(video: VideoId): List<VideoSummary> = emptyList()

        override fun downloadOptions(video: VideoId): List<DownloadOption> {
            directCalls++
            return dogrudanListe
        }

        override fun resolveChannel(handleOrUrl: String): ChannelSummary? = null

        override fun searchChannels(query: String): List<ChannelSummary> = emptyList()
    }

    @Test
    fun `indirme secenekleri kapidan gelir`() {
        // Kapı, kaynağın **kendi** listesini değil, izin verilmiş `streams()`'in listesini verir.
        val kaynak = SahteKaynak(
            streams = streamsFor(izinli),
            dogrudanListe = listOf(
                DownloadOption(id = "audio-999", kind = DownloadOption.Kind.AUDIO, codec = "mp4a"),
            ),
        )
        val kapi = GatedContentSource(kaynak, motor())

        assertEquals(secenekler, kapi.downloadOptions(video))
        assertEquals(0, kaynak.directCalls, "liste `streams()` üzerinden gelmeli, doğrudan çağrılmamalı")
    }

    @Test
    fun `secenek kimligi tasir url tasimaz`() {
        // Sözleşme: liste bir *teklif*, bir izin belgesi değil. Adres taşısaydı kapının
        // dışında dolaşan bir yetenek belgesi olurdu (ADR-0001).
        val kapi = GatedContentSource(SahteKaynak(streamsFor(izinli), emptyList()), motor())

        val liste = kapi.downloadOptions(video)
        assertTrue(liste.isNotEmpty())

        liste.forEach { option ->
            assertTrue(!option.toString().contains("http", ignoreCase = true)) {
                "seçenek adres taşımamalı: $option"
            }
            assertTrue(!option.id.contains("http", ignoreCase = true), "kimlik adres olamaz: ${option.id}")
        }

        assertEquals(
            emptyList<String>(),
            DownloadOption::class.java.declaredFields
                .map { it.name }
                .filter { it.contains("url", ignoreCase = true) || it.contains("address", ignoreCase = true) },
            "DownloadOption'da adres alanı olmamalı",
        )
    }

    @Test
    fun `izin geri alinirsa secenek listesi bos gelir`() {
        val kapi = GatedContentSource(SahteKaynak(streamsFor(yabanci), emptyList()), motor())

        assertEquals(emptyList<DownloadOption>(), kapi.downloadOptions(video))

        // Boş liste bir "yok" değil, bir **ret**: aynı video `streams` ile de verilmiyor ve
        // gerekçe kayda geçiyor. Yani liste, reddin görünmez kopyası olmadı.
        val hata = assertThrows<ContentDenied> { kapi.streams(video) }
        assertEquals(DenyReason.CHANNEL_NOT_ALLOWED, hata.reason)
    }
}
