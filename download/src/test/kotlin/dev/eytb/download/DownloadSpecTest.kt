package dev.eytb.download

import dev.eytb.gate.ByteRange
import dev.eytb.gate.StreamTrack
import dev.eytb.gate.VideoStreams
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * İndirilecek çiftin doğrulanması.
 *
 * Seçim `:data-extractor`'da yapıldı; burada yalnızca **mux'lanabilir mi** sorusu var.
 * WebM çiftini MP4'e mux'lamak desteklenen ama istenmeyen bir yoldur (VLC/eski cihaz
 * uyumu) — bu yüzden fail-closed: indirilmez.
 */
class DownloadSpecTest {

    private fun track(
        mime: String = DownloadSpec.MP4_VIDEO,
        isVideo: Boolean = true,
        initStart: Long = 0,
        initEnd: Long = 738,
        indexStart: Long = 739,
        indexEnd: Long = 806,
        height: Int = 720,
    ) = StreamTrack(
        url = "https://media.example/${if (isVideo) "v" else "a"}",
        itag = if (isVideo) 136 else 140,
        mimeType = mime,
        codecs = if (isVideo) "avc1.4d401f" else "mp4a.40.2",
        bitrate = 1_000_000,
        durationMs = 19_000,
        initRange = ByteRange(initStart, initEnd),
        indexRange = ByteRange(indexStart, indexEnd),
        isVideoOnly = isVideo,
        height = if (isVideo) height else 0,
    )

    private fun streams(
        video: StreamTrack = track(),
        audio: StreamTrack = track(isVideo = false, mime = DownloadSpec.MP4_AUDIO),
        isLive: Boolean = false,
    ) =
        VideoStreams(
            videoId = VideoId("vid1"),
            channelId = ChannelId("kanal-1"),
            title = "Me at the zoo",
            durationSeconds = 19,
            audio = audio,
            video = video,
            audioDashManifest = "<MPD/>",
            videoDashManifest = "<MPD/>",
            isLive = isLive,
        )

    @Test
    fun `mp4 cifti kabul edilir ve kalite etiketi uretilir`() {
        val spec = DownloadSpec.from(streams())

        assertEquals(VideoId("vid1"), spec.videoId)
        assertEquals(ChannelId("kanal-1"), spec.channelId)
        assertEquals("720p avc1.4d401f", spec.quality)
    }

    @Test
    fun `webm video reddedilir`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            DownloadSpec.from(streams(video = track(mime = "video/webm")))
        }

        assertTrue(error.message!!.contains("video/webm"))
    }

    @Test
    fun `opussuz webm ses reddedilir`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            DownloadSpec.from(streams(audio = track(mime = "audio/webm", isVideo = false)))
        }

        assertTrue(error.message!!.contains("audio/webm"))
    }

    @Test
    fun `video parcasi video-only olmali`() {
        assertThrows(IllegalArgumentException::class.java) {
            DownloadSpec.from(streams(video = track(isVideo = false)))
        }
    }

    @Test
    fun `init sifirdan baslamiyorsa reddedilir`() {
        assertThrows(IllegalArgumentException::class.java) {
            DownloadSpec.from(streams(video = track(initStart = 4)))
        }
    }

    @Test
    fun `index init ile cakisirsa reddedilir`() {
        assertThrows(IllegalArgumentException::class.java) {
            DownloadSpec.from(
                streams(video = track(initEnd = 738, indexStart = 700, indexEnd = 806)),
            )
        }
    }

    @Test
    fun `parca istekleri kayittaki araliklari tasir`() {
        val spec = DownloadSpec.from(streams())

        val video = spec.requestFor(TrackKind.VIDEO)
        val audio = spec.requestFor(TrackKind.AUDIO)

        assertEquals("https://media.example/v", video.url)
        assertEquals(ByteRange(0, 738), video.initRange)
        assertEquals("https://media.example/a", audio.url)
        assertEquals(TrackKind.AUDIO, audio.kind)
    }

    // ------------------------------------------------- canlı yayın (ticket 37)

    @Test
    fun `canli yayin indirilemez`() {
        // Arayüzde düğme **hiç** sunulmuyor; bu ikinci savunma. Canlı akış numaralı
        // parçalardan oluşuyor, indirme hattı `Range` ile tek dosya indiriyor.
        val error = assertThrows(IllegalArgumentException::class.java) {
            DownloadSpec.from(streams(isLive = true))
        }

        assertTrue(error.message!!.contains("canlı yayın indirilemez"), error.message!!)
    }

    @Test
    fun `segment tabanli kayit indirilemez`() {
        // DVR/OTF: canlı değil ama bayt aralığı yok (`initRange`/`indexRange` null).
        val segmentTrack = track().copy(initRange = null, indexRange = null)
        val error = assertThrows(IllegalArgumentException::class.java) {
            DownloadSpec.from(streams(video = segmentTrack))
        }

        assertTrue(error.message!!.contains("segment tabanlı akış"), error.message!!)
    }

    @Test
    fun `canli yayin indirilebilir gorunmez`() {
        // Tek karar noktası: `downloadable` — arayüz düğmeyi buna bakarak çiziyor.
        assertFalse(streams(isLive = true).downloadable)
        assertTrue(streams().downloadable)
    }
}
