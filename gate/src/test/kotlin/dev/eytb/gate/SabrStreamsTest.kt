package dev.eytb.gate

import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** SABR taşıyan `VideoStreams`: saf DTO, varsayılan `null`, indirme yolu değişmez. */
class SabrStreamsTest {

    private val track = StreamTrack(
        url = "https://example.invalid/stream",
        itag = 1,
        mimeType = "video/webm",
        codecs = "vp9",
        bitrate = 100,
        durationMs = 1000,
        initRange = null,
        indexRange = null,
        isVideoOnly = true,
    )

    private fun streams(sabr: SabrStreams? = null) = VideoStreams(
        videoId = VideoId("v"),
        channelId = ChannelId("UCx"),
        title = "t",
        durationSeconds = 1,
        audio = track.copy(isVideoOnly = false),
        video = track,
        audioDashManifest = "",
        videoDashManifest = "",
        sabr = sabr,
    )

    @Test
    fun `sabr varsayilani null ve sabr akisi bayt araliksiz oldugu icin indirilemez`() {
        assertNull(streams().sabr)
        assertFalse(streams().downloadable)

        val sabr = SabrStreams(
            url = "https://rr7---sn.googlevideo.com/videoplayback?sabr=1&n=solved",
            ustreamerConfigB64 = "ChsK",
            clientVersion = "2.20261215.00.00",
            videoItag = 243,
            audioItag = 251,
            videoMime = "video/webm",
            audioMime = "audio/webm",
            videoHeight = 360,
            videoCodec = "vp09.00.21.08",
            videoWidth = 640,
            videoBitrate = 459_986,
            audioCodec = "opus",
            audioBitrate = 130_000,
            audioSampleRate = 48_000,
            audioChannels = 2,
        )
        val withSabr = streams(sabr)
        assertEquals(sabr, withSabr.sabr)
        assertNull(sabr.poToken)
        assertFalse(withSabr.downloadable)
    }
}
