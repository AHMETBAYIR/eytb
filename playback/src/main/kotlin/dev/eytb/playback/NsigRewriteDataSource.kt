package dev.eytb.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import dev.eytb.gate.NsigUrls
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * **HLS yedeğinin `n` (nsig) sarmalayıcısı** — okuma sırasında adresleri/metinleri çözülmüş
 * değerlerle değiştirir.
 *
 * Neden gerekli: yedek yolun (`web_embedded`) akış adresleri `n` parametresi taşır ve ham
 * değerle googlevideo **403** döner (bkz. `gate/NsigUrls.kt`). Çözüm hazırlamada yapılır
 * (`:data-extractor/YoutubeNsigSolver`, WebView/V8) ve `VideoStreams.hlsNsig` eşlemesiyle
 * buraya gelir. Ancak varyant playlist'inin **içindeki segment URL'leri** de ham `n` taşır;
 * Media3 playlist metnini kendisi indirdiği için değiştirme okuma anında yapılmalıdır:
 * - playlist yanıtı (içerik türü `mpegurl` ya da adres `hls_playlist`/`hls_variant`/`.m3u8`)
 *   baştan sona okunur, [NsigUrls.rewritePlaylist] ile yeniden yazılır ve bellekte sunulur;
 * - parça (segment) yanıtları **belleğe alınmaz**; yalnız istek adresindeki bilinen `n`
 *   değiştirilir ve akış doğrudan geçirilir (büyük dosyalar RAM'de biriktirilmez).
 * - Hazırlıkta `completeNsig` için indirilen varyant playlist metni
 *   (`prefetchedPlaylists`) varsa aynı dönüşümlerle buradan sunulur, upstream hiç açılmaz;
 *   girdi **bir kez** tüketilir (sonraki açılış normal ağ yoluna düşer).
 *
 * Eşleme boşsa hiçbir değişiklik yapılmaz (davranış birebir `upstream`).
 */
@UnstableApi
internal class NsigRewriteDataSource(
    private val upstream: DataSource,
    private val nsig: Map<String, String>,
    /** Otomatik (ABR) HLS tavanı: master playlist bu yükseklikten yüksek varyantlardan süzülür. */
    private val maxHeight: Int? = null,
    /** Prefetch edilmiş playlist metinleri (anahtar nihai adres); `Factory` içinde paylaşılır. */
    private val prefetchedPlaylists: MutableMap<String, String> = ConcurrentHashMap(),
) : DataSource {

    private var playlistBytes: ByteArray? = null
    private var playlistPos = 0
    private var openedUri: Uri? = null
    private var upstreamOpened = false

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val original = dataSpec.uri.toString()
        val rewritten = NsigUrls.rewrite(original, nsig)
        val routed = routeOpen(original) { target ->
            val spec = if (target != original) dataSpec.withUri(Uri.parse(target)) else dataSpec
            val length = upstream.open(spec)
            upstreamOpened = true
            openedUri = upstream.uri ?: spec.uri
            val contentType = upstream.responseHeaders?.entries
                ?.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                ?.value?.firstOrNull()
            if ((nsig.isNotEmpty() || maxHeight != null) &&
                NsigUrls.isPlaylist(spec.uri.toString(), contentType)
            ) {
                val text = String(readFully(), Charsets.UTF_8)
                val bytes = processPlaylist(text)
                playlistBytes = bytes
                playlistPos = 0
                bytes.size.toLong()
            } else {
                length
            }
        }
        if (routed.prefetched) {
            openedUri = Uri.parse(rewritten)
        }
        return routed.length
    }

    /**
     * Prefetch girdisini (varsa) tüketip playlist baytlarını hazırlar; yoksa [openUpstream]
     * çağrılır. URI tiplerine dokunmadığı için JVM testlerinde doğrudan çağrılabilir.
     */
    internal fun routeOpen(original: String, openUpstream: (String) -> Long): Routed {
        val rewritten = NsigUrls.rewrite(original, nsig)
        val prefetched = takePrefetched(original, rewritten)
        if (prefetched != null) {
            val bytes = processPlaylist(prefetched)
            playlistBytes = bytes
            playlistPos = 0
            return Routed(length = bytes.size.toLong(), prefetched = true)
        }
        return Routed(length = openUpstream(rewritten), prefetched = false)
    }

    internal data class Routed(val length: Long, val prefetched: Boolean)

    /** Anahtar nihai (rewrite edilmiş) ya da istenen adres olabilir; girdi bir kez tüketilir. */
    private fun takePrefetched(original: String, rewritten: String): String? {
        prefetchedPlaylists.remove(rewritten)?.let { return it }
        if (original != rewritten) return prefetchedPlaylists.remove(original)
        return null
    }

    /** Ağ playlist yanıtıyla birebir aynı dönüşüm: önce yükseklik süzme, sonra n rewrite. */
    private fun processPlaylist(text: String): ByteArray {
        val filtered = maxHeight?.let { NsigUrls.filterMasterByHeight(text, it) } ?: text
        val rewrittenText = NsigUrls.rewritePlaylist(filtered, nsig)
        return rewrittenText.toByteArray(Charsets.UTF_8)
    }

    /** Açık akışın tamamını okur (yalnız playlist yanıtları için çağrılır). */
    private fun readFully(): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = upstream.read(buffer, 0, buffer.size)
            if (read == C.RESULT_END_OF_INPUT || read <= 0) break
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val bytes = playlistBytes
        if (bytes != null) {
            if (playlistPos >= bytes.size) return C.RESULT_END_OF_INPUT
            val count = minOf(length, bytes.size - playlistPos)
            System.arraycopy(bytes, playlistPos, buffer, offset, count)
            playlistPos += count
            return count
        }
        return upstream.read(buffer, offset, length)
    }

    override fun getUri(): Uri? = openedUri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders ?: emptyMap()

    override fun close() {
        playlistBytes = null
        playlistPos = 0
        openedUri = null
        if (upstreamOpened) {
            upstreamOpened = false
            upstream.close()
        }
    }

    class Factory(
        private val upstream: DataSource.Factory,
        private val nsig: Map<String, String>,
        private val maxHeight: Int? = null,
        prefetchedPlaylists: Map<String, String> = emptyMap(),
    ) : DataSource.Factory {
        /** Tüm `createDataSource()` örneklerince paylaşılan, thread-safe, tek kullanımlık girdiler. */
        private val sharedPrefetched: MutableMap<String, String> =
            ConcurrentHashMap(prefetchedPlaylists)

        override fun createDataSource(): DataSource =
            NsigRewriteDataSource(upstream.createDataSource(), nsig, maxHeight, sharedPrefetched)
    }
}
