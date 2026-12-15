package dev.eytb.download

import dev.eytb.gate.ByteRange
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * `.part`'ın **kaynağıyla** uyuşması: diskteki kalıntı başka bir seçenek/itagtan geldiyse
 * (kalite değişimi) sürdürülemez — sıfırdan iner. Ve indirme bittiyse "yer yok" denmez.
 */
class RangeDownloaderResetTest {

    @TempDir
    lateinit var dir: File

    private fun track(url: String = "https://media.example/v") = RangeDownloader.TrackRequest(
        url = url,
        initRange = ByteRange(0, 63),
        indexRange = ByteRange(64, 127),
        kind = TrackKind.VIDEO,
    )

    /** WebM: başlık kimliği yeterli (`verifyContainer`), içerik fark edilmez. */
    private fun payload(size: Int): ByteArray = ByteArray(size) { (it % 251).toByte() }.also {
        it[0] = 0x1A
        it[1] = 0x45
        it[2] = 0xDF.toByte()
        it[3] = 0xA3.toByte()
    }

    @Test
    fun `part yeni izden uzunsa sifirlanir ve tam 10 KB iner`() {
        val tenKb = payload(10 * 1024)
        val http = FakeRangeHttp(tenKb)
        // 20 KB'lık eski kalıntı: başka bir seçenek/itag (kalite değişimi).
        val part = File(dir, "v.part").apply { writeBytes(payload(20 * 1024)) }

        val result = RangeDownloader(http, chunkBytes = 8 * 1024).download(track(), part)

        assertTrue(result is TrackDownload.Done, "yeniden başlatılmalı: $result")
        assertEquals(10L * 1024, part.length(), "eski kalıntı gibi işlenmemeli")
        assertArrayEquals(tenKb, part.readBytes(), "eski baytlar yeniden kullanılmamalı")
        assertEquals(0L, http.calls[1].range.start, "416 sonrası sıfırdan")
    }

    @Test
    fun `son parcadan sonra bos alan dusmusse tamamlanmis indirme yer yok demez`() {
        val payload = payload(40 * 1024)
        val http = FakeRangeHttp(payload)
        val part = File(dir, "v.part")
        // 69 KB ile başlıyor; her yazılan bayt boş alandan düşüyor. İndirme bitince
        // 29 KB kalır — rezerv 30 KB. Son parça başlamadan **önce** yer vardı.
        val result = RangeDownloader(
            http = http,
            chunkBytes = 8 * 1024,
            freeBytes = { 69 * 1024 - part.length() },
            reserveBytes = 30 * 1024L,
        ).download(track(), part)

        assertTrue(result is TrackDownload.Done, "baytlar tamamsa yer yok denmez: $result")
        assertArrayEquals(payload, part.readBytes())
    }

    @Test
    fun `ag hatasinin metni imzali adres tasimaz`() {
        val signed = "https://rr3---sn-xyz.googlevideo.com/videoplayback?c=WEB&sig=SECRET&expire=1"

        val onGet = RangeHttp { _, _ -> throw IOException("403 for $signed") }
        val onRead = RangeHttp { _, _ ->
            val body = object : InputStream() {
                override fun read(): Int = throw IOException("read failed: $signed")
            }
            RangeHttpResponse(206, ContentRange(0, 99, 100), 100, body)
        }

        for (http in listOf(onGet, onRead)) {
            val result = RangeDownloader(http).download(track(), File(dir, "v.part"))
            assertTrue(result is TrackDownload.Stopped, "$result")
            val detail = (result as TrackDownload.Stopped).detail
            assertFalse(detail.contains("SECRET"), "imza sızıyor: $detail")
            assertFalse(detail.contains("googlevideo"), "host sızıyor: $detail")
            assertFalse(detail.contains("http"), "adres sızıyor: $detail")
        }
    }
}
