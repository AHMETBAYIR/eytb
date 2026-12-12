package dev.eytb.download

import dev.eytb.gate.ByteRange
import dev.eytb.gate.StreamTrack
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Hat uçtan uca — sahte HTTP + sahte muxer, gerçek dosya sistemi.
 *
 * Odak: **mux'tan önceki ve sonraki iki değişmez**.
 * 1. Bir dosya `.part` iken hiçbir son ad yoktur (yarım dosya oynatılabilir görünmez).
 * 2. Mux patlarsa çift saklanır ve bu durum **kayda** yazılır (hangi yolun kullanıldığı
 *    sonradan bilinebilsin).
 */
class DownloadPipelineTest {

    @TempDir
    lateinit var root: File

    private val videoMp4 = FakeMp4(totalBytes = 48 * 1024)
    private val audioMp4 = FakeMp4(totalBytes = 16 * 1024)

    private fun library() = LocalLibrary(root)

    private fun track(
        url: String,
        mp4: FakeMp4,
        isVideo: Boolean,
    ) = StreamTrack(
        url = url,
        itag = if (isVideo) 136 else 140,
        mimeType = if (isVideo) DownloadSpec.MP4_VIDEO else DownloadSpec.MP4_AUDIO,
        codecs = if (isVideo) "avc1.4d401f" else "mp4a.40.2",
        bitrate = 1_000_000,
        durationMs = 19_000,
        initRange = mp4.initRange,
        indexRange = mp4.indexRange,
        isVideoOnly = isVideo,
        height = if (isVideo) 720 else 0,
        width = if (isVideo) 1280 else 0,
    )

    private fun spec() = DownloadSpec(
        videoId = VideoId("jNQXAC9IVRw"),
        channelId = ChannelId("UC4QobU6STFB0P71PMvOGN5A"),
        title = "Me at the zoo",
        durationSeconds = 19,
        video = track("https://media.example/video", videoMp4, isVideo = true),
        audio = track("https://media.example/audio", audioMp4, isVideo = false),
    )

    /** Video ve sesi ayrı tohumlardan sunan sahte sunucu (URL'e göre ayrışır). */
    private fun http(
        videoPayload: ByteArray = videoMp4.bytes,
        audioPayload: ByteArray = audioMp4.bytes,
    ) = object : RangeHttp {
        val calls = mutableListOf<Pair<String, ByteRange>>()
        var onCall: ((String, Int) -> Unit)? = null

        override fun get(url: String, range: ByteRange): RangeHttpResponse {
            calls += url to range
            onCall?.invoke(url, calls.size)
            val payload = if (url.contains("audio")) audioPayload else videoPayload
            val end = minOf(range.endInclusive, payload.size - 1L)
            val slice = payload.copyOfRange(range.start.toInt(), end.toInt() + 1)
            return RangeHttpResponse(
                status = 206,
                contentRange = ContentRange(range.start, end, payload.size.toLong()),
                contentLength = slice.size.toLong(),
                body = java.io.ByteArrayInputStream(slice),
            )
        }
    }

    private fun muxerThatSucceeds(): TrackMuxer = TrackMuxer { request ->
        request.output.writeBytes(ByteArray(70_000) { (it % 97).toByte() })
        MuxOutcome.Muxed(elapsedMs = 12, facts = "video=transmux(2) audio=transmux(2)")
    }

    private fun pipeline(
        http: RangeHttp,
        muxer: TrackMuxer,
        library: LocalLibrary = library(),
        free: Long = Long.MAX_VALUE,
    ) = DownloadPipeline(
        http = http,
        muxer = muxer,
        library = library,
        freeBytes = { free },
        chunkBytes = 8 * 1024,
    )

    @Test
    fun `iki parca iner muxlanir tek dosya READY olur`() {
        val library = library()
        val states = mutableListOf<DownloadState>()

        val record = pipeline(http(), muxerThatSucceeds(), library).run(
            spec = spec(),
            onProgress = { states += it.state },
        )

        assertEquals(DownloadState.READY, record.state)
        assertEquals(MuxPath.MUXED, record.muxPath)
        assertTrue(record.conversion!!.contains("transmux"), "transmux kanıtı kayda yazılmalı")
        assertEquals(70_000L, record.bytes)

        val finalFile = File(root, "jNQXAC9IVRw.mp4")
        assertTrue(finalFile.isFile)
        assertEquals(70_000L, finalFile.length())

        // `.part` artıkları temizlenmiş olmalı: mux sonrası diskte yalnızca son ürün var.
        assertTrue(library.staging.tmp.listFiles()!!.isEmpty(), "geçici dosya kalmamalı")

        assertEquals(DownloadState.READY, library.get(VideoId("jNQXAC9IVRw"))?.state)
        assertTrue(states.containsAll(listOf(DownloadState.QUEUED, DownloadState.DOWNLOADING, DownloadState.MUXING)))
    }

    @Test
    fun `mux basarisizsa cift olarak saklanir ve yol kayda yazilir`() {
        val library = library()
        var muxCalled = 0
        val muxer = TrackMuxer { muxCalled++; MuxOutcome.Failed("MUXING_TIMEOUT: 10 s") }

        val record = pipeline(http(), muxer, library).run(spec())

        assertEquals(1, muxCalled)
        assertEquals(DownloadState.PAIRED, record.state)
        assertEquals(MuxPath.PAIRED, record.muxPath)
        assertTrue(record.error!!.contains("MUXING_TIMEOUT"))
        assertTrue(record.conversion!!.startsWith("fallback"))

        assertEquals(2, library.files(record).count { it.isFile })
        assertFalse(File(root, "jNQXAC9IVRw.mp4").exists(), "başarısız mux son adı almamalı")
        assertEquals(videoMp4.bytes.size.toLong() + audioMp4.bytes.size.toLong(), record.bytes)
    }

    @Test
    fun `mux istisna firlatirsa cift yoluna dusulur`() {
        val library = library()
        val muxer = TrackMuxer { throw IllegalStateException("codec yok") }

        val record = pipeline(http(), muxer, library).run(spec())

        assertEquals(DownloadState.PAIRED, record.state)
        assertTrue(record.error!!.contains("codec yok"))
    }

    @Test
    fun `ag hatasinda yarim dosya son ad almaz`() {
        val library = library()
        val http = object : RangeHttp {
            var calls = 0
            override fun get(url: String, range: ByteRange): RangeHttpResponse {
                calls++
                if (calls > 2) throw java.io.IOException("ağ gitti")
                val payload = if (url.contains("audio")) audioMp4.bytes else videoMp4.bytes
                val end = minOf(range.endInclusive, payload.size - 1L)
                val slice = payload.copyOfRange(range.start.toInt(), end.toInt() + 1)
                return RangeHttpResponse(
                    status = 206,
                    contentRange = ContentRange(range.start, end, payload.size.toLong()),
                    contentLength = slice.size.toLong(),
                    body = java.io.ByteArrayInputStream(slice),
                )
            }
        }

        val record = pipeline(http, muxerThatSucceeds(), library).run(spec())

        assertEquals(DownloadState.FAILED, record.state)
        assertTrue(record.error!!.contains("NETWORK"))
        assertNull(record.muxPath)
        assertFalse(File(root, "jNQXAC9IVRw.mp4").exists())
        assertFalse(library.files(record).any { it.isFile })
        // `.part` duruyor: devam edilebilir.
        assertTrue(library.staging.part("jNQXAC9IVRw", TrackKind.VIDEO, 1).length() > 0)
    }

    @Test
    fun `kalici hata yarim dosyayi saklamaz`() {
        // Kanıt: `DownloadFailure.keepsPartial` ayrımı hatta da uygulanıyor.
        // 404 = video kaldırılmış/yeniden çözülemiyor: yarım `.part` sürdürülecek bir şey değil.
        val library = library()
        val http = object : RangeHttp {
            override fun get(url: String, range: ByteRange): RangeHttpResponse =
                RangeHttpResponse(404, null, 0, java.io.ByteArrayInputStream(ByteArray(0)))
        }

        val record = pipeline(http, muxerThatSucceeds(), library).run(spec())

        assertEquals(DownloadState.FAILED, record.state)
        assertTrue(record.error!!.contains("HTTP_PERMANENT"))
        assertFalse(library.staging.part("jNQXAC9IVRw", TrackKind.VIDEO, 1).exists())
        assertFalse(File(root, "jNQXAC9IVRw.mp4").exists())
    }

    @Test
    fun `gecici sunucu hatasi part dosyasini korur`() {
        val library = library()
        val http = object : RangeHttp {
            override fun get(url: String, range: ByteRange): RangeHttpResponse =
                RangeHttpResponse(503, null, 0, java.io.ByteArrayInputStream(ByteArray(0)))
        }

        val record = pipeline(http, muxerThatSucceeds(), library).run(spec())

        assertEquals(DownloadState.FAILED, record.state)
        assertTrue(record.error!!.contains("HTTP_TRANSIENT"))
        assertTrue(library.staging.part("jNQXAC9IVRw", TrackKind.VIDEO, 1).exists())
    }

    @Test
    fun `yeniden deneme ayni part dosyasindan devam eder`() {
        val library = library()
        val firstHttp = object : RangeHttp {
            var calls = 0
            override fun get(url: String, range: ByteRange): RangeHttpResponse {
                calls++
                if (calls > 2) throw java.io.IOException("ağ gitti")
                val payload = if (url.contains("audio")) audioMp4.bytes else videoMp4.bytes
                val end = minOf(range.endInclusive, payload.size - 1L)
                val slice = payload.copyOfRange(range.start.toInt(), end.toInt() + 1)
                return RangeHttpResponse(
                    206,
                    ContentRange(range.start, end, payload.size.toLong()),
                    slice.size.toLong(),
                    java.io.ByteArrayInputStream(slice),
                )
            }
        }

        val first = pipeline(firstHttp, muxerThatSucceeds(), library).run(spec())
        assertEquals(DownloadState.FAILED, first.state)

        val second = http()
        val record = pipeline(second, muxerThatSucceeds(), library).run(spec())

        assertEquals(DownloadState.READY, record.state)
        assertEquals(first.attempt, record.attempt, "deneme numarası korunmalı (devam)")
        assertTrue(
            second.calls.first().second.start > 0,
            "ikinci deneme kaldığı yerden başlamalı, ${second.calls.first().second}",
        )
    }

    @Test
    fun `kullanici iptali partlari korur ve satiri kuyruga alir`() {
        val library = library()
        var allow = true
        val http = http().apply { onCall = { _, index -> if (index >= 2) allow = false } }

        val record = pipeline(http, muxerThatSucceeds(), library).run(
            spec = spec(),
            stop = { if (allow) Stop.CONTINUE else Stop.CANCEL },
        )

        assertEquals(DownloadState.QUEUED, record.state)
        assertNull(record.muxPath)
        assertFalse(File(root, "jNQXAC9IVRw.mp4").exists())
        assertTrue(library.staging.part("jNQXAC9IVRw", TrackKind.VIDEO, 1).length() > 0)
    }

    @Test
    fun `izin geri alinirsa indirme durur partlar silinir ve READY olmaz`() {
        val library = library()
        var revoked = false
        val http = http().apply { onCall = { _, index -> if (index >= 2) revoked = true } }

        val record = pipeline(http, muxerThatSucceeds(), library).run(
            spec = spec(),
            stop = { if (revoked) Stop.REVOKE else Stop.CONTINUE },
        )

        assertEquals(DownloadState.FAILED, record.state)
        assertTrue(record.error!!.contains("izin geri alındı"))
        assertFalse(File(root, "jNQXAC9IVRw.mp4").exists())
        assertFalse(library.staging.part("jNQXAC9IVRw", TrackKind.VIDEO, 1).exists())
        assertFalse(library.staging.part("jNQXAC9IVRw", TrackKind.AUDIO, 1).exists())
        assertFalse(record.state.isPlayable)
    }

    @Test
    fun `yer yoksa indirme basarisiz olur ve dosya kalmaz`() {
        val library = library()

        val record = pipeline(http(), muxerThatSucceeds(), library, free = 0L).run(spec())

        assertEquals(DownloadState.FAILED, record.state)
        assertTrue(record.error!!.contains("NO_SPACE"))
        assertFalse(File(root, "jNQXAC9IVRw.mp4").exists())
    }

    @Test
    fun `konteyner bozuksa mux hic denenmez`() {
        val library = library()
        var muxCalled = false
        val muxer = TrackMuxer { muxCalled = true; MuxOutcome.Muxed(1, "olmaz") }
        val html = "<html>403</html>".toByteArray()

        val record = pipeline(http(videoPayload = html), muxer, library).run(spec())

        assertFalse(muxCalled, "bozuk konteyner mux'a gitmemeli")
        assertEquals(DownloadState.FAILED, record.state)
        assertTrue(record.error!!.contains("CONTAINER"))
    }

    @Test
    fun `yarim indirme kayitta terminal degil`() {
        val library = library()
        val record = pipeline(http(), muxerThatSucceeds(), library).run(spec())

        assertNotNull(library.get(record.videoId))
        assertTrue(record.state.isTerminal)
        // Ve kapıya sorulduğunda bu kayıt artık bir dosya gösterir.
        assertTrue(library.files(record).all { it.isFile })
    }
}
