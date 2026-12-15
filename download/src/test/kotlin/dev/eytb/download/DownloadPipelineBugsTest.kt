package dev.eytb.download

import dev.eytb.gate.ByteRange
import dev.eytb.gate.StreamTrack
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Hattın denetimde bulunan P0/P1 hataları — her test bir tanesini kanıtlar:
 * başka itagtan kalan `.part` sürdürülmez, ölü adres aynı adresle 3 kez denenmez,
 * bloklu okumada iptal `QUEUED`'a döner, yarı commit yetim dosya bırakmaz,
 * ön kontrol ile indirici yer konusunda aynı kuralı söyler, hata metni adres taşımaz.
 */
class DownloadPipelineBugsTest {

    @TempDir
    lateinit var root: File

    private val videoMp4 = FakeMp4(totalBytes = 48 * 1024)
    private val audioMp4 = FakeMp4(totalBytes = 16 * 1024)
    private val smallMp4 = FakeMp4(totalBytes = 10 * 1024)
    private val id = VideoId("jNQXAC9IVRw")
    private val channel = ChannelId("UC4QobU6STFB0P71PMvOGN5A")

    private fun library() = LocalLibrary(root)

    private fun track(url: String, mp4: FakeMp4, isVideo: Boolean, itag: Int = if (isVideo) 136 else 140) =
        StreamTrack(
            url = url,
            itag = itag,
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

    private fun spec(videoUrl: String = "https://media.example/video", videoItag: Int = 136, video: FakeMp4 = videoMp4) =
        DownloadSpec(
            videoId = id,
            channelId = channel,
            title = "Me at the zoo",
            durationSeconds = 19,
            video = track(videoUrl, video, isVideo = true, itag = videoItag),
            audio = track("https://media.example/audio", audioMp4, isVideo = false),
            optionId = "video-$videoItag",
        )

    /** URL'e göre gövde seçen sahte sunucu; `override` kanca ve istek sayacı. */
    private inner class Server : RangeHttp {
        val calls = mutableListOf<Pair<String, ByteRange>>()
        var override: ((url: String, index: Int, range: ByteRange) -> RangeHttpResponse?)? = null
        val payloads = linkedMapOf(
            "https://media.example/video" to videoMp4.bytes,
            "https://media.example/v137" to smallMp4.bytes,
            "https://media.example/audio" to audioMp4.bytes,
        )

        val dataCalls: Map<String, Int>
            get() = calls.filter { it.second.length > 1L }.groupingBy { it.first }.eachCount()

        override fun get(url: String, range: ByteRange): RangeHttpResponse {
            calls += url to range
            override?.invoke(url, calls.size, range)?.let { return it }
            val payload = payloads.getValue(url)
            if (range.start >= payload.size) {
                return RangeHttpResponse(416, ContentRange(-1, -1, payload.size.toLong()), 0, ByteArrayInputStream(ByteArray(0)))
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

    private fun pipeline(
        http: RangeHttp,
        library: LocalLibrary = library(),
        free: () -> Long = { Long.MAX_VALUE },
        refresh: (TrackKind) -> String? = { null },
    ) = DownloadPipeline(
        http = http,
        library = library,
        freeBytes = free,
        chunkBytes = 8 * 1024,
        sleep = {},
        refreshUrl = refresh,
    )

    @Test
    fun `baska itagtan kalan part surdurulmez`() {
        val library = library()
        // v136 içeriği v137'den **farklı**: eski baytlar karışırsa dosya eşit çıkmaz.
        videoMp4.bytes.fill(0x5A, 1024, videoMp4.bytes.size)
        val server = Server()
        // İlk indirme (itag 136) ilk 8 KB'den **sonra** kopuyor (her denemede).
        server.override = { url, _, range ->
            if (url.endsWith("video") && range.start >= 8 * 1024L) throw IOException("kop")
            null
        }
        val first = pipeline(server, library).run(spec())
        assertEquals(DownloadState.FAILED, first.state)
        val stale = File(root, ".tmp").listFiles().orEmpty().filter { it.name.startsWith(id.value) }
        assertTrue(stale.any { it.length() > 0L }, "yarım `.part` kalmalı: ${stale.map { it.name }}")

        // Aynı video, **başka kalite** (itag 137, daha küçük dosya): eski `.part` sürdürülemez.
        server.override = null
        val second = pipeline(server, library).run(spec(videoUrl = "https://media.example/v137", videoItag = 137, video = smallMp4))

        assertEquals(DownloadState.READY, second.state, second.error)
        assertArrayEquals(
            smallMp4.bytes,
            File(root, "jNQXAC9IVRw.video.mp4").readBytes(),
            "başka itagın baytları dosyaya karışmamalı",
        )
    }

    @Test
    fun `olu adres ayni adresle uc kez denenmez`() {
        val server = Server()
        // Ölçüm (`bytes=0-0`) geçiyor, veri isteği 403: adres ölümü. Tazeleyici yok.
        server.override = { url, _, range ->
            if (url.endsWith("video") && range.length > 1L) {
                RangeHttpResponse(403, null, 0, ByteArrayInputStream(ByteArray(0)))
            } else {
                null
            }
        }

        val record = pipeline(server).run(spec())

        assertEquals(DownloadState.FAILED, record.state)
        assertTrue(record.error.orEmpty().contains("HTTP_PERMANENT"), record.error)
        assertEquals(1, server.dataCalls["https://media.example/video"], "ölü adres için tek istek")
    }

    @Test
    fun `bloklu okuma sirasinda iptal kuyruga doner`() {
        var cancel = false
        val server = Server()
        server.override = { url, _, range ->
            if (!url.endsWith("video") || range.length <= 1L) {
                null
            } else {
                val payload = server.payloads.getValue(url)
                val slice = payload.copyOfRange(range.start.toInt(), range.endInclusive.toInt() + 1)
                val body = object : InputStream() {
                    var sent = false
                    override fun read(): Int = 7

                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (!sent) {
                            sent = true
                            return slice.size.also { slice.copyInto(b, off) }
                        }
                        // İkinci okuma: kullanıcı iptal etti, `disconnect()` soketi kapattı.
                        cancel = true
                        throw IOException("Connection shutdown")
                    }
                }
                RangeHttpResponse(
                    206,
                    ContentRange(range.start, range.endInclusive, payload.size.toLong()),
                    slice.size.toLong(),
                    body,
                )
            }
        }

        val record = pipeline(server).run(spec(), stop = { if (cancel) Stop.CANCEL else Stop.CONTINUE })

        assertEquals(DownloadState.QUEUED, record.state, "iptal: ${record.error}")
    }

    @Test
    fun `ikinci iz commit edilemezse ilk iz geride kalmaz`() {
        val library = library()
        // Ses hedefi "taşınamaz": aynı adda dolu bir dizin.
        File(root, "jNQXAC9IVRw.audio.mp4").apply {
            mkdirs()
            File(this, "x").writeText("block")
        }

        val record = pipeline(Server(), library).run(spec())

        assertEquals(DownloadState.FAILED, record.state)
        assertFalse(File(root, "jNQXAC9IVRw.video.mp4").exists(), "yarım demet yetim kalmamalı")
    }

    @Test
    fun `on kontrol ile indirici yer konusunda ayni kurali soyler`() {
        val library = library()
        val tmp = File(root, ".tmp")
        fun usedOnDisk() = tmp.listFiles().orEmpty().sumOf { it.length() }

        // Eski eşik `max(required, 32 MB)` = 32 MB (gereken 64 KB). Her yazılan bayt boş alandan düşüyor.
        val atOldThreshold = Server()
        val record = pipeline(atOldThreshold, library, free = { DownloadBudget.MIN_FREE_BYTES - usedOnDisk() }).run(spec())

        assertTrue(
            record.state == DownloadState.READY || (record.state == DownloadState.FAILED && atOldThreshold.dataCalls.isEmpty()),
            "ya bitmeli ya da ilk bayttan önce reddedilmeli: ${record.state}, ${atOldThreshold.dataCalls} veri isteği, ${record.error}",
        )

        // Yeni eşiğin tam altı: ilk bayttan önce reddedilir.
        val below = Server()
        val refused = pipeline(
            below,
            library,
            free = { DownloadBudget.MIN_FREE_BYTES + 64 * 1024 - 1 - usedOnDisk() },
        ).run(spec())
        assertEquals(DownloadState.FAILED, refused.state)
        assertTrue(below.dataCalls.isEmpty(), "reddedilen indirme tek bayt inmemeli")

        // Yeni eşiğin kendisi: biter.
        val exact = Server()
        val done = pipeline(
            exact,
            library,
            free = { DownloadBudget.MIN_FREE_BYTES + 64 * 1024 - usedOnDisk() },
        ).run(spec())
        assertEquals(DownloadState.READY, done.state, done.error)
    }

    @Test
    fun `hata satiri imzali adres tasimaz`() {
        val signed = "https://rr3---sn-xyz.googlevideo.com/videoplayback?sig=SECRET&expire=1"
        val server = Server()
        server.override = { url, _, range ->
            if (url.endsWith("video")) throw IOException("403 for $signed")
            null
        }

        val record = pipeline(server).run(spec())

        assertEquals(DownloadState.FAILED, record.state)
        assertFalse(record.error.orEmpty().contains("SECRET"), record.error)
        assertFalse(record.error.orEmpty().contains("http"), record.error)
    }
}
