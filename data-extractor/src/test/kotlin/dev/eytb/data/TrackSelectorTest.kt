package dev.eytb.data

import dev.eytb.data.TrackSelector.Candidate
import dev.eytb.gate.VideoOption
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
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
    fun `ayni cozunurlukte vp9 h264e tercih edilir`() {
        // Ürün kararı: aynı kalitede daha az veri. 1080p'de avc1 (137) ve vp9 (248) varsa
        // vp9 seçilir — ama yalnız cihaz vp9 çözebiliyorsa.
        val index = TrackSelector.pickVideoIndex(video, maxHeight = 1080)
        assertEquals("vp9", video[index!!].codec)
    }

    @Test
    fun `av1 hepsine tercih edilir`() {
        val withAv1 = video + Candidate(itag = 399, codec = "av01.0.05M.08", height = 1080, bitrate = 1_800_000)
        // Varsayılan AV1'i içermez (modül Android'siz); cihaz bildirdiğinde seçilir.
        val index = TrackSelector.pickVideoIndex(
            withAv1,
            maxHeight = 1080,
            supportedCodecs = setOf(TrackSelector.AV1, TrackSelector.VP9, TrackSelector.H264),
        )
        assertEquals("av01.0.05M.08", withAv1[index!!].codec)
    }

    @Test
    fun `cihaz av1 cozemiyorsa vp9 secilir`() {
        val withAv1 = video + Candidate(itag = 399, codec = "av01.0.05M.08", height = 1080, bitrate = 1_800_000)
        val index = TrackSelector.pickVideoIndex(
            withAv1,
            maxHeight = 1080,
            supportedCodecs = setOf(TrackSelector.VP9, TrackSelector.H264),
        )
        assertEquals("vp9", withAv1[index!!].codec)
    }

    @Test
    fun `cihaz yalniz h264 cozuyorsa h264e duser`() {
        val withAv1 = video + Candidate(itag = 399, codec = "av01.0.05M.08", height = 1080, bitrate = 1_800_000)
        val index = TrackSelector.pickVideoIndex(
            withAv1,
            maxHeight = 1080,
            supportedCodecs = setOf(TrackSelector.H264),
        )
        assertEquals("avc1.640028", withAv1[index!!].codec)
    }

    @Test
    fun `cozunurluk kodekten once gelir`() {
        // 720p vp9, 480p av1'e tercih edilir: görüntü kalitesi kodek verimliliğinden önce.
        val mixed = listOf(
            Candidate(itag = 1, codec = "av01.0.04M.08", height = 480, bitrate = 500_000),
            Candidate(itag = 2, codec = "vp9", height = 720, bitrate = 900_000),
        )
        val index = TrackSelector.pickVideoIndex(mixed, maxHeight = 1080)
        assertEquals(720, mixed[index!!].height)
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

    // ------------------------------------------------------------------ kalite seçenekleri
    //
    // Menü gerçek veriden çiziliyor: aşağıdaki üç test, "kalite menüsünde tek satır var"
    // şikâyetinin kökünü (menünün `Tracks`'ten türetilmesi) kapatan kuralın kendisi.

    @Test
    fun `secenekler yukseklik azalan ve yukseklik basina tek satir`() {
        val options = TrackSelector.videoOptions(video, maxHeight = 1080)

        // 144/240/360/480/720/1080 — H.264 ve VP9 aynı yükseklikte tek satırda birleşti.
        assertEquals(listOf(1080, 720, 480, 360, 240, 144), options.map { it.height })
        assertTrue(options.all { it.height > 0 })
        // Kimlik itag'dan: 1080p'de VP9 (248), H.264 (137) değil — tercih sırası korundu.
        assertEquals(listOf("video-248", "video-136"), options.take(2).map { it.id })
    }

    @Test
    fun `secenek kimligi temsilin itagi ve tekil`() {
        val options = TrackSelector.videoOptions(video, maxHeight = 1080)

        assertEquals(options.size, options.map { it.id }.toSet().size) { "kimlikler çakıştı: $options" }
        options.forEach { assertEquals(VideoOption.idOf(it.id.substringAfter("video-").toInt()), it.id) }
    }

    @Test
    fun `kodek tercihi av1 sonra vp9 sonra h264`() {
        val mixed = listOf(
            Candidate(itag = 136, codec = "avc1.64001f", height = 720, bitrate = 2_000_000),
            Candidate(itag = 247, codec = "vp9", height = 720, bitrate = 1_500_000),
            Candidate(itag = 398, codec = "av01.0.05M.08", height = 720, bitrate = 1_200_000),
        )

        val all = TrackSelector.videoOptions(
            mixed,
            supportedCodecs = setOf(TrackSelector.AV1, TrackSelector.VP9, TrackSelector.H264),
        )
        assertEquals(listOf("video-398"), all.map { it.id }) { "aynı yükseklikte AV1 kazanmalı" }
        assertEquals("av01.0.05M.08", all.single().codec)

        // Cihaz AV1 çözemiyorsa satır **aynı** yükseklikte VP9'a düşer, kaybolmaz.
        val withoutAv1 = TrackSelector.videoOptions(
            mixed,
            supportedCodecs = setOf(TrackSelector.VP9, TrackSelector.H264),
        )
        assertEquals(listOf("video-247"), withoutAv1.map { it.id })
    }

    @Test
    fun `desteklenmeyen kodek secenek listesine girmez`() {
        // Cihaz yalnız H.264 çözüyor: VP9/AV1 satırları teklif edilmemeli — çözemeyeceğimiz
        // bir temsili seçmek videoyu açılmaz yapardı.
        val withAll = video + Candidate(itag = 399, codec = "av01.0.05M.08", height = 1080, bitrate = 1_800_000)
        val options = TrackSelector.videoOptions(
            withAll,
            maxHeight = 1080,
            supportedCodecs = setOf(TrackSelector.H264),
        )

        assertTrue(options.none { it.codec.contains("av01") }) { "AV1 sızdı: $options" }
        assertTrue(options.none { it.codec.contains("vp9") }) { "VP9 sızdı: $options" }
        assertTrue(options.all { it.codec.contains("avc1") })
        assertEquals(listOf(1080, 720, 480, 360, 240, 144), options.map { it.height })
    }

    @Test
    fun `cozunurluk siniri secenek listesini de baglar`() {
        // "Veri tasarrufu" açıkken (tavan 480p) menü 720p/1080p teklif etmemeli: tavan bir
        // üst sınırdır, yalnız varsayılan seçim için değil.
        val options = TrackSelector.videoOptions(video, maxHeight = 480)

        assertEquals(listOf(480, 360, 240, 144), options.map { it.height })
    }

    @Test
    fun `secici menudeki ilk satiri secer`() {
        // İki liste aynı sıradan türüyor: menüde "seçili" görünen satır, hiç seçim
        // yapılmasaydı oynayacak olan temsildir. Ayrışırlarsa kullanıcı 720p seçip 480p
        // izleyebilir.
        val options = TrackSelector.videoOptions(video, maxHeight = 720)
        val picked = TrackSelector.pickVideoIndex(video, maxHeight = 720)

        assertEquals(options.first().id, VideoOption.idOf(video[picked!!].itag))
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
