package dev.eytb.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import dev.eytb.gate.NsigUrls
import java.io.ByteArrayOutputStream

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
 *
 * Eşleme boşsa hiçbir değişiklik yapılmaz (davranış birebir `upstream`).
 */
@UnstableApi
internal class NsigRewriteDataSource(
    private val upstream: DataSource,
    private val nsig: Map<String, String>,
    /** Otomatik (ABR) HLS tavanı: master playlist bu yükseklikten yüksek varyantlardan süzülür. */
    private val maxHeight: Int? = null,
) : DataSource {

    private var playlistBytes: ByteArray? = null
    private var playlistPos = 0
    private var openedUri: Uri? = null

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val original = dataSpec.uri.toString()
        val rewritten = NsigUrls.rewrite(original, nsig)
        val spec = if (rewritten != original) dataSpec.withUri(Uri.parse(rewritten)) else dataSpec
        val length = upstream.open(spec)
        openedUri = upstream.uri ?: spec.uri
        val contentType = upstream.responseHeaders?.entries
            ?.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
            ?.value?.firstOrNull()
        if ((nsig.isNotEmpty() || maxHeight != null) && NsigUrls.isPlaylist(spec.uri.toString(), contentType)) {
            val text = String(readFully(), Charsets.UTF_8)
            val filtered = maxHeight?.let { NsigUrls.filterMasterByHeight(text, it) } ?: text
            val rewrittenText = NsigUrls.rewritePlaylist(filtered, nsig)
            val bytes = rewrittenText.toByteArray(Charsets.UTF_8)
            playlistBytes = bytes
            playlistPos = 0
            return bytes.size.toLong()
        }
        return length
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
        upstream.close()
    }

    class Factory(
        private val upstream: DataSource.Factory,
        private val nsig: Map<String, String>,
        private val maxHeight: Int? = null,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            NsigRewriteDataSource(upstream.createDataSource(), nsig, maxHeight)
    }
}
