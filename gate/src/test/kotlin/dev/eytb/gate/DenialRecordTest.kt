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
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/**
 * **Denetim kaydı** (ticket 18) — kapının *gözlemcisi*, ortağı değil.
 *
 * Kilitlenen üç iddia:
 *
 * 1. Gerçek bir içerik denemesi reddedilince **bir** kayıt yazılır (zaman/gerekçe/video/kanal).
 * 2. Kayıt yazıcısı patlasa bile **karar aynı kalır** — ret yine ret, izin yine izin.
 * 3. **Liste süzgeci kayıt üretmez.** Bir karede onlarca satır süzülüyor; oraya kayıt
 *    koymak, veli özetini "son N deneme" olmaktan çıkarıp gürültüye çevirirdi.
 */
class DenialRecordTest {

    private val izinli = ChannelId("kanal-izinli")
    private val yabanci = ChannelId("kanal-yabanci")
    private val video = VideoId("video-1")

    private val zone: ZoneId = ZoneId.of("Europe/Istanbul")
    private val now: LocalDateTime = LocalDateTime.of(2026, 12, 14, 12, 0)

    private fun motor(
        allowList: AllowList = AllowList(setOf(izinli)),
        budget: Minutes? = Minutes(120),
    ): PolicyEngine = PolicyEngine(
        profile = Profile(
            id = ProfileId.DEFAULT,
            name = "Çocuk",
            position = 0,
            allowList = allowList,
            budget = budget,
            window = Window(TimeOfDay(6, 0), TimeOfDay(23, 59)),
        ),
        ledger = BudgetLedger(),
        clock = TrustedClock.fresh(
            zone = zone,
            wallNow = { now.atZone(zone).toInstant() },
            elapsedNow = { Duration.ZERO },
        ),
    )

    private fun streamsFor(channel: ChannelId) = VideoStreams(
        videoId = video,
        channelId = channel,
        title = "başlık",
        durationSeconds = 60,
        audio = track("https://media.example/audio", isVideoOnly = false, itag = 140),
        video = track("https://media.example/video", isVideoOnly = true, itag = 136),
        audioDashManifest = "<MPD/>",
        videoDashManifest = "<MPD/>",
    )

    private fun track(url: String, isVideoOnly: Boolean, itag: Int) = StreamTrack(
        url = url,
        itag = itag,
        mimeType = if (isVideoOnly) "video/mp4" else "audio/mp4",
        codecs = if (isVideoOnly) "avc1.4d401f" else "mp4a.40.2",
        bitrate = 1_000_000,
        durationMs = 60_000,
        initRange = ByteRange(0, 738),
        indexRange = ByteRange(739, 806),
        isVideoOnly = isVideoOnly,
    )

    private fun summary(channel: ChannelId, id: String) = VideoSummary(
        videoId = VideoId(id),
        channelId = channel,
        title = "başlık $id",
        durationSeconds = 60,
        thumbnailUrl = null,
        isShort = null,
    )

    /** Yazılanları toplayan yazıcı. */
    private class Kaydeden : DenialRecorder {
        val yazilanlar = mutableListOf<DeniedAttempt>()
        var patlat = false

        override fun record(attempt: DeniedAttempt) {
            if (patlat) throw IllegalStateException("disk dolu")
            yazilanlar += attempt
        }
    }

    private class Kaynak(private val streams: VideoStreams?) : ContentSource {
        var streamsCalls = 0
        override fun channelUploads(channel: ChannelId, cursor: UploadsCursor?): UploadsPage =
            UploadsPage(listOf(), null)

        override fun latestUploads(channel: ChannelId, max: Int): List<VideoSummary> = listOf()

        override fun streams(video: VideoId, option: String?): VideoStreams {
            streamsCalls++
            return streams ?: throw IllegalStateException("akış yok")
        }

        override fun related(video: VideoId): List<VideoSummary> = listOf()

        override fun resolveChannel(handleOrUrl: String): ChannelSummary? = null

        override fun searchChannels(query: String): List<ChannelSummary> = listOf()
    }

    @Test
    fun `reddedilen deneme zaman_gerekce_video_kanal ile kaydedilir`() {
        val kaydeden = Kaydeden()
        val kapi = GatedContentSource(Kaynak(streamsFor(yabanci)), motor(), kaydeden)

        assertThrows<ContentDenied> { kapi.streams(video) }

        assertEquals(
            listOf(DeniedAttempt(video = video, channel = yabanci, reason = DenyReason.CHANNEL_NOT_ALLOWED)),
            kaydeden.yazilanlar,
        )
    }

    @Test
    fun `butce retti de kaydedilir — gerekcesiyle`() {
        val kaydeden = Kaydeden()
        val kapi = GatedContentSource(
            Kaynak(streamsFor(izinli)),
            motor(budget = Minutes.ZERO),
            kaydeden,
        )

        val hata = assertThrows<ContentDenied> { kapi.streams(video) }

        assertEquals(DenyReason.BUDGET_EXHAUSTED, hata.reason)
        assertEquals(listOf(DenyReason.BUDGET_EXHAUSTED), kaydeden.yazilanlar.map { it.reason })
    }

    @Test
    fun `izin verilen deneme kayda yazilmaz`() {
        val kaydeden = Kaydeden()
        val kapi = GatedContentSource(Kaynak(streamsFor(izinli)), motor(), kaydeden)

        kapi.streams(video)

        assertTrue(kaydeden.yazilanlar.isEmpty(), "izinli oynatma denetim kaydı üretmemeli")
    }

    @Test
    fun `kayit yazicisi patlarsa karar degismez`() {
        // Disk dolu / veritabanı kapalı: kayıt yazılamıyor. Ret **yine** ret olmalı —
        // ne teknik hataya dönüşmeli (ret ≠ arıza) ne de izne (fail-open).
        val kaydeden = Kaydeden().apply { patlat = true }
        val kapi = GatedContentSource(Kaynak(streamsFor(yabanci)), motor(), kaydeden)

        val hata = assertThrows<ContentDenied> { kapi.streams(video) }

        assertEquals(DenyReason.CHANNEL_NOT_ALLOWED, hata.reason)
    }

    @Test
    fun `liste suzgeci denetim kaydina yazilmaz`() {
        // Feed/ilgili videolar her karede süzülüyor: bunlar **deneme** değil, görünürlük.
        val kaydeden = Kaydeden()
        val kapi = GatedContentSource(Kaynak(streamsFor(izinli)), motor(), kaydeden)

        kapi.channelUploads(yabanci)
        kapi.latestUploads(yabanci, max = 10)
        kapi.related(video)

        assertTrue(kaydeden.yazilanlar.isEmpty(), "süzgeç kaydı üretmemeli: ${kaydeden.yazilanlar}")
    }

    @Test
    fun `tedarikci kurucusu da kaydi yazar`() {
        val kaydeden = Kaydeden()
        val kapi = GatedContentSource(
            delegate = Kaynak(streamsFor(yabanci)),
            engineProvider = { motor() },
            denial = kaydeden,
        )

        assertThrows<ContentDenied> { kapi.streams(video) }

        assertEquals(1, kaydeden.yazilanlar.size)
    }
}
