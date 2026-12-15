package dev.eytb.download

import dev.eytb.gate.ByteRange
import dev.eytb.gate.DownloadOption
import dev.eytb.gate.StreamTrack
import dev.eytb.gate.VideoStreams
import dev.eytb.policy.ChannelId
import dev.eytb.policy.LogRef
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * İndirilecek çiftin doğrulanması.
 *
 * Seçim `:data-extractor`'da yapıldı; burada yalnızca **indirilebilir mi** sorusu var.
 * ADR-0010'dan sonra konteyner serbest: mp4 çifti de webm çifti de kabul edilir, çünkü
 * mux yok — iki iz iki dosya, oynatmada `MergingMediaSource`.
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
        assertNull(spec.optionId, "kaynak seçenek bildirmediyse uydurulmaz")
    }

    @Test
    fun `secilen kalite seceneginin kimligi spec'e tasinir`() {
        val spec = DownloadSpec.from(streams().copy(selectedVideoOption = "video-137"))

        assertEquals("video-137", spec.optionId)
    }

    @Test
    fun `webm cifti kabul edilir ve konteyner webm olur`() {
        // YouTube DVR'i budur (VP9/Opus). Eski hat bunu mux'layamadığı için reddediyordu;
        // ADR-0010 ile indirme bir iz demeti, yani konteyner engel değil.
        val spec = DownloadSpec.from(
            streams(
                video = track(mime = "video/webm"),
                audio = track(mime = "audio/webm", isVideo = false),
            ),
        )

        assertEquals(TrackContainer.WEBM, spec.containerFor(TrackKind.VIDEO))
        assertEquals(TrackContainer.WEBM, spec.containerFor(TrackKind.AUDIO))
        assertEquals("720p avc1.4d401f", spec.quality)
    }

    @Test
    fun `karisik konteyner de kabul edilir`() {
        // webm video + m4a ses: ExoPlayer ikisini de ayrıştırıyor, mux yok.
        val spec = DownloadSpec.from(streams(video = track(mime = "video/webm")))

        assertEquals(TrackContainer.WEBM, spec.containerFor(TrackKind.VIDEO))
        assertEquals(TrackContainer.MP4, spec.containerFor(TrackKind.AUDIO))
    }

    @Test
    fun `rolu yanlis etiketlenen parca reddedilir`() {
        // Video rolündeki parça `audio/*` diyorsa indirilir ama oynatılamazdı: fail-closed.
        val error = assertThrows(IllegalArgumentException::class.java) {
            DownloadSpec.from(streams(video = track(mime = "audio/mp4")))
        }

        assertTrue(error.message!!.contains("video/*"), error.message!!)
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
        // Ham video kimliği hata metnine (log/bildirim/kayıt) girmez; opak etiket girer.
        assertFalse(error.message!!.contains("vid1"), error.message!!)
        assertTrue(error.message!!.contains(LogRef.of("vid1")), error.message!!)
    }

    @Test
    fun `dvr olmayan segment akisi hala reddedilir`() {
        // OTF: canlı değil, DVR de değil, bayt aralığı yok (`initRange`/`indexRange` null).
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

    // ---------------------------------------- iz demeti: seçenek → kaç iz (ticket 33)

    private fun audioOnlyOption() = DownloadOption(
        id = "audio-140",
        kind = DownloadOption.Kind.AUDIO,
        codec = "mp4a",
        height = null,
        bitrateKbps = 128,
        approxBytes = 3_000_000,
    )

    private fun videoOption() = DownloadOption(
        id = "video-136",
        kind = DownloadOption.Kind.VIDEO_AUDIO,
        codec = "avc1",
        height = 720,
        bitrateKbps = 2_000,
        approxBytes = 18_000_000,
    )

    @Test
    fun `ses only secenegi tek izli indirme uretir`() {
        val spec = DownloadSpec.from(streams(), audioOnlyOption())

        assertEquals(listOf(TrackKind.AUDIO), spec.kinds, "ADR-0010: ses-only tek izli demet")
        assertTrue(spec.audioOnly)
        assertEquals("yalnız ses mp4a.40.2", spec.quality)
        assertEquals("audio-140", spec.optionId, "seçilen kimlik kayda geçer")
        // Video parçası **doğrulanmıyor** bile: indirilmeyecek bir parçayı denetlemek sahte
        // bir ret üretirdi. İstek eşlemesi yalnız ses için kurulur.
        assertEquals("https://media.example/a", spec.requestFor(TrackKind.AUDIO).url)
    }

    @Test
    fun `video+ses secenegi iki izli demet uretir`() {
        val spec = DownloadSpec.from(streams(), videoOption())

        assertEquals(listOf(TrackKind.VIDEO, TrackKind.AUDIO), spec.kinds)
        assertFalse(spec.audioOnly)
        assertEquals("720p avc1.4d401f", spec.quality)
        assertEquals("video-136", spec.optionId)

        // Seçenek yoksa (kaynak bildirmedi) davranış aynı kalır: iki izli demet.
        assertEquals(listOf(TrackKind.VIDEO, TrackKind.AUDIO), DownloadSpec.from(streams()).kinds)
    }

    @Test
    fun `MUXED secenegi tek dosyalik spec uretir - progressiveUrl, itag, yukseklik secenekten`() {
        val progressive = "https://rr7.example/videoplayback?itag=18&n=solved"
        val spec =
            DownloadSpec.from(
                streams().copy(progressiveUrl = progressive),
                DownloadOption(
                    id = DownloadOption.idOf(DownloadOption.Kind.MUXED, 18),
                    kind = DownloadOption.Kind.MUXED,
                    codec = "avc1",
                    height = 360,
                    bitrateKbps = 450,
                ),
            )
        assertTrue(spec.singleFile, "MUXED → tek dosyalık demet")
        assertEquals(listOf(TrackKind.SINGLE), spec.kinds)
        assertEquals(progressive, spec.video.url, "adres progressiveUrl'den gelir")
        assertEquals(18, spec.video.itag, "itag seçenek kimliğinden")
        assertEquals("video/mp4", spec.video.mimeType)
        assertNull(spec.video.initRange, "bayt aralığı yok")
        assertNull(spec.video.indexRange)
        assertFalse(spec.video.isVideoOnly, "dosya muxed (ses + görüntü)")
        assertEquals(360, spec.video.height)
        assertTrue(spec.quality.startsWith("360p"))
        assertEquals("single-18", spec.optionId)

        // progressiveUrl yoksa fail-closed: uydurma adresle indirme başlamaz.
        assertThrows(IllegalArgumentException::class.java) {
            DownloadSpec.from(
                streams(),
                DownloadOption("single-18", DownloadOption.Kind.MUXED, "avc1", height = 360),
            )
        }
    }
}
