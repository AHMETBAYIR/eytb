package dev.eytb.playback

import dev.eytb.gate.SabrStreams

/**
 * **SABR bayt önbelleği** (2026-12-17) — akıcı devir için hedef SABR akışının aktif oynatıcı
 * hedefe geçmeden önce sessiz ikinci oynatıcıyla indirilen baytları. Ortak HTTP
 * `SimpleCache` SABR'ın UMP POST akışını göremez; bu yüzden baytlar süreç içi sınırlı
 * tamponda (LRU, toplam 32 MB) tutulur.
 *
 * Anahtar `(streams.url, itag)` çiftidir: aynı çözümlemeden gelen aktif ve sessiz oynatıcı
 * aynı [SabrStreams] URL'ini kullanır. Baytlar mutlak akış ofsetiyle saklanır; `open(0)`
 * ile okunan başlatma baytları ve `open(<canlı konum>)` ile okunan parça ayrı aralıklarda
 * durabilir. Okuma sırasında eksik aralık görülürse `SabrDataSource` ağ okuyucusuna düşer
 * (aralığı kendisi doldurur); önbellek asla yanlış bayt döndürmez.
 */
internal object SabrByteCache {

    private const val MAX_ENTRIES = 3
    private const val MAX_BYTES_PER_ENTRY = 24L * 1024 * 1024

    private data class Key(val url: String, val itag: Int)

    private class Chunk(
        val offset: Long,
        var data: ByteArray,
        var size: Int,
    )

    private class Entry {
        val chunks = ArrayList<Chunk>()
        var bytes: Long = 0L
    }

    private val entries = object : LinkedHashMap<Key, Entry>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Entry>?): Boolean =
            size > MAX_ENTRIES
    }

    private fun key(streams: SabrStreams, itag: Int): Key = Key(streams.url, itag)

    /** Baytları [offset] konumuna yazar; sıralı yazımda mevcut parçaya ekler. */
    internal fun write(streams: SabrStreams, itag: Int, offset: Long, buffer: ByteArray, bufferOffset: Int, length: Int) {
        if (length <= 0) return
        write(key(streams, itag), offset, buffer, bufferOffset, length)
    }

    private fun write(key: Key, offset: Long, buffer: ByteArray, bufferOffset: Int, length: Int) {
        synchronized(entries) {
            val entry = entries.getOrPut(key) { Entry() }
            val last = entry.chunks.lastOrNull()
            if (last != null && last.offset + last.size == offset) {
                val needed = last.size + length
                if (needed > last.data.size) {
                    var cap = maxOf(last.data.size * 2, needed, 4096)
                    cap = minOf(cap, MAX_BYTES_PER_ENTRY.toInt().coerceAtLeast(needed))
                    val grown = last.data.copyOf(cap)
                    last.data = grown
                }
                System.arraycopy(buffer, bufferOffset, last.data, last.size, length)
                last.size = needed
            } else {
                val copy = buffer.copyOfRange(bufferOffset, bufferOffset + length)
                entry.chunks.add(Chunk(offset, copy, length))
            }
            entry.bytes += length
            trim(entry)
        }
    }

    private fun trim(entry: Entry) {
        while (entry.bytes > MAX_BYTES_PER_ENTRY && entry.chunks.size > 1) {
            val removed = entry.chunks.removeAt(0)
            entry.bytes -= removed.size
        }
        if (entry.bytes > MAX_BYTES_PER_ENTRY && entry.chunks.size == 1) {
            // Tek parça tavanı aştıysa baştaki baytları at: ofseti ilerlet.
            val only = entry.chunks[0]
            val excess = (entry.bytes - MAX_BYTES_PER_ENTRY).toInt().coerceAtLeast(0)
            if (excess > 0 && excess < only.size) {
                val kept = only.data.copyOfRange(excess, only.size)
                entry.chunks[0] = Chunk(only.offset + excess, kept, only.size - excess)
                entry.bytes = kept.size.toLong()
            } else if (excess >= only.size) {
                entry.chunks.clear()
                entry.bytes = 0L
            }
        }
    }

    /**
     * [offset] konumundan başlayarak en fazla [length] bayt okur; önbellekte bu konumda
     * veri yoksa `0` döner (çağıran ağ okuyucusuna düşer). Kısmi kapsama varsa yalnız
     * kapsanan baytları döndürür.
     */
    internal fun read(streams: SabrStreams, itag: Int, offset: Long, buffer: ByteArray, bufferOffset: Int, length: Int): Int {
        if (length <= 0) return 0
        synchronized(entries) {
            val entry = entries[key(streams, itag)] ?: return 0
            for (chunk in entry.chunks) {
                val start = chunk.offset
                val end = start + chunk.size
                if (offset in start until end) {
                    val within = (offset - start).toInt()
                    val count = minOf(length, chunk.size - within)
                    System.arraycopy(chunk.data, within, buffer, bufferOffset, count)
                    return count
                }
            }
            return 0
        }
    }

    /** Belirli bir konumda önbellek var mı (teşhis/test). */
    internal fun has(streams: SabrStreams, itag: Int, offset: Long): Boolean {
        synchronized(entries) {
            val entry = entries[key(streams, itag)] ?: return false
            return entry.chunks.any { c -> offset in c.offset until (c.offset + c.size) }
        }
    }

    internal fun clear() {
        synchronized(entries) { entries.clear() }
    }

    internal fun cachedBytes(streams: SabrStreams, itag: Int): Long {
        synchronized(entries) { return entries[key(streams, itag)]?.bytes ?: 0L }
    }
}
