package dev.eytb.gate

import dev.eytb.policy.AllowList
import dev.eytb.policy.BudgetLedger
import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import dev.eytb.policy.PolicyEngine
import dev.eytb.policy.Profile
import dev.eytb.policy.ProfileId
import dev.eytb.policy.TimeOfDay
import dev.eytb.policy.Window
import dev.eytb.policy.TrustedClock
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Motor **tedarikçisi** kurucusunun tek vaadi: allowlist değişikliği, kapı nesnesi
 * yeniden kurulmadan **görülür**.
 *
 * Neden ayrı dosya: `GatedContentSourceTest` sabit motorlu yolu koruyor; buradaki iki
 * test yalnızca tedarikçi yolunun "snapshot tuzağına" düşmediğini kanıtlar
 * (`download/.../LocalPlaybackGate.kt` aynı tuzağı aynı gerekçeyle kapatıyor).
 */
class GatedContentSourceProviderTest {

    private val kanal = ChannelId("UCkanal0000000000000000")
    private val video = VideoId("video-1")

    private val zone: ZoneId = ZoneId.of("Europe/Istanbul")
    private val now: LocalDateTime = LocalDateTime.of(2026, 12, 14, 12, 0)

    private fun motor(izinli: Boolean): PolicyEngine {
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
                allowList = if (izinli) AllowList(setOf(kanal)) else AllowList.EMPTY,
                budget = Minutes(120),
                window = Window(TimeOfDay(6, 0), TimeOfDay(23, 59)),
            ),
            ledger = BudgetLedger(),
            clock = clock,
        )
    }

    private fun streams() = VideoStreams(
        videoId = video,
        channelId = kanal,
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
        codecs = "mp4a.40.2",
        bitrate = 1_000_000,
        durationMs = 60_000,
        initRange = ByteRange(0, 738),
        indexRange = ByteRange(739, 806),
        isVideoOnly = isVideoOnly,
    )

    /** Yalnızca `streams` ve `latestUploads` anlamlı; gerisi boş. */
    private inner class SahteKaynak(private val channelId: ChannelId) : ContentSource {
        override fun channelUploads(channel: ChannelId, cursor: UploadsCursor?): UploadsPage =
            UploadsPage(emptyList(), next = null)

        override fun latestUploads(channel: ChannelId, max: Int): List<VideoSummary> =
            listOf(
                VideoSummary(video, channelId, "başlık", 60, null, null),
            )

        override fun streams(video: VideoId, option: String?): VideoStreams = streams()

        override fun related(video: VideoId): List<VideoSummary> = emptyList()

        override fun resolveChannel(handleOrUrl: String): ChannelSummary? = null

        override fun searchChannels(query: String): List<ChannelSummary> = emptyList()
    }

    @Test
    fun `allowlist degisikligi kapi yeniden kurulmadan gorulur`() {
        var izinli = true
        var motorCagrisi = 0
        // Trailing lambda **artık** `engineProvider`'a bağlanmıyor: `denial` son parametre
        // olduğu için adıyla veriliyor (ikisi de SAM arayüzü, karışmasın).
        val kapi = GatedContentSource(
            delegate = SahteKaynak(kanal),
            engineProvider = {
                motorCagrisi++
                motor(izinli)
            },
        )

        // 1) İzinliyken akış var.
        assertEquals(kanal, kapi.streams(video).channelId)

        // 2) Ebeveyn kanalı allowlist'ten çıkardı: motor tedarikçisi artık reddeden
        //    bir motor döndürüyor. Kapı nesnesi AYNI.
        izinli = false

        val ret = assertThrows<ContentDenied> { kapi.streams(video) }
        assertEquals(dev.eytb.policy.DenyReason.CHANNEL_NOT_ALLOWED, ret.reason)

        // 3) Liste yolu da aynı kararı görür: ağ isteği bile yapılmaz.
        assertTrue(kapi.latestUploads(kanal, max = 10).isEmpty())

        // 4) Tedarikçi her kararda çağrıldı — motor bir kez kurulup önbelleğe alınmadı.
        assertTrue(motorCagrisi >= 3, "tedarikçi her kararda çağrılmalı, çağrı=$motorCagrisi")
    }

    @Test
    fun `sabit motorlu kurucu hala calisir`() {
        val kapi = GatedContentSource(SahteKaynak(kanal), motor(izinli = false))
        assertThrows<ContentDenied> { kapi.streams(video) }
    }
}
