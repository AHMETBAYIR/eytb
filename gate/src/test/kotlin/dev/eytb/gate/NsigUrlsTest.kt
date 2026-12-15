package dev.eytb.gate

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * `n` (nsig) adres/metin işlemleri: YouTube adreslerinde sorgu (`&n=`) ve yol (`/n/…/`)
 * biçimleri; playlist metni yeniden yazımı; playlist tanıma.
 */
class NsigUrlsTest {

    @Test
    fun `values sorgu ve yol bicimindeki n degerlerini bulur`() {
        assertEquals(
            listOf("QSIG"),
            NsigUrls.values("https://rr7---sn.googlevideo.com/videoplayback?expire=1&itag=18&n=QSIG&sig=abc"),
        )
        assertEquals(
            listOf("PATHVAL"),
            NsigUrls.values("https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/1/n/PATHVAL/itag/300/x"),
        )
        // n yoksa boş; "mn=" / "in=" gibi parçalar sayılmaz.
        assertEquals(
            emptyList<String>(),
            NsigUrls.values("https://rr7---sn.googlevideo.com/videoplayback?expire=1&mn=abc&in=def&sig=x"),
        )
    }

    @Test
    fun `rewrite bilinen n degerlerini degistirir, bilinmeyene dokunmaz`() {
        val nsig = mapOf("RAW" to "SOLVED")
        assertEquals(
            "https://rr7---sn.googlevideo.com/videoplayback?expire=1&n=SOLVED&sig=abc",
            NsigUrls.rewrite("https://rr7---sn.googlevideo.com/videoplayback?expire=1&n=RAW&sig=abc", nsig),
        )
        assertEquals(
            "https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/1/n/SOLVED/itag/300/x",
            NsigUrls.rewrite("https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/1/n/RAW/itag/300/x", nsig),
        )
        val unknown = "https://host/videoplayback?n=OTHER&mn=RAW&x=1"
        assertEquals(unknown, NsigUrls.rewrite(unknown, nsig))
        // Boş eşleme → aynen.
        assertEquals(unknown, NsigUrls.rewrite(unknown, emptyMap()))
    }

    @Test
    fun `rewritePlaylist yalniz adres satirlarini degistirir`() {
        val text = "#EXTM3U\r\n#EXTINF:5.0,\r\nhttps://rr7---sn/videoplayback/n/RAW/itag/300/a\r\n#EXTINF:5.0,\r\nhttps://rr7---sn/videoplayback/n/RAW/itag/300/b\r\n"
        val out = NsigUrls.rewritePlaylist(text, mapOf("RAW" to "SOLVED"))
        assertTrue(out.contains("https://rr7---sn/videoplayback/n/SOLVED/itag/300/a"))
        assertTrue(out.contains("https://rr7---sn/videoplayback/n/SOLVED/itag/300/b"))
        assertFalse(out.contains("/n/RAW/"))
        assertTrue(out.contains("#EXTINF:5.0,\r\n"))
        // n yoksa dokunulmaz.
        val noN = "#EXTM3U\n#EXTINF:5.0,\nhttps://host/videoplayback?id=1\n"
        assertEquals(noN, NsigUrls.rewritePlaylist(noN, mapOf("RAW" to "SOLVED")))
    }

    @Test
    fun `isPlaylist icerik turu ve adrese bakar`() {
        assertTrue(NsigUrls.isPlaylist("https://x/y", "application/vnd.apple.mpegurl"))
        assertTrue(NsigUrls.isPlaylist("https://manifest.googlevideo.com/api/manifest/hls_playlist/x", null))
        assertTrue(NsigUrls.isPlaylist("https://manifest.googlevideo.com/api/manifest/hls_variant/x", null))
        assertTrue(NsigUrls.isPlaylist("https://host/video.m3u8?x=1", null))
        assertFalse(NsigUrls.isPlaylist("https://rr7---sn.googlevideo.com/videoplayback/id/1/itag/300", "video/mp2t"))
        assertFalse(NsigUrls.isPlaylist("https://rr7---sn.googlevideo.com/videoplayback?itag=18", null))
    }

    @Test
    fun `filterMasterByHeight tavan ustu varyant satiri ve adresini atar`() {
        val master = listOf(
            "#EXTM3U",
            "#EXT-X-STREAM-INF:BANDWIDTH=2781517,RESOLUTION=1280x720,CODECS=\"avc1.640020\"",
            "https://x/hls_playlist/itag/300/a.m3u8",
            "#EXT-X-STREAM-INF:BANDWIDTH=729005,RESOLUTION=640x360,CODECS=\"avc1.4D401E\"",
            "https://x/hls_playlist/itag/93/a.m3u8",
            "#EXT-X-STREAM-INF:BANDWIDTH=170502,RESOLUTION=256x144,CODECS=\"avc1.4D400C\"",
            "https://x/hls_playlist/itag/91/a.m3u8",
        ).joinToString("\n")
        val out = NsigUrls.filterMasterByHeight(master, 480)
        assertFalse(out.contains("itag/300"), "720p satırı ve adresi atılmalı")
        assertTrue(out.contains("itag/93"))
        assertTrue(out.contains("itag/91"))
        assertEquals(2, out.lines().count { it.startsWith("#EXT-X-STREAM-INF") })
        // Tavan ≤ 0 / çözünürlüksüz satır: korunur.
        assertEquals(master, NsigUrls.filterMasterByHeight(master, 0))
        val noRes = "#EXT-X-STREAM-INF:BANDWIDTH=1\nhttps://x/a.m3u8"
        assertEquals(noRes, NsigUrls.filterMasterByHeight(noRes, 100).trimEnd())
    }
}
