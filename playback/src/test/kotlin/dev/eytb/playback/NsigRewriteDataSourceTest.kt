package dev.eytb.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import dev.eytb.gate.NsigUrls
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** HLS varyant playlist prefetch yolu: tek kullanımlık harita, dönüşümler ve upstream düşüşü. */
@UnstableApi
class NsigRewriteDataSourceTest {

    private class CountingUpstream : DataSource {
        var opens = 0
        override fun addTransferListener(transferListener: TransferListener) = Unit
        override fun open(dataSpec: DataSpec): Long {
            opens += 1
            return C.LENGTH_UNSET.toLong()
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = C.RESULT_END_OF_INPUT
        override fun getUri(): Uri? = null
        override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()
        override fun close() = Unit
    }

    private class CountingFactory : DataSource.Factory {
        val upstreams = mutableListOf<CountingUpstream>()
        override fun createDataSource(): DataSource = CountingUpstream().also { upstreams += it }
    }

    private fun readAll(source: DataSource): String {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(1024)
        while (true) {
            val n = source.read(buffer, 0, buffer.size)
            if (n == C.RESULT_END_OF_INPUT || n <= 0) break
            out.write(buffer, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    @Test
    fun `factory prefetch haritasini paylasir - ilk acilis upstreamsiz, ikinci acilis upstreame duser`() {
        val url = "https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/300/n/SOLVED_N/x.m3u8"
        val body = "#EXTM3U\n#EXTINF:5.0,\nhttps://rr7---sn.googlevideo.com/videoplayback/id/x/n/RAW_SEG/itag/300/a"
        val upstream = CountingFactory()
        val factory = NsigRewriteDataSource.Factory(
            upstream,
            mapOf("RAW_SEG" to "SOLVED_SEG"),
            prefetchedPlaylists = mapOf(url to body),
        )
        val first = factory.createDataSource() as NsigRewriteDataSource
        val second = factory.createDataSource() as NsigRewriteDataSource

        var upstreamCalls = 0
        val routedFirst = first.routeOpen(url) {
            upstreamCalls += 1
            999L
        }
        assertTrue(routedFirst.prefetched)
        assertEquals(0, upstreamCalls, "prefetch varken upstream açılmamalı")
        assertTrue(upstream.upstreams.all { it.opens == 0 })

        val served = readAll(first)
        assertTrue(served.contains("/n/SOLVED_SEG/"))
        assertFalse(served.contains("RAW_SEG"))
        assertEquals(served.toByteArray(Charsets.UTF_8).size.toLong(), routedFirst.length)

        // Girdi bir kez tükendi: ikinci açılış (başka DataSource örneği, aynı factory) upstream'e düşer.
        val routedSecond = second.routeOpen(url) {
            upstreamCalls += 1
            123L
        }
        assertFalse(routedSecond.prefetched)
        assertEquals(123L, routedSecond.length)
        assertEquals(1, upstreamCalls, "tükenen prefetch sonrası upstream açılmalı")
    }

    @Test
    fun `prefetch metnine maxHeight suzme ve n rewrite uygulanir`() {
        val nsig = mapOf("RAW_N" to "SOLVED_N")
        val rawUrl = "https://manifest.googlevideo.com/api/manifest/hls_variant/expire/1/n/RAW_N/x.m3u8"
        val finalUrl = NsigUrls.rewrite(rawUrl, nsig)
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=729005,RESOLUTION=640x360
            https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/93/n/RAW_N/x.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2781517,RESOLUTION=1280x720
            https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/300/n/RAW_N/x.m3u8
        """.trimIndent()
        val source = NsigRewriteDataSource(
            CountingUpstream(),
            nsig,
            maxHeight = 480,
            prefetchedPlaylists = mutableMapOf(finalUrl to master),
        )
        val routed = source.routeOpen(rawUrl) { throw AssertionError("prefetch varken upstream açılmamalı") }
        assertTrue(routed.prefetched)
        val text = readAll(source)
        assertTrue(text.contains("RESOLUTION=640x360"))
        assertFalse(text.contains("RESOLUTION=1280x720"), "maxHeight üstündeki varyant süzülmeli")
        assertFalse(text.contains("RAW_N"), "n değerleri rewrite edilmeli")
        assertTrue(text.contains("/n/SOLVED_N/"))
    }

    @Test
    fun `eslesmeyen URI upstreame gider ve prefetch girdisini tuketmez`() {
        val url = "https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/93/n/SOLVED_N/x.m3u8"
        val source = NsigRewriteDataSource(
            CountingUpstream(),
            mapOf("RAW_N" to "SOLVED_N"),
            prefetchedPlaylists = mutableMapOf(url to "#EXTM3U"),
        )
        var upstreamCalls = 0
        val other = source.routeOpen("https://example.invalid/other.m3u8") {
            upstreamCalls += 1
            7L
        }
        assertFalse(other.prefetched)
        assertEquals(7L, other.length)
        assertEquals(1, upstreamCalls)
        // Eşleşmeyen istek prefetch girdisini tüketmedi.
        val hit = source.routeOpen(url) { upstreamCalls += 1; 8L }
        assertTrue(hit.prefetched)
        assertEquals(1, upstreamCalls)
        assertEquals("#EXTM3U", readAll(source))
    }
}
