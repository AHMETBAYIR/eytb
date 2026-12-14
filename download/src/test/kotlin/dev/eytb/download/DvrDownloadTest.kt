package dev.eytb.download

import dev.eytb.gate.ByteRange
import dev.eytb.gate.StreamTrack
import dev.eytb.gate.VideoStreams
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Ticket 43 — **bitmiş canlı yayın (DVR) indirilebilir**.
 *
 * DVR kaydı normal video gibi tek dosya değil: `SegmentTemplate` + `SegmentTimeline` ile
 * `sq=0 … sq=N` numaralı parçalardan oluşuyor (`:data-extractor/DashManifests.postLiveDvr`).
 * Bu yüzden `StreamTrack.initRange`/`indexRange` **yoktur** ve ticket 37'nin "indirilemiyor"
 * bulgusu tam olarak oradan geliyordu.
 *
 * Buradaki kanıt zinciri üç halka:
 * 1. DVR manifesti **parça planı** veriyor ([DvrSegments]) ve `downloadable = true`.
 * 2. Parçalar **sırayla** iniyor; mux'a giden iki dosya, parçaların bayt-bayt birleşimi.
 * 3. Canlı (bitmemiş) yayında indirme **hâlâ yok**; ön kontrol DVR'da **atlanmıyor**.
 *
 * Not (dürüstlük): `Transformer`/Media3 mux'u burada sahte — JVM'de gerçek muxer yok.
 * Test, mux' **girdisinin** eksiksiz ve sıralı olduğunu kanıtlıyor; cihazda yapılan gerçek
 * mux kanıtı ayrı (`.scratch/eytb-v1/issues/43-dvr-indirilebilir.md`).
 */
class DvrDownloadTest {

    @TempDir
    lateinit var root: File

    private val videoId = VideoId("dvr-vid")

    // ---- DVR manifesti: üreticinin yazdığı biçim (startNumber=0, initialization YOK) ----

    private fun dvrManifest(base: String, segments: Int): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static">
          <Period>
            <AdaptationSet mimeType="video/mp4">
              <Representation id="0" codecs="avc1.4d401f" bandwidth="800000" width="1280" height="720">
                <SegmentTemplate startNumber="0" timescale="1000"
                    media="$base&amp;sq=${'$'}Number${'$'}">
                  <SegmentTimeline>
                    <S d="5000" r="${segments - 1}" />
                  </SegmentTimeline>
                </SegmentTemplate>
              </Representation>
            </AdaptationSet>
          </Period>
        </MPD>
        """.trimIndent()

    /** OTF manifesti: `initialization` **var** → DVR değil, plan kurulamaz (fail-closed). */
    private fun otfManifest(base: String): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static">
          <Period>
            <AdaptationSet mimeType="video/mp4">
              <Representation id="0" codecs="avc1.4d401f" bandwidth="800000" width="1280" height="720">
                <SegmentTemplate startNumber="1" timescale="1000"
                    initialization="$base&amp;sq=0" media="$base&amp;sq=${'$'}Number${'$'}">
                  <SegmentTimeline>
                    <S d="5000" r="3" />
                  </SegmentTimeline>
                </SegmentTemplate>
              </Representation>
            </AdaptationSet>
          </Period>
        </MPD>
        """.trimIndent()

    private fun track(base: String, isVideo: Boolean, mp4: Boolean = true) = StreamTrack(
        url = base,
        itag = if (isVideo) 136 else 140,
        mimeType = when {
            isVideo && mp4 -> DownloadSpec.MP4_VIDEO
            isVideo -> "video/webm"
            mp4 -> DownloadSpec.MP4_AUDIO
            else -> "audio/webm"
        },
        codecs = if (isVideo) {
            if (mp4) "avc1.4d401f" else "vp9"
        } else {
            if (mp4) "mp4a.40.2" else "opus"
        },
        bitrate = if (isVideo) 800_000 else 128_000,
        durationMs = 60_000,
        // DVR: numaralı parçalar → bayt aralığı **yok**.
        initRange = null,
        indexRange = null,
        isVideoOnly = isVideo,
        height = if (isVideo) 720 else 0,
        width = if (isVideo) 1280 else 0,
    )

    private fun streams(
        isLive: Boolean = false,
        isDvr: Boolean = true,
        mp4: Boolean = true,
        videoManifest: String = dvrManifest("https://media.example/v", 3),
        audioManifest: String = dvrManifest("https://media.example/a", 2),
    ) = VideoStreams(
        videoId = videoId,
        channelId = ChannelId("kanal-1"),
        title = "Biten canlı yayın",
        durationSeconds = 60,
        audio = track("https://media.example/a", isVideo = false, mp4 = mp4),
        video = track("https://media.example/v", isVideo = true, mp4 = mp4),
        audioDashManifest = audioManifest,
        videoDashManifest = videoManifest,
        isLive = isLive,
        isDvr = isDvr,
    )

    // ---------------------------------------------------------------- manifest katmanı

    @Test
    fun `bitmis canli yayin indirilebilir`() {
        val dvr = streams()

        // Tek karar noktası: arayüz düğmeyi buna bakarak çiziyor.
        assertTrue(dvr.downloadable, "DVR indirilebilir olmalı (bayt aralığı yok ama plan var)")
        assertFalse(dvr.isLive, "DVR canlı değil")

        val spec = DownloadSpec.from(dvr)

        assertTrue(spec.segmented)
        val video = spec.segmentsFor(TrackKind.VIDEO)!!
        val audio = spec.segmentsFor(TrackKind.AUDIO)!!
        assertEquals(3, video.count, "<S r=\"2\"> → 3 parça (r tekrar sayısıdır)")
        assertEquals(2, audio.count)
        assertEquals(0, video.first)
        assertEquals("https://media.example/v&sq=1", video.urlOf(1), "XML kaçışı çözülmüş olmalı")
        assertEquals("https://media.example/a&sq=0", audio.urlOf(0))
        assertTrue(spec.segmentsFor(TrackKind.VIDEO)!!.estimatedBytes > 0, "ön kontrol için tahmin var")
    }

    @Test
    fun `dvr webm cifti indirilemez`() {
        // **Bugünün gerçeği** (ölçüldü, 2026-12-14): YouTube DVR kayıtlarını VP9/Opus
        // (webm) sunuyor — beş bitmiş yayında menüde tek bir `avc1` seçeneği yok.
        // Mux hattı MP4 ister; webm çiftini MP4'e mux'lamak bozuk dosya riski demek.
        // Bu yüzden düğme **çizilmiyor** (hata veren düğme yasak) ve spec fail-closed.
        val webm = streams(mp4 = false)

        assertFalse(webm.downloadable, "webm DVR çifti indirilebilir görünmemeli")
        val error = assertThrows(IllegalArgumentException::class.java) { DownloadSpec.from(webm) }
        assertTrue(error.message!!.contains("mimeType"), error.message!!)
    }

    @Test
    fun `bitmemis canlida indirme yok`() {
        // Regresyon koruması: canlıyı "DVR gibi" indirmeye kalkışmak, bitmeyen bir akışı
        // indirmek demek. Bayrak hiçbir zaman `downloadable` üretmemeli.
        val live = streams(isLive = true, isDvr = false)

        assertFalse(live.downloadable)
        val error = assertThrows(IllegalArgumentException::class.java) { DownloadSpec.from(live) }
        assertTrue(error.message!!.contains("canlı yayın indirilemez"), error.message!!)
    }

    @Test
    fun `dvr olmayan segment akisi hala reddedilir`() {
        // OTF (bayt aralığı yok, DVR de değil): parça sayısı manifestte yazmıyor →
        // eksik parçalarla yarım MP4 üretmek yerine indirme reddediliyor.
        val otf = streams(isDvr = false, videoManifest = otfManifest("https://media.example/v"))

        assertFalse(otf.downloadable)
        val error = assertThrows(IllegalArgumentException::class.java) { DownloadSpec.from(otf) }
        assertTrue(error.message!!.contains("segment tabanlı akış indirilemez"), error.message!!)
    }

    // ------------------------------------------------------------------- hat uçtan uca

    /** Parçalar: her `sq` için ayrı, ayırt edilebilir baytlar. */
    private fun segmentBytes(base: String, number: Int): ByteArray =
        ByteArray(1_000) { ((it + number * 17 + base.hashCode()) and 0xFF).toByte() }

    private inner class SegmentServer : RangeHttp {
        val urls = mutableListOf<String>()

        override fun get(url: String, range: ByteRange): RangeHttpResponse {
            urls += url
            val number = Regex("""sq=(\d+)""").find(url)?.groupValues?.get(1)?.toInt()
                ?: return RangeHttpResponse(404, null, 0, ByteArrayInputStream(ByteArray(0)))
            val base = if (url.contains("/a")) "a" else "v"
            val payload = segmentBytes(base, number)
            return RangeHttpResponse(
                status = 206,
                contentRange = ContentRange(0, payload.size - 1L, payload.size.toLong()),
                contentLength = payload.size.toLong(),
                body = ByteArrayInputStream(payload),
            )
        }
    }

    private fun pipeline(http: RangeHttp, muxer: TrackMuxer, library: LocalLibrary, free: Long) =
        DownloadPipeline(
            http = http,
            muxer = muxer,
            library = library,
            freeBytes = { free },
            sleep = {},
        )

    @Test
    fun `dvr indirmesi mux sonrasi oynatilabilir dosya uretir`() {
        val library = LocalLibrary(root)
        val server = SegmentServer()
        var muxInputs: Pair<ByteArray, ByteArray>? = null

        val muxer = TrackMuxer { request ->
            // Mux'a giden **girdinin** kendisini yakala: iddia "dosya üretildi" değil,
            // "parçalar eksiksiz ve sıralı olarak mux'a ulaştı".
            muxInputs = request.video.readBytes() to request.audio.readBytes()
            request.output.writeBytes(request.video.readBytes())
            MuxOutcome.Muxed(elapsedMs = 3, facts = "video=transmux(2) audio=transmux(2)")
        }

        val record = pipeline(server, muxer, library, free = Long.MAX_VALUE)
            .run(spec = DownloadSpec.from(streams()))

        assertEquals(DownloadState.READY, record.state, "gerekçe: ${record.error}")
        assertEquals(MuxPath.MUXED, record.muxPath)

        val inputs = muxInputs
        assertNotNull(inputs, "mux çağrılmadı")
        val (videoIn, audioIn) = inputs!!
        val expectedVideo = (0 until 3).flatMap { segmentBytes("v", it).toList() }.toByteArray()
        val expectedAudio = (0 until 2).flatMap { segmentBytes("a", it).toList() }.toByteArray()

        assertArrayEquals(expectedVideo, videoIn, "video parçaları sırayla ve eksiksiz birleşmeli")
        assertArrayEquals(expectedAudio, audioIn, "ses parçaları sırayla ve eksiksiz birleşmeli")

        val finalFile = File(root, "${videoId.value}.mp4")
        assertTrue(finalFile.isFile, "mux çıktısı son adını almalı")
        assertTrue(finalFile.length() > 0L)
        assertEquals(expectedVideo.size.toLong(), finalFile.length())

        // Devam dosyası ve `.part` artıkları temizlenmiş olmalı.
        assertTrue(
            library.staging.tmp.listFiles()!!.isEmpty(),
            "geçici dosya kalmamalı: ${library.staging.tmp.listFiles()!!.map { it.name }}",
        )
        assertTrue(
            server.urls.any { it.endsWith("sq=0") } && server.urls.any { it.endsWith("sq=2") },
            "istenen parçalar: ${server.urls}",
        )
    }

    @Test
    fun `dvr on kontrolu atlanmaz`() {
        // "Preflight/space accounting still runs for DVR (no silent skip)": yer yoksa
        // **tek parça bile** istenmez. DVR'da boyut tahminle geliyor — atlanmıyor, kullanılıyor.
        val library = LocalLibrary(root)
        val server = SegmentServer()

        val record = pipeline(server, TrackMuxer { MuxOutcome.Failed("çağrılmamalı") }, library, free = 0L)
            .run(spec = DownloadSpec.from(streams()))

        assertEquals(DownloadState.FAILED, record.state)
        assertTrue(record.error!!.contains("yer yok"), "gerekçe Türkçe: ${record.error}")
        assertTrue(server.urls.isEmpty(), "hiçbir parça istenmemeli: ${server.urls}")
        assertFalse(File(root, "${videoId.value}.mp4").exists())
    }
}
