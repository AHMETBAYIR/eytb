package dev.eytb.data

import dev.eytb.data.TrackSelector.Candidate
import dev.eytb.gate.DownloadOption
import dev.eytb.gate.VideoOption
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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
    fun `kodek cozunurlukten once gelir - vp9 144p avc1 720pe tercih edilir`() {
        // Ürün kararı (2026-12-16): varsa öncelikli olarak AV1 → VP9 → AVC1/H.264.
        // `video` listesinde sınır 720 iken VP9 yalnız 144p'de (1080p sınır üstü); kodek
        // önceliği çözünürlükten önce geldiği için 144p VP9 seçilir.
        val index = TrackSelector.pickVideoIndex(video)

        assertEquals(1, index)                                   // itag 278, 144p VP9
        assertEquals(144, video[index!!].height)
        assertEquals("vp9", video[index!!].codec)
    }

    @Test
    fun `kodek onceligi icinde en yuksek cozunurluk secilir`() {
        // Aynı kodek ailesinde (VP9) sınır içindeki en yüksek çözünürlük, sonra bit hızı.
        val list = listOf(
            Candidate(itag = 1, codec = "vp9", height = 360, bitrate = 700_000),
            Candidate(itag = 2, codec = "vp9", height = 720, bitrate = 1_500_000),
            Candidate(itag = 3, codec = "vp9", height = 1080, bitrate = 3_000_000),
            Candidate(itag = 4, codec = "avc1.640028", height = 720, bitrate = 2_000_000),
        )
        val index = TrackSelector.pickVideoIndex(list, maxHeight = 720)
        assertEquals(1, index)
        assertEquals(720, list[index!!].height)
        assertEquals("vp9", list[index!!].codec)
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
    fun `kodek cozunurlukten once gelir - av1 480p vp9 720pe tercih edilir`() {
        // Ürün kararı (2026-12-16): varsa öncelikli olarak AV1 → VP9 → AVC1/H.264; kodek
        // çözünürlükten önce gelir. Cihaz AV1 çözebiliyorsa 480p AV1, 720p VP9'a tercih edilir.
        val mixed = listOf(
            Candidate(itag = 1, codec = "av01.0.04M.08", height = 480, bitrate = 500_000),
            Candidate(itag = 2, codec = "vp9", height = 720, bitrate = 900_000),
        )
        val index = TrackSelector.pickVideoIndex(
            mixed,
            maxHeight = 1080,
            supportedCodecs = setOf(TrackSelector.AV1, TrackSelector.VP9, TrackSelector.H264),
        )
        assertEquals(480, mixed[index!!].height)
        assertEquals("av01.0.04M.08", mixed[index!!].codec)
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
        // Ticket 17 (D12): veri tasarrufu açıkken tavan 480p. Kodek önceliği (2026-12-16)
        // korunur: tavan içinde kalan en iyi kodek (VP9) seçilir.
        val list = video + Candidate(itag = 244, codec = "vp9", height = 480, bitrate = 900_000)
        val index = TrackSelector.pickVideoIndex(list, maxHeight = 480)

        assertEquals(480, list[index!!].height)
        assertEquals("vp9", list[index!!].codec)
        assertEquals(8, index)                                   // eklenen itag 244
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
    fun `varsayilan secim menude bir satir olarak bulunur`() {
        // Menü yükseklik azalan listelenir; varsayılan seçim kodek önceliğine göre ayrıca
        // belirlenir (pickVideoIndex) ve seçilen temsil menüde bir satır olarak mutlaka vardır
        // — yoksa seçili kalite menüde görünmezdi.
        val options = TrackSelector.videoOptions(video, maxHeight = 720)
        val picked = TrackSelector.pickVideoIndex(video, maxHeight = 720)

        val pickedId = VideoOption.idOf(video[picked!!].itag)
        assertTrue(options.any { it.id == pickedId }) { "seçilen $pickedId menüde yok: $options" }
        assertEquals("vp9", options.single { it.id == pickedId }.codec)
    }

    @Test
    fun `cozunurluk metninden yukseklik okunur`() {
        assertEquals(720, TrackSelector.heightOf("720p"))
        assertEquals(720, TrackSelector.heightOf("720p60"))
        assertEquals(1080, TrackSelector.heightOf("1080p60 HDR"))
        assertEquals(0, TrackSelector.heightOf(null))
        assertEquals(0, TrackSelector.heightOf("unknown"))
    }

    // ---------------------------------------------- indirme seçenekleri (ticket 33)

    /** Ses adayları: YouTube'un AAC merdiveni (48k, 128k) + bir Opus. */
    private val audio = listOf(
        Candidate(itag = 139, codec = "mp4a.40.5", height = 0, bitrate = 48_000),
        Candidate(itag = 140, codec = "mp4a.40.2", height = 0, bitrate = 128_000),
        Candidate(itag = 251, codec = "opus", height = 0, bitrate = 160_000),
    )

    @Test
    fun `cozunurluk once kodek sonra siralanir`() {
        // Ürün kuralı: indirmede ilk soru "ne kadar büyük", ikinci soru "hangi kodek".
        // 1080p'nin iki satırı (AV1 + H.264) 720p'nin üstünde, kendi aralarında AV1 önde.
        val list = TrackSelector.downloadOptions(
            videoCandidates = video,
            audioCandidates = audio,
            durationSeconds = 60,
            // Tavan 1080p: bu test **sıralamayı** ölçüyor, tavanı değil (aşağıdaki
            // `tavan 720p iken …` testi sınırın kendisini ölçer).
            maxHeight = 1080,
            supportedCodecs = setOf(TrackSelector.AV1, TrackSelector.VP9, TrackSelector.H264),
        )

        val videos = list.filter { it.kind == DownloadOption.Kind.VIDEO_AUDIO }
        assertEquals(listOf(1080, 1080, 720, 480, 360, 240), videos.map { it.height })
        assertEquals(
            listOf("vp9", "avc1"),
            videos.take(2).map { it.codec },
            "aynı çözünürlükte kodek tercihi: AV1 → VP9 → H.264",
        )
        // Ses satırları sonda ve bit hızı azalan; video satırı demeti **toplam** gösterir.
        val audios = list.filter { it.kind == DownloadOption.Kind.AUDIO }
        assertEquals(listOf(128, 48), audios.map { it.bitrateKbps })
        val ilk = videos.first()
        assertTrue(ilk.approxBytes!! > audios.first().approxBytes!!, "video satırı sesi de sayar")
    }

    @Test
    fun `desteklenmeyen kodek listelenmez`() {
        // Cihaz `av01` bildirmiyorsa AV1 satırı **hiç** görünmez: seçilebilir ama
        // açılmaz bir indirme sunmak yasak.
        val withAv1 = video + Candidate(itag = 399, codec = "av01.0.08M.08", height = 1080, bitrate = 2_400_000)

        val list = TrackSelector.downloadOptions(
            videoCandidates = withAv1,
            audioCandidates = audio,
            durationSeconds = 60,
            maxHeight = 1080,
            supportedCodecs = setOf(TrackSelector.VP9, TrackSelector.H264),
        )

        val videos = list.filter { it.kind == DownloadOption.Kind.VIDEO_AUDIO }
        assertFalse(videos.any { it.codec == TrackSelector.AV1 }, "desteklenmeyen kodek listelenmemeli")
        assertEquals(1080, videos.first().height, "1080p yine var — yalnız AV1 değil")
    }

    // -------------------------------------------------- tavan (ticket 48)

    @Test
    fun `tavan 720p iken 1080p ve uzeri listelenmez`() {
        // Cihazda 2160p AV1 ≈742 MB olarak listelenmişti: indirme, oynatıcının tavanını
        // yok sayıyordu. Tavan üstü satır **hiç** listelenmez (devre dışı bir satır, tıklanınca
        // reddedilecek bir teklif göstermek olurdu).
        val with4k = video + Candidate(itag = 401, codec = "av01.0.16M.08", height = 2160, bitrate = 40_000_000)

        val list = TrackSelector.downloadOptions(
            videoCandidates = with4k,
            audioCandidates = audio,
            durationSeconds = 60,
            maxHeight = 720,
            supportedCodecs = setOf(TrackSelector.AV1, TrackSelector.VP9, TrackSelector.H264),
        )

        val videos = list.filter { it.kind == DownloadOption.Kind.VIDEO_AUDIO }
        assertTrue(videos.isNotEmpty(), "tavan altında satır kaldı: $videos")
        assertTrue(videos.none { (it.height ?: 0) > 720 }, "tavan üstü satır sızdı: ${videos.map { it.height }}")
        assertEquals(720, videos.first().height, "en yüksek seçenek tavandır")
        assertFalse(list.any { it.id == "video-401" }, "2160p satırı hiç olmamalı")
    }

    @Test
    fun `ses only tavan ustunde de listelenir`() {
        // Ses satırının yüksekliği yok: tavan onu kısıtlamaz. Tavan 144p'ye inse bile
        // "yalnız ses" indirme seçeneği durur (boyutu küçük, ayrı bir karar).
        val sesli = TrackSelector.downloadOptions(
            videoCandidates = video,
            audioCandidates = audio,
            durationSeconds = 60,
            maxHeight = 144,
        )

        val ses = sesli.filter { it.kind == DownloadOption.Kind.AUDIO }
        assertEquals(listOf("audio-140", "audio-139"), ses.map { it.id }, "ses satırları tavandan etkilenmez")
        assertEquals(
            listOf(144, 144),
            sesli.filter { it.kind == DownloadOption.Kind.VIDEO_AUDIO }.mapNotNull { it.height },
        )
    }

    @Test
    fun `tavan degisince ayni adaylardan farkli liste cikar`() {
        // Tazelenmenin **içeriği**: anahtar değiştiğinde liste gerçekten farklı olmalı.
        // (Anahtarın kendisi `:app` testinde: `tavan degisince liste tazelenir`.)
        fun listOf(cap: Int) = TrackSelector.downloadOptions(
            videoCandidates = video,
            audioCandidates = audio,
            durationSeconds = 60,
            maxHeight = cap,
        ).filter { it.kind == DownloadOption.Kind.VIDEO_AUDIO }.mapNotNull { it.height }

        val genis = listOf(720)
        val dar = listOf(480)

        assertTrue(genis.max() > dar.max(), "tavan düşünce liste daralmalı: ${genis} / ${dar}")
        assertTrue(dar.all { it <= 480 }, "480p tavanı aşıldı: $dar")
    }

    @Test
    fun `yalniz ses secenegi tek izli indirme bildirir`() {
        val list = TrackSelector.downloadOptions(video, audio, durationSeconds = 60)

        val ses = list.filter { it.kind == DownloadOption.Kind.AUDIO }
        assertTrue(ses.isNotEmpty())
        assertEquals(1, ses.first().trackCount, "ses-only tek iz (ADR-0010)")
        assertNull(ses.first().height, "ses satırında yükseklik uydurulmaz")
        assertEquals("audio-140", ses.first().id)
        assertEquals(2, list.first().trackCount)
    }

    @Test
    fun `vp09 onekli kodek (manifest dizgisi) vp9 ailesi sayilir ve secilebilir`() {
        val candidates = listOf(
            Candidate(itag = 1, codec = "avc1.64001F", height = 720, bitrate = 500_000),
            Candidate(itag = 2, codec = "vp09.00.40.08", height = 720, bitrate = 400_000),
        )
        // Yalnız vp9 destekliyorsa manifest kodek dizgisi de vp9 ailesi olmalı (vp09 != vp9).
        assertEquals(TrackSelector.VP9, TrackSelector.codecFamily("vp09.00.40.08"))
        val index = TrackSelector.pickVideoIndex(
            candidates,
            maxHeight = 720,
            supportedCodecs = setOf(TrackSelector.VP9),
        )
        assertEquals(1, index, "vp09.* aday? VP9 ailesi olarak seçilmeliydi")
        val options = TrackSelector.videoOptions(candidates, 720, setOf(TrackSelector.VP9))
        assertEquals(listOf("video-2"), options.map { it.id })
    }

    /**
     * **Hızlı başlangıç** (2026-12-17): "Önce hızlı aç" açıkken tercih edilen kodek beklenirken
     * H.264 (donanım) ≤480p yeğlenir; H.264 yoksa en küçük yükseklik; aday yoksa `null`.
     */
    @Test
    fun `hizli baslangic H264 480p altini AV1 VP9'a tercih eder`() {
        val candidates = listOf(
            TrackSelector.Candidate(itag = 398, codec = "av01.0.05M.08", height = 720, bitrate = 900_000),
            TrackSelector.Candidate(itag = 136, codec = "avc1.4D401F", height = 720, bitrate = 1_500_000),
            TrackSelector.Candidate(itag = 134, codec = "avc1.4D401E", height = 360, bitrate = 500_000),
            TrackSelector.Candidate(itag = 133, codec = "avc1.4D400C", height = 144, bitrate = 150_000),
            TrackSelector.Candidate(itag = 135, codec = "avc1.4D4015", height = 480, bitrate = 700_000),
        )
        val index = TrackSelector.pickFastStartIndex(
            candidates, maxHeight = 720, supportedCodecs = setOf(TrackSelector.AV1, TrackSelector.VP9, TrackSelector.H264),
        )
        assertEquals(4, index, "H.264 içinde ≤480p en yüksek: 480p (itag 135)")
        val chosen = candidates[index!!]
        assertEquals("avc1.4D4015", chosen.codec)
    }

    @Test
    fun `hizli baslangic H264 yoksa en kucuk yukseklik - aday yoksa null`() {
        val noAvc = listOf(
            TrackSelector.Candidate(itag = 398, codec = "av01.0.05M.08", height = 720, bitrate = 900_000),
            TrackSelector.Candidate(itag = 244, codec = "vp9", height = 480, bitrate = 500_000),
            TrackSelector.Candidate(itag = 243, codec = "vp9", height = 360, bitrate = 300_000),
        )
        val idx = TrackSelector.pickFastStartIndex(noAvc, maxHeight = 720, supportedCodecs = setOf(TrackSelector.AV1, TrackSelector.VP9, TrackSelector.H264))
        assertEquals(2, idx, "H.264 yok -> en küçük yükseklik (360p VP9)")
        assertNull(TrackSelector.pickFastStartIndex(emptyList()))
        // H.264 var ama yalnız 720p: 480p altı yok -> en küçük H.264 (720p) yine AV1 720p'ye yeğlenir.
        val bigAvcOnly = listOf(
            TrackSelector.Candidate(itag = 398, codec = "av01.0.05M.08", height = 720, bitrate = 900_000),
            TrackSelector.Candidate(itag = 136, codec = "avc1.4D401F", height = 720, bitrate = 1_500_000),
        )
        assertEquals(1, TrackSelector.pickFastStartIndex(bigAvcOnly, maxHeight = 720, supportedCodecs = setOf(TrackSelector.AV1, TrackSelector.H264)))
    }
}
