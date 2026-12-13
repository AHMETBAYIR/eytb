package dev.eytb.data

import dev.eytb.data.TrackSelector.Candidate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TrackSelectorTest {

    /** Gerçek bir YouTube video-only listesi: 144p'den 1080p'ye H.264 + VP9 karışık. */
    private val video = listOf(
        Candidate(itag = 160, codec = "avc1.4d400c", height = 144, bitrate = 100_000),
        Candidate(itag = 278, codec = "vp9", height = 144, bitrate = 90_000),
        Candidate(itag = 133, codec = "avc1.4d4015", height = 240, bitrate = 300_000),
        Candidate(itag = 134, codec = "avc1.4d401e", height = 360, bitrate = 600_000),
        Candidate(itag = 135, codec = "avc1.4d401f", height = 480, bitrate = 1_000_000),
        Candidate(itag = 136, codec = "avc1.4d401f", height = 720, bitrate = 2_000_000),
        Candidate(itag = 137, codec = "avc1.640028", height = 1080, bitrate = 4_000_000),
        Candidate(itag = 248, codec = "vp9", height = 1080, bitrate = 3_000_000),
    )

    @Test
    fun `ilk eleman degil sinirdaki en yuksek cozunurluk secilir`() {
        val index = TrackSelector.pickVideoIndex(video)

        assertEquals(5, index)                                   // itag 136, 720p
        assertEquals(720, video[index!!].height)
    }

    @Test
    fun `h264 vp9'a tercih edilir`() {
        // 1080p'de hem avc1 (137) hem vp9 (248) var; sınır 1080 olsa avc1 seçilmeli.
        val index = TrackSelector.pickVideoIndex(video, maxHeight = 1080)

        assertEquals("avc1.640028", video[index!!].codec)
    }

    @Test
    fun `sinira kadar aday yoksa en kucugu secilir`() {
        val onlyHd = listOf(
            Candidate(itag = 137, codec = "avc1.640028", height = 1080, bitrate = 4_000_000),
            Candidate(itag = 2160, codec = "avc1.640033", height = 2160, bitrate = 16_000_000),
        )

        val index = TrackSelector.pickVideoIndex(onlyHd, maxHeight = 720)

        assertEquals(0, index)
        assertEquals(1080, onlyHd[index!!].height)
    }

    @Test
    fun `ayni cozunurlukte yuksek bit hizi kazanir`() {
        val same = listOf(
            Candidate(itag = 136, codec = "avc1.4d401f", height = 720, bitrate = 1_500_000),
            Candidate(itag = 298, codec = "avc1.4d401f", height = 720, bitrate = 3_000_000),
        )

        assertEquals(1, TrackSelector.pickVideoIndex(same))
    }

    @Test
    fun `h264 hic yoksa diger kodekler degerlendirilir`() {
        val vp9Only = listOf(
            Candidate(itag = 243, codec = "vp9", height = 360, bitrate = 500_000),
            Candidate(itag = 247, codec = "vp9", height = 720, bitrate = 1_800_000),
        )

        assertEquals(1, TrackSelector.pickVideoIndex(vp9Only))
    }

    @Test
    fun `veri tasarrufu tavaninda 480p secilir`() {
        // Ticket 17 (D12): veri tasarrufu açıkken tavan 480p. Aynı liste, iki farklı tavan —
        // kural tavandan bağımsız çalışıyor, tavan yalnız sınırı taşıyor.
        val index = TrackSelector.pickVideoIndex(video, maxHeight = 480)

        assertEquals(4, index)                                   // itag 135, 480p
        assertEquals(480, video[index!!].height)
    }

    @Test
    fun `veri tasarrufu tavaninin altinda aday yoksa en kucugu secilir`() {
        val onlyHd = listOf(
            Candidate(itag = 136, codec = "avc1.4d401f", height = 720, bitrate = 2_000_000),
            Candidate(itag = 137, codec = "avc1.640028", height = 1080, bitrate = 4_000_000),
        )

        val index = TrackSelector.pickVideoIndex(onlyHd, maxHeight = 480)

        assertEquals(0, index)
        assertEquals(720, onlyHd[index!!].height)
    }

    @Test
    fun `bos liste icin secim yok`() {
        assertNull(TrackSelector.pickVideoIndex(emptyList()))
        assertNull(TrackSelector.pickAudioIndex(emptyList()))
    }

    @Test
    fun `ses icin aac ve yuksek bit hizi secilir`() {
        val audio = listOf(
            Candidate(itag = 139, codec = "mp4a.40.5", height = 0, bitrate = 48_000),
            Candidate(itag = 140, codec = "mp4a.40.2", height = 0, bitrate = 128_000),
            Candidate(itag = 251, codec = "opus", height = 0, bitrate = 160_000),
        )

        val index = TrackSelector.pickAudioIndex(audio)

        assertEquals(1, index)                                   // itag 140, AAC 128k
    }

    @Test
    fun `aac yoksa en yuksek bit hizli ses secilir`() {
        val opusOnly = listOf(
            Candidate(itag = 250, codec = "opus", height = 0, bitrate = 64_000),
            Candidate(itag = 251, codec = "opus", height = 0, bitrate = 160_000),
        )

        assertEquals(1, TrackSelector.pickAudioIndex(opusOnly))
    }

    @Test
    fun `cozunurluk metninden yukseklik okunur`() {
        assertEquals(720, TrackSelector.heightOf("720p"))
        assertEquals(720, TrackSelector.heightOf("720p60"))
        assertEquals(1080, TrackSelector.heightOf("1080p60 HDR"))
        assertEquals(0, TrackSelector.heightOf(null))
        assertEquals(0, TrackSelector.heightOf("unknown"))
    }
}
