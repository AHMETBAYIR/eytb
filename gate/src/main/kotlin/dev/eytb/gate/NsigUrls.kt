package dev.eytb.gate

/**
 * `n` (nsig) parametresi metin işlemleri — saf, Android'siz; hem `:data-extractor` (yedek akışı
 * hazırlarken) hem `:playback` (HLS playlist/parça adreslerini okurken) buraya bakar.
 *
 * YouTube akış adreslerinde `n` iki biçimde görülür (ölçüldü 2026-12-15):
 * - **Sorgu**: `…/videoplayback?…&n=<değer>&…` (progresif formatlar, itag 18).
 * - **Yol**: `…/hls_variant/…/n/<değer>/…`, `…/hls_playlist/…/n/<değer>/…`,
 *   `…/videoplayback/id/…/n/<değer>/itag/…` (HLS manifestleri ve parçaları).
 *
 * Değer çözülmüş haliyle değiştirilmezse googlevideo **HTTP 403** döner (ölçüldü: ham 403,
 * çözülmüş 206; silmek de 403). Çözüm `:data-extractor/YoutubeNsigSolver`'da; burada yalnız
 * metin eşlemesi yapılır.
 */
object NsigUrls {
    private val N_PATH = Regex("""/n/([^/]+)/""")
    private val N_MARKERS = listOf("/n/", "n=")

    /** Adreste geçen tüm `n` değerleri (sorgu ve yol biçimi); tekrarlar korunur. */
    fun values(url: String): List<String> {
        val out = ArrayList<String>()
        val q = url.indexOf('?')
        if (q >= 0) {
            url.substring(q + 1).substringBefore('#').split('&').forEach { part ->
                if (part.startsWith("n=")) out += part.substring(2)
            }
        }
        val path = if (q >= 0) url.substring(0, q) else url
        N_PATH.findAll(path).forEach { out += it.groupValues[1] }
        return out.filter { it.isNotBlank() }
    }

    /** Adresteki bilinen `n` değerlerini [nsig] eşlemesiyle değiştirir; bilinmeyen dokunulmaz. */
    fun rewrite(url: String, nsig: Map<String, String>): String {
        if (nsig.isEmpty()) return url
        val q = url.indexOf('?')
        val base = if (q >= 0) url.substring(0, q) else url
        val fixedBase = N_PATH.replace(base) { m ->
            val solved = nsig[m.groupValues[1]]
            if (solved != null) "/n/$solved/" else m.value
        }
        if (q < 0) return fixedBase
        val query = url.substring(q + 1).split('&').joinToString("&") { part ->
            if (part.startsWith("n=")) {
                val solved = nsig[part.substring(2)]
                if (solved != null) "n=$solved" else part
            } else {
                part
            }
        }
        return "$fixedBase?$query"
    }

    /** Playlist metnindeki (her satır bir adres) bilinen `n` değerlerini değiştirir. */
    fun rewritePlaylist(text: String, nsig: Map<String, String>): String {
        if (nsig.isEmpty() || N_MARKERS.none { text.contains(it) }) return text
        return text.split('\n').joinToString("\n") { rawLine ->
            val cr = rawLine.endsWith("\r")
            val line = if (cr) rawLine.dropLast(1) else rawLine
            val out = if (line.isBlank() || line.startsWith("#")) line else rewrite(line, nsig)
            if (cr) "$out\r" else out
        }
    }

    /**
     * Bu yanıt bir HLS playlist metni mi? İçerik türü `mpegurl` ise ya da adres
     * `hls_playlist`/`hls_variant`/`.m3u8` içeriyorsa evet. Parça (segment) yanıtları hayırdır
     * — onlar akış olarak geçirilir, belleğe alınmaz.
     */
    fun isPlaylist(url: String, contentType: String?): Boolean {
        if (contentType != null && contentType.contains("mpegurl", ignoreCase = true)) return true
        val path = url.substringBefore('?')
        return path.contains("hls_playlist") || path.contains("hls_variant") ||
            path.contains("hls_master") || path.endsWith(".m3u8")
    }

    /**
     * **Master playlist'i yükseklik tavanına göre süzer** (ADR-0026, otomatik ABR):
     * `#EXT-X-STREAM-INF` satırı `RESOLUTION=WxH` taşıyıp `H > maxHeight` ise o satır ve
     * ardından gelen URI satırı atılır. `RESOLUTION` yoksa satır korunur; çözünürlük tavanı
     * bilinmeden elemek yanlış olurdu. Tavan ≤ 0 ise metin aynen döner.
     */
    fun filterMasterByHeight(text: String, maxHeight: Int): String {
        if (maxHeight <= 0) return text
        val out = StringBuilder()
        var skipNextUri = false
        for (line in text.split('\n')) {
            if (line.startsWith("#")) {
                if (line.startsWith("#EXT-X-STREAM-INF")) {
                    val h = RESOLUTION.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    val keep = h == null || h <= maxHeight
                    skipNextUri = !keep
                    if (keep) out.append(line).append('\n')
                } else {
                    skipNextUri = false
                    out.append(line).append('\n')
                }
            } else {
                if (!skipNextUri) out.append(line).append('\n')
                skipNextUri = false
            }
        }
        return out.toString().removeSuffix("\n")
    }

    private val RESOLUTION = Regex("""RESOLUTION=\d+x(\d+)""")

}
