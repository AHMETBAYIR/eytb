package dev.eytb.download

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Aralıklı indirici — sahte HTTP ile.
 *
 * Her testte iddia edilen şey tek: **hangi `Range` başlığının gittiği** ve **diskte ne
 * kaldığı**. Bir indiricinin en tehlikeli hatası yanlış konumdan devam etmektir; bu,
 * dosyayı doğru boyutta ama bozuk içerikle bitirir ve ancak mux'ta ortaya çıkar.
 */
class RangeDownloaderTest {

    @TempDir
    lateinit var dir: File

    private val mp4 = FakeMp4(totalBytes = 40 * 1024)

    private fun request(url: String = "https://media.example/v") = RangeDownloader.TrackRequest(
        url = url,
        initRange = mp4.initRange,
        indexRange = mp4.indexRange,
        kind = TrackKind.VIDEO,
    )

    private fun downloader(http: RangeHttp, free: Long = Long.MAX_VALUE) = RangeDownloader(
        http = http,
        chunkBytes = 8 * 1024,
        freeBytes = { free },
    )

    @Test
    fun `ilk istek baslatma araligini ister ve toplam boyutu ogrenir`() {
        val http = FakeRangeHttp(mp4.bytes)
        val part = File(dir, "v.part")

        val result = downloader(http).download(request(), part)

        assertTrue(result is TrackDownload.Done)
        result as TrackDownload.Done
        assertEquals(mp4.bytes.size.toLong(), result.bytes)
        assertEquals(mp4.bytes.size.toLong(), result.total)
        assertEquals(mp4.initRange, http.calls.first().range, "ilk istek initRange olmalı")
        assertEquals(mp4.indexRange, http.calls[1].range, "ikinci istek indexRange olmalı")
        assertArrayEquals(mp4.bytes, part.readBytes())
    }

    @Test
    fun `diskteki bayttan devam eder`() {
        val http = FakeRangeHttp(mp4.bytes)
        val part = File(dir, "v.part").apply { writeBytes(mp4.bytes.copyOfRange(0, 20_000)) }

        val result = downloader(http).download(request(), part)

        assertTrue(result is TrackDownload.Done)
        assertEquals(20_000L, http.calls.first().range.start, "ilk istek kaldığı yerden başlamalı")
        assertArrayEquals(mp4.bytes, part.readBytes(), "devam eden dosya bozulmamalı")
    }

    @Test
    fun `tamamlanmis dosya 416 ile dogrulanir ve yeniden indirilmez`() {
        // Boyut hiçbir yerde saklanmıyor (tek doğruluk kaynağı dosyanın kendisi), bu yüzden
        // "bitti mi" sorusu tek bir `Range` isteğiyle sorulur. Sunucu `416` +
        // `Content-Range: bytes */N` döner, indirici bunu "tamam" olarak okur — bayt
        // yeniden inmez.
        val http = FakeRangeHttp(mp4.bytes)
        val part = File(dir, "v.part").apply { writeBytes(mp4.bytes) }

        val result = downloader(http).download(request(), part)

        assertTrue(result is TrackDownload.Done)
        result as TrackDownload.Done
        assertEquals(1, http.calls.size, "tek doğrulama isteği")
        assertEquals(mp4.bytes.size.toLong(), result.total)
        assertEquals(mp4.bytes.size.toLong(), part.length())
    }

    @Test
    fun `sunucu range'i yok sayarsa bastan yazar`() {
        val http = FakeRangeHttp(mp4.bytes, honorRange = false)
        val part = File(dir, "v.part").apply { writeBytes(ByteArray(1000) { 9 }) }

        val result = downloader(http).download(request(), part)

        assertTrue(result is TrackDownload.Done)
        assertArrayEquals(mp4.bytes, part.readBytes())
    }

    @Test
    fun `403 alinca url tazelenir ve konum korunur`() {
        val http = FakeRangeHttp(mp4.bytes).apply { forbiddenBefore = 1 }
        val part = File(dir, "v.part")
        var refreshes = 0

        val result = downloader(http).download(
            track = request(),
            part = part,
            refreshUrl = { refreshes++; "https://fresh.example/v" },
        )

        assertTrue(result is TrackDownload.Done, "tazeleme sonrası tamamlanmalı")
        assertEquals(1, refreshes)
        assertEquals("https://fresh.example/v", http.calls.last().url)
        assertArrayEquals(mp4.bytes, part.readBytes())
    }

    @Test
    fun `403 ve tazeleme yoksa basarisiz olur`() {
        val http = FakeRangeHttp(mp4.bytes).apply { forbiddenBefore = 1 }

        val result = downloader(http).download(request(), File(dir, "v.part"), refreshUrl = null)

        assertTrue(result is TrackDownload.Stopped)
        assertEquals(DownloadFailure.HTTP_PERMANENT, (result as TrackDownload.Stopped).failure)
        assertTrue(result.detail.contains("403"))
    }

    @Test
    fun `baglanti koparsa part korunur ve network hatasi bildirilir`() {
        val http = FakeRangeHttp(mp4.bytes).apply { dropBefore = 3 }
        val part = File(dir, "v.part")

        val result = downloader(http).download(request(), part)

        assertTrue(result is TrackDownload.Stopped)
        assertEquals(DownloadFailure.NETWORK, (result as TrackDownload.Stopped).failure)
        assertTrue(part.length() > 0, "kopmadan önce yazılanlar diskte kalmalı")
        assertTrue(part.length() < mp4.bytes.size, "dosya yarım")
    }

    @Test
    fun `iptal edilirse kalan bayt kadar ilerleme raporlanir ve part korunur`() {
        val http = FakeRangeHttp(mp4.bytes)
        val part = File(dir, "v.part")
        var calls = 0
        http.onCall = { calls++ }

        val result = downloader(http).download(
            track = request(),
            part = part,
            shouldContinue = { calls < 2 },
        )

        assertTrue(result is TrackDownload.Stopped)
        assertEquals(DownloadFailure.CANCELLED, (result as TrackDownload.Stopped).failure)
        assertTrue(part.length() > 0)
        assertTrue(part.length() < mp4.bytes.size)
    }

    @Test
    fun `bos alan yoksa tek bayt indirilmez`() {
        val http = FakeRangeHttp(mp4.bytes)

        val result = downloader(http, free = 0L).download(request(), File(dir, "v.part"))

        assertTrue(result is TrackDownload.Stopped)
        assertEquals(DownloadFailure.NO_SPACE, (result as TrackDownload.Stopped).failure)
        assertEquals(0, http.calls.size)
    }

    @Test
    fun `webm izi kabul edilir`() {
        // ADR-0010: webm (VP9/Opus) de geçerli bir iz. Cihazda ölçüldü: mux kaldırıldıktan
        // sonra bile indirici `ftyp` aradığı için gerçek bir webm indirmesi reddediliyordu.
        // EBML başlığı yeterli, `sidx` aranmaz (webm'de yok).
        val payload = ByteArray(6 * 1024) { (it % 251).toByte() }.also {
            it[0] = 0x1A
            it[1] = 0x45
            it[2] = 0xDF.toByte()
            it[3] = 0xA3.toByte()
        }
        val http = FakeRangeHttp(payload)
        val track = RangeDownloader.TrackRequest(
            url = "https://media.example/v",
            initRange = dev.eytb.gate.ByteRange(0, 63),
            indexRange = dev.eytb.gate.ByteRange(64, 127),
            kind = TrackKind.VIDEO,
        )

        val result = downloader(http).download(track, File(dir, "v.part"))

        assertTrue(result is TrackDownload.Done, "webm kabul edilmeliydi: $result")
        assertEquals(payload.size.toLong(), File(dir, "v.part").length())
    }

    @Test
    fun `taninmayan konteyner son ad almaz`() {
        val html = "<!DOCTYPE html><html><body>403 Forbidden</body></html>".toByteArray()
        val http = FakeRangeHttp(html)
        val track = RangeDownloader.TrackRequest(
            url = "https://media.example/v",
            initRange = dev.eytb.gate.ByteRange(0, 20),
            indexRange = dev.eytb.gate.ByteRange(21, 30),
            kind = TrackKind.VIDEO,
        )

        val result = downloader(http).download(track, File(dir, "v.part"))

        assertTrue(result is TrackDownload.Stopped)
        assertEquals(DownloadFailure.CONTAINER, (result as TrackDownload.Stopped).failure)
        assertTrue(result.detail.contains("ftyp"), result.detail)
    }

    @Test
    fun `kisa yanit basarisizlik degil devam eder`() {
        // Sahte sunucu aralığı 3000 baytta kırpıyor: indirici sıradaki istekle sürdürmeli.
        val truncated = ByteArray(mp4.bytes.size).also { mp4.bytes.copyInto(it) }
        val http = object : RangeHttp {
            val calls = mutableListOf<dev.eytb.gate.ByteRange>()
            override fun get(url: String, range: dev.eytb.gate.ByteRange): RangeHttpResponse {
                calls += range
                val end = minOf(range.endInclusive, range.start + 2999, mp4.bytes.size - 1L)
                val slice = truncated.copyOfRange(range.start.toInt(), end.toInt() + 1)
                return RangeHttpResponse(
                    status = 206,
                    contentRange = ContentRange(range.start, end, mp4.bytes.size.toLong()),
                    contentLength = slice.size.toLong(),
                    body = java.io.ByteArrayInputStream(slice),
                )
            }
        }
        val part = File(dir, "v.part")

        val result = downloader(http).download(request(), part)

        assertTrue(result is TrackDownload.Done)
        assertArrayEquals(mp4.bytes, part.readBytes())
        assertTrue(http.calls.size > 3, "kırpılan yanıtlar istek sayısını artırır")
    }

    @Test
    fun `sunucu baska ofset dondururse bir kez bastan dener sonra vazgecer`() {
        // yt-dlp davranışı (`http.py:141-153`): `Content-Range` istenen aralıkla
        // uyuşmuyorsa devam ettirme mümkün değil → dosya silinir ve **bir kez** baştan
        // indirilir; ikinci uyuşmazlık artık gerçek bir hatadır. Tek bir sunucu tuhaflığı
        // indirmeyi kalıcı olarak öldürmemeli.
        val http = object : RangeHttp {
            val calls = mutableListOf<dev.eytb.gate.ByteRange>()
            override fun get(url: String, range: dev.eytb.gate.ByteRange): RangeHttpResponse {
                calls += range
                val slice = mp4.bytes.copyOfRange(0, 10)
                return RangeHttpResponse(
                    status = 206,
                    contentRange = ContentRange(0, 9, mp4.bytes.size.toLong()),
                    contentLength = 10,
                    body = java.io.ByteArrayInputStream(slice),
                )
            }
        }
        val part = File(dir, "v.part").apply { writeBytes(ByteArray(16)) }

        val result = downloader(http).download(request(), part)

        assertTrue(result is TrackDownload.Stopped)
        assertEquals(DownloadFailure.HTTP_PERMANENT, (result as TrackDownload.Stopped).failure)
        // İlk istek kaldığı yerden (16), ikincisi sıfırdan: yeniden başlatma görüldü.
        assertEquals(16L, http.calls.first().start)
        assertEquals(0L, http.calls[1].start)
    }

    @Test
    fun `sunucu bir kez yanlis ofset donerse bastan indirip tamamlar`() {
        // Aynı yolun mutlu sonu: ikinci istek doğru ofsetten gelirse indirme biter.
        val http = object : RangeHttp {
            var calls = 0
            override fun get(url: String, range: dev.eytb.gate.ByteRange): RangeHttpResponse {
                calls++
                val wrong = calls == 1
                val start = if (wrong) 0L else range.start
                val end = if (wrong) 9L else minOf(range.endInclusive, mp4.bytes.size - 1L)
                val slice = mp4.bytes.copyOfRange(start.toInt(), end.toInt() + 1)
                return RangeHttpResponse(
                    status = 206,
                    contentRange = ContentRange(start, end, mp4.bytes.size.toLong()),
                    contentLength = slice.size.toLong(),
                    body = java.io.ByteArrayInputStream(slice),
                )
            }
        }
        val part = File(dir, "v.part").apply { writeBytes(ByteArray(16)) }

        val result = downloader(http).download(request(), part)

        assertTrue(result is TrackDownload.Done)
        assertArrayEquals(mp4.bytes, part.readBytes())
    }

    @Test
    fun `5xx gecici sayilir part korunur`() {
        val http = object : RangeHttp {
            override fun get(url: String, range: dev.eytb.gate.ByteRange): RangeHttpResponse =
                RangeHttpResponse(503, null, 0, java.io.ByteArrayInputStream(ByteArray(0)))
        }
        val part = File(dir, "v.part").apply { writeBytes(ByteArray(64)) }

        val result = downloader(http).download(request(), part)

        assertEquals(DownloadFailure.HTTP_TRANSIENT, (result as TrackDownload.Stopped).failure)
        assertTrue(result.failure.keepsPartial, "5xx geçici: yarım dosya sürdürülebilir")
        assertEquals(64L, part.length())
    }

    @Test
    fun `429 hiz siniri gecici sayilir`() {
        val http = object : RangeHttp {
            override fun get(url: String, range: dev.eytb.gate.ByteRange): RangeHttpResponse =
                RangeHttpResponse(429, null, 0, java.io.ByteArrayInputStream(ByteArray(0)))
        }

        val result = downloader(http).download(request(), File(dir, "v.part"))

        assertEquals(DownloadFailure.HTTP_TRANSIENT, (result as TrackDownload.Stopped).failure)
    }

    @Test
    fun `404 kalici sayilir part korunmaz`() {
        val http = object : RangeHttp {
            override fun get(url: String, range: dev.eytb.gate.ByteRange): RangeHttpResponse =
                RangeHttpResponse(404, null, 0, java.io.ByteArrayInputStream(ByteArray(0)))
        }

        val result = downloader(http).download(request(), File(dir, "v.part"))

        assertEquals(DownloadFailure.HTTP_PERMANENT, (result as TrackDownload.Stopped).failure)
        assertFalse(result.failure.keepsPartial)
    }

    @Test
    fun `sikistirilmis govde reddedilir`() {
        // `Accept-Encoding: identity` istendiği hâlde gzip gelirse offsetler kaymış demektir.
        val http = object : RangeHttp {
            override fun get(url: String, range: dev.eytb.gate.ByteRange): RangeHttpResponse =
                RangeHttpResponse(
                    status = 206,
                    contentRange = ContentRange(range.start, range.endInclusive, mp4.bytes.size.toLong()),
                    contentLength = 8,
                    body = java.io.ByteArrayInputStream(ByteArray(8)),
                    contentEncoding = "gzip",
                )
        }

        val result = downloader(http).download(request(), File(dir, "v.part"))

        assertEquals(DownloadFailure.HTTP_PERMANENT, (result as TrackDownload.Stopped).failure)
        assertTrue(result.detail.contains("gzip"))
    }

    @Test
    fun `416 sonrasi yuz bayt toleransi tamamlanmis sayilir`() {
        // yt-dlp (`http.py:158-190`): YouTube dosya sonunu birkaç bayt değiştirebiliyor.
        // Disktekinden 50 bayt kısa bir kaynak "zaten indirilmiş" sayılmalı ve fazla baytlar
        // kırpılmalı — yeniden indirme değil.
        val http = FakeRangeHttp(mp4.bytes)
        val part = File(dir, "v.part").apply { writeBytes(mp4.bytes + ByteArray(50)) }

        val result = downloader(http).download(request(), part)

        assertTrue(result is TrackDownload.Done)
        assertEquals(mp4.bytes.size.toLong(), part.length(), "fazla baytlar kırpılmalı")
        assertArrayEquals(mp4.bytes, part.readBytes())
    }
}
