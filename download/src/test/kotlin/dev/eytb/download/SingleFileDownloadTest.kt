package dev.eytb.download

import dev.eytb.gate.ByteRange
import java.io.File
import java.nio.file.Files
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Tek dosyalık (muxed) indirici — ADR-0028. `FakeRangeHttp` ile JVM'de. */
class SingleFileDownloadTest {

    private val payload = ByteArray(200_000) { (it % 251).toByte() }

    private fun tempDir(): File = Files.createTempDirectory("single-dl").toFile()

    @Test
    fun `tam dosya iner ve Done doner`() {
        val part = File(tempDir(), "v.mp4.s.part")
        val http = FakeRangeHttp(payload)
        var progressCalls = 0
        val result =
            SingleFileDownloader(http, { Long.MAX_VALUE }).download(
                url = "https://x/videoplayback?itag=18",
                part = part,
                shouldContinue = { true },
                onProgress = { _, _ -> progressCalls += 1 },
            )
        assertTrue(result is TrackDownload.Done, "sonuç: $result")
        assertEquals(200_000L, (result as TrackDownload.Done).bytes)
        assertArrayEquals(payload, part.readBytes())
        assertTrue(progressCalls > 0)
    }

    @Test
    fun `probe 0-0 araligiyla toplam boyutu ogrenir`() {
        val http = FakeRangeHttp(payload)
        val probe = SingleFileDownloader(http, { Long.MAX_VALUE }).probe("https://x/p")
        assertEquals(TrackProbe.Known(payload.size.toLong()), probe)
        assertEquals(ByteRange(0, 0), http.calls.single().range)
    }

    @Test
    fun `403 sonrasi refreshUrl ile yeni adres denenir`() {
        val part = File(tempDir(), "v.mp4.s.part")
        val http = FakeRangeHttp(payload).apply { forbiddenBefore = 1 }
        val result =
            SingleFileDownloader(http, { Long.MAX_VALUE }).download(
                url = "https://old",
                part = part,
                shouldContinue = { true },
                onProgress = { _, _ -> },
                refreshUrl = { "https://fresh" },
            )
        assertTrue(result is TrackDownload.Done, "sonuç: $result")
        assertEquals("https://fresh", http.calls.last().url)
        assertArrayEquals(payload, part.readBytes())
    }

    @Test
    fun `iptal Stopped CANCELLED doner ve part korunur`() {
        val part = File(tempDir(), "v.mp4.s.part")
        part.writeBytes(payload.copyOfRange(0, 1000))
        val http = FakeRangeHttp(payload)
        val result =
            SingleFileDownloader(http, { Long.MAX_VALUE }).download(
                url = "https://x/p",
                part = part,
                shouldContinue = { false },
                onProgress = { _, _ -> },
            )
        assertTrue(result is TrackDownload.Stopped, "sonuç: $result")
        assertEquals(DownloadFailure.CANCELLED, (result as TrackDownload.Stopped).failure)
        assertTrue(part.isFile, "iptalde .part korunur")
    }
}
