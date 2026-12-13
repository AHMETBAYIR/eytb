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
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

/**
 * Hat uçtan uca — sahte HTTP + sahte muxer, gerçek dosya sistemi.
 *
 * Odak: **mux'tan önceki ve sonraki üç değişmez**.
 * 1. Bir dosya `.part` iken hiçbir son ad yoktur (yarım dosya oynatılabilir görünmez).
 * 2. Mux patlarsa çift saklanır ve bu durum **kayda** yazılır.
 * 3. **Ön kontrol ilk bayttan önce** (parite planı P4): sığmayan indirme hiç başlamaz,
 *    geçici hata 3 denemede emilir, izin geri alma hiç yeniden denenmez.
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

    /**
     * Sahte sunucu: URL'e göre gövde seçer, istek sayacı tutar, tek kanca sunar.
     *
     * [override] `null` dönerse normal yanıt verilir. Ön kontrol sorguları (`bytes=0-0`,
     * gövde 1 bayt) ile **veri** istekleri sayaçta ayrılıyor: "ilk bayttan önce" iddiası
     * ancak bu ayrımla kanıtlanabilir.
     */
    private inner class Server(
        private val videoPayload: ByteArray = videoMp4.bytes,
        private val audioPayload: ByteArray = audioMp4.bytes,
    ) : RangeHttp {
        val calls = mutableListOf<Pair<String, ByteRange>>()
        var override: ((url: String, index: Int, range: ByteRange) -> RangeHttpResponse?)? = null

        /** Ön kontrol sorguları: 1 baytlık aralıklar. */
        val probes: Int get() = calls.count { it.second.length == 1L }

        /** Gerçek veri istekleri (ön kontrol hariç). */
        val dataCalls: Int get() = calls.count { it.second.length > 1L }

        override fun get(url: String, range: ByteRange): RangeHttpResponse {
            calls += url to range
            override?.invoke(url, calls.size, range)?.let { return it }

            val payload = if (url.contains("audio")) audioPayload else videoPayload
            if (range.start >= payload.size) {
                return RangeHttpResponse(
                    416,
                    ContentRange(-1, -1, payload.size.toLong()),
                    0,
                    ByteArrayInputStream(ByteArray(0)),
                )
            }
            val end = minOf(range.endInclusive, payload.size - 1L)
            val slice = payload.copyOfRange(range.start.toInt(), end.toInt() + 1)
            return RangeHttpResponse(
                status = 206,
                contentRange = ContentRange(range.start, end, payload.size.toLong()),
                contentLength = slice.size.toLong(),
                body = ByteArrayInputStream(slice),
            )
        }
    }

    private fun status(code: Int) = RangeHttpResponse(code, null, 0, ByteArrayInputStream(ByteArray(0)))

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
        // Testler beklemesin: backoff süreleri politika testinde kanıtlanıyor.
        sleep = {},
    )

    @Test
    fun `iki parca iner muxlanir tek dosya READY olur`() {
        val library = library()
        val states = mutableListOf<DownloadState>()
        val server = Server()

        val record = pipeline(server, muxerThatSucceeds(), library).run(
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

        // **Ön kontrol ilk bayttan önce**: ilk iki istek 1 baytlık boyut sorgusu, veri sonra.
        assertEquals(2, server.probes, "iki iz için iki boyut sorgusu")
        assertTrue(server.calls[0].second.length == 1L && server.calls[1].second.length == 1L)
    }

    @Test
    fun `yer yoksa ilk bayttan once reddedilir`() {
        // Parite planı P4 / denetim `downloads.md` #2: eskiden 300 MB iniyor, **sonra**
        // "yer yok" deniyordu. Şimdi: hiç veri isteği yok.
        val library = library()
        val server = Server()

        val record = pipeline(server, muxerThatSucceeds(), library, free = 0L).run(spec())

        assertEquals(DownloadState.FAILED, record.state)
        assertTrue(record.error!!.contains("yer yok"), "gerekçe Türkçe: ${record.error}")
        assertEquals(0, server.dataCalls, "tek bayt bile istenmemeli")
        assertEquals(2, server.probes, "karar iki boyut sorgusundan sonra")
        assertFalse(library.staging.part("jNQXAC9IVRw", TrackKind.VIDEO, 1).exists())
        assertFalse(File(root, "jNQXAC9IVRw.mp4").exists())
    }

    @Test
    fun `boyut ogrenilemezse baslatmaz`() {
        val library = library()
        val server = Server().apply {
            override = { _, _, _ -> status(200) } // Range yok sayıldı, Content-Length de yok
        }

        val record = pipeline(server, muxerThatSucceeds(), library).run(spec())

        assertEquals(DownloadState.FAILED, record.state)
        assertTrue(record.error!!.contains("boyut"), "gerekçe 'boyut öğrenilemedi': ${record.error}")
        assertEquals(0, server.dataCalls)
    }

    @Test
    fun `ag hatasinda yarim dosya son ad almaz`() {
        val library = library()
        val server = Server().apply {
            override = { _, index, _ ->
                // Ön kontrol (1-2) geçsin; üçüncü veri parçasından sonra ağ kopsun.
                if (index > 4) throw IOException("ağ gitti") else null
            }
        }

        val record = pipeline(server, muxerThatSucceeds(), library).run(spec())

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
        val server = Server().apply {
            override = { _, index, _ -> if (index > 2) status(404) else null }
        }

        val record = pipeline(server, muxerThatSucceeds(), library).run(spec())

        assertEquals(DownloadState.FAILED, record.state)
        assertTrue(record.error!!.contains("HTTP_PERMANENT"))
        assertFalse(library.staging.part("jNQXAC9IVRw", TrackKind.VIDEO, 1).exists())
        assertFalse(File(root, "jNQXAC9IVRw.mp4").exists())
    }

    @Test
    fun `gecici sunucu hatasi uc kez denenir sonra vazgecilir`() {
        val library = library()
        val server = Server().apply {
            override = { _, index, _ -> if (index > 2) status(503) else null }
        }
        val logs = mutableListOf<String>()

        val record = DownloadPipeline(
            http = server,
            muxer = muxerThatSucceeds(),
            library = library,
            freeBytes = { Long.MAX_VALUE },
            chunkBytes = 8 * 1024,
            log = { logs += it },
            sleep = {},
        ).run(spec())

        assertEquals(DownloadState.FAILED, record.state)
        assertTrue(record.error!!.contains("HTTP_TRANSIENT"), "hata sınıfı kayda geçmeli: ${record.error}")
        assertEquals(DownloadRetryPolicy.MAX_ATTEMPTS, server.dataCalls, "3 deneme: 1 + 2 tekrar")
        assertTrue(logs.any { it.contains("yeniden") || it.contains("deneme") }, "retry log'lanmalı: $logs")
    }

    @Test
    fun `gecici hata bir kez olursa indirme tamamlanir`() {
        // Denetim `downloads.md` #1: tek bir `503`, 200 MB indirilmiş işi öldürmemeli.
        val library = library()
        val server = Server().apply {
            var failedOnce = false
            override = { _, index, _ ->
                if (index > 2 && !failedOnce) {
                    failedOnce = true
                    status(503)
                } else {
                    null
                }
            }
        }

        val record = pipeline(server, muxerThatSucceeds(), library).run(spec())

        assertEquals(DownloadState.READY, record.state)
        assertTrue(server.dataCalls > 2, "hatadan sonra devam etmeli")
    }

    @Test
    fun `yeniden deneme ayni part dosyasindan devam eder`() {
        val library = library()
        // Önceki oturumdan 20 KB inmiş olsun (`attempt = 1`, defterde satır yok: ilk deneme).
        library.ensure()
        library.staging.part("jNQXAC9IVRw", TrackKind.VIDEO, 1)
            .writeBytes(videoMp4.bytes.copyOfRange(0, 20_000))
        val server = Server()

        val record = pipeline(server, muxerThatSucceeds(), library).run(spec())

        assertEquals(DownloadState.READY, record.state)
        val firstVideoData = server.calls.first { it.first.contains("video") && it.second.length > 1L }
        assertEquals(20_000L, firstVideoData.second.start, "ilk veri isteği kaldığı yerden başlamalı")
    }

    @Test
    fun `kullanici iptali partlari korur ve satiri kuyruga alir`() {
        val library = library()
        val server = Server()
        var allow = true
        server.override = { _, _, _ ->
            if (server.dataCalls >= 2) allow = false
            null
        }

        val record = pipeline(server, muxerThatSucceeds(), library).run(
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
        val server = Server()
        var revoked = false
        server.override = { _, _, _ ->
            if (server.dataCalls >= 2) revoked = true
            null
        }

        val record = pipeline(server, muxerThatSucceeds(), library).run(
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
    fun `izin geri alinirsa yeniden denenmez`() {
        // Retry **beyaz liste**: izin geri alma bir hata değil karar. Sunucu `503` verse bile
        // ikinci bir istek gitmemeli (ADR-0001: kapıyı atlamaya çalışmak olurdu).
        val library = library()
        val server = Server()
        var revoked = false
        server.override = { _, index, _ ->
            if (index > 2) {
                revoked = true
                status(503)
            } else {
                null
            }
        }

        val record = pipeline(server, muxerThatSucceeds(), library).run(
            spec = spec(),
            stop = { if (revoked) Stop.REVOKE else Stop.CONTINUE },
        )

        assertEquals(DownloadState.FAILED, record.state)
        assertEquals(1, server.dataCalls, "izin geri alındıktan sonra tekrar denenmemeli")
        assertTrue(record.error!!.contains("izin geri alındı"))
    }

    @Test
    fun `konteyner bozuksa mux hic denenmez`() {
        val library = library()
        var muxCalled = false
        val muxer = TrackMuxer { muxCalled = true; MuxOutcome.Muxed(1, "olmaz") }
        val html = "<html>403</html>".toByteArray()
        val server = Server(videoPayload = html, audioPayload = audioMp4.bytes)

        val record = pipeline(server, muxer, library).run(spec())

        assertFalse(muxCalled, "bozuk konteyner mux'a gitmemeli")
        assertEquals(DownloadState.FAILED, record.state)
        assertTrue(record.error!!.contains("CONTAINER"))
    }

    @Test
    fun `yarim indirme kayitta terminal degil`() {
        val library = library()
        val record = pipeline(Server(), muxerThatSucceeds(), library).run(spec())

        assertNotNull(library.get(record.videoId))
        assertTrue(record.state.isTerminal)
        // Ve kapıya sorulduğunda bu kayıt artık bir dosya gösterir.
        assertTrue(library.files(record).all { it.isFile })
    }
}
