package dev.eytb.download

import dev.eytb.gate.ByteRange
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * DVR parça indiricinin hata sözleşmesi: bağlantı **her** yolda kapanır, ağ hatası geçici
 * (`NETWORK`), disk hatası `errno`'dan sınıflanır (`NO_SPACE`), iptal gövde **içinde** de
 * görülür ve yarım parça atılır.
 */
class SegmentDownloaderTest {

    @TempDir
    lateinit var dir: File

    private fun plan(count: Int = 1) = SegmentPlan(
        template = "https://media.example/seg&sq=\$Number\$",
        first = 0,
        count = count,
        estimatedBytes = 1000L * count,
    )

    @Test
    fun `403 parca yaniti kapatilir baglanti sizmaz`() {
        var closed = 0
        val http = RangeHttp { _, _ ->
            RangeHttpResponse(403, null, 0, ByteArrayInputStream(ByteArray(0)), onClose = { closed++ })
        }

        val result = SegmentDownloader(http).download(plan(), File(dir, "a.part"))

        assertTrue(result is TrackDownload.Stopped)
        assertEquals(1, closed, "yanıt kapanmalı (`inflight` temizlenir, bağlantı bırakılır)")
    }

    @Test
    fun `5xx parca yaniti kapatilir`() {
        var closed = 0
        val http = RangeHttp { _, _ ->
            RangeHttpResponse(503, null, 0, ByteArrayInputStream(ByteArray(0)), onClose = { closed++ })
        }

        val result = SegmentDownloader(http).download(plan(), File(dir, "a.part"))

        assertEquals(DownloadFailure.HTTP_TRANSIENT, (result as TrackDownload.Stopped).failure)
        assertEquals(1, closed)
    }

    @Test
    fun `parca govdesi okunurken ag koparsa gecici network hatasi`() {
        var closed = 0
        val body = object : InputStream() {
            override fun read(): Int = throw IOException("Connection reset")
        }
        val http = RangeHttp { _, _ ->
            RangeHttpResponse(206, ContentRange(0, 999, 1000), 1000, body, onClose = { closed++ })
        }

        val result = SegmentDownloader(http).download(plan(), File(dir, "a.part"))

        assertTrue(result is TrackDownload.Stopped)
        assertEquals(DownloadFailure.NETWORK, (result as TrackDownload.Stopped).failure, "ağ hatası kalıcı IO olmaz")
        assertTrue(DownloadRetryPolicy.isTransient(result.failure), "yeniden denenebilir")
        assertEquals(1, closed, "hata yolunda da yanıt kapanmalı")
    }

    @Test
    fun `parca yazarken disk dolarsa yer yok siniflanir`() {
        val payload = ByteArray(1000) { 7 }
        val http = RangeHttp { _, _ ->
            RangeHttpResponse(206, ContentRange(0, 999, 1000), 1000, ByteArrayInputStream(payload))
        }
        val diskFull = object : OutputStream() {
            override fun write(b: Int) {
                throw IOException("write failed: ENOSPC (No space left on device)")
            }
        }

        val result = SegmentDownloader(http, output = { diskFull }).download(plan(), File(dir, "a.part"))

        assertTrue(result is TrackDownload.Stopped)
        assertEquals(DownloadFailure.NO_SPACE, (result as TrackDownload.Stopped).failure)
        assertTrue(result.failure.keepsPartial)
    }

    @Test
    fun `parca indirilirken iptal edilirse yarim parca atilir`() {
        var cancelled = false
        val payload = ByteArray(1000) { 7 }
        val http = object : RangeHttp {
            override fun get(url: String, range: ByteRange): RangeHttpResponse {
                val body = object : InputStream() {
                    var reads = 0
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (reads == 0) {
                            reads++
                            cancelled = true // ilk 500 bayttan sonra iptal geldi
                            payload.copyInto(b, off, 0, 500)
                            return 500
                        }
                        if (reads == 1) {
                            reads++
                            payload.copyInto(b, off, 500, 1000)
                            return 500
                        }
                        return -1
                    }

                    override fun read(): Int = 7
                }
                return RangeHttpResponse(206, ContentRange(0, 999, 1000), 1000, body)
            }
        }
        val part = File(dir, "a.part")

        val result = SegmentDownloader(http).download(plan(2), part, shouldContinue = { !cancelled })

        assertTrue(result is TrackDownload.Stopped, "$result")
        assertEquals(DownloadFailure.CANCELLED, (result as TrackDownload.Stopped).failure)
        assertEquals(0L, part.length(), "iptal edilen parçanın baytları dosyada kalmamalı")
    }
}
