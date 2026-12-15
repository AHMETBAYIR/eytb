package dev.eytb.data

/**
 * SABR/UMP çerçevelemesi (REPORT §2; googlevideo 5.2.0 `PART` + eski 2.0.0 uyumlu).
 *
 * Parça = `varint(partType) + varint(partSize) + payload[partSize]`. Varint **LEB128
 * değildir**: ilk baytın üst bitleri uzunluğu seçer.
 * - `v < 128`: `[v]`
 * - `v < 2^14`: `[(v & 0x3f) | 0x80, v >> 6]`
 * - `v < 2^21`: `[(v & 0x1f) | 0xc0, (v >> 5) & 0xff, v >> 13]`
 * - `v < 2^28`: `[(v & 0x0f) | 0xe0, (v >> 4) & 0xff, (v >> 12) & 0xff, v >> 20]`
 * - aksi: `[0xf0] + little-endian uint32(v)` (5 bayt).
 *
 * Okuyucu ilk bayta bakar: `<128` 1, `<192` 2, `<224` 3, `<240` 4, aksi 5 bayt.
 * `MEDIA` yükü = `[headerId: 1 bayt] + ham medya baytları` (`MEDIA_END` yükü = 1 bayt
 * headerId). Protokolün kendi yükü (protobuf) [SabrProto]'da çözülür.
 */
data class UmpPart(
    val type: Int,
    val payload: ByteArray,
    /** Gövde bu parçanın ortasında bittiyse `true`; çağıran yarım medyayı işlememeli. */
    val partial: Boolean = false,
)

object SabrUmp {

    const val UNKNOWN = 0
    const val ONESIE_HEADER = 10
    const val ONESIE_DATA = 11
    const val ONESIE_ENCRYPTED_MEDIA = 12
    const val MEDIA_HEADER = 20
    const val MEDIA = 21
    const val MEDIA_END = 22
    const val CONFIG = 30
    const val LIVE_METADATA = 31
    const val HOSTNAME_CHANGE_HINT_DEPRECATED = 32
    const val LIVE_METADATA_PROMISE = 33
    const val LIVE_METADATA_PROMISE_CANCELLATION = 34
    const val NEXT_REQUEST_POLICY = 35
    const val USTREAMER_VIDEO_AND_FORMAT_METADATA = 36
    const val FORMAT_SELECTION_CONFIG = 37
    const val USTREAMER_SELECTED_MEDIA_STREAM = 38
    const val FORMAT_INITIALIZATION_METADATA = 42
    const val SABR_REDIRECT = 43
    const val SABR_ERROR = 44
    const val SABR_SEEK = 45
    const val RELOAD_PLAYER_RESPONSE = 46
    const val PLAYBACK_START_POLICY = 47
    const val ALLOWED_CACHED_FORMATS = 48
    const val START_BW_SAMPLING_HINT = 49
    const val PAUSE_BW_SAMPLING_HINT = 50
    const val SELECTABLE_FORMATS = 51
    const val REQUEST_IDENTIFIER = 52
    const val REQUEST_CANCELLATION_POLICY = 53
    const val ONESIE_PREFETCH_REJECTION = 54
    const val TIMELINE_CONTEXT = 55
    const val REQUEST_PIPELINING = 56
    const val SABR_CONTEXT_UPDATE = 57
    const val STREAM_PROTECTION_STATUS = 58
    const val SABR_CONTEXT_SENDING_POLICY = 59
    const val LAWNMOWER_POLICY = 60
    const val SABR_ACK = 61
    const val END_OF_TRACK = 62
    const val CACHE_LOAD_POLICY = 63
    const val LAWNMOWER_MESSAGING_POLICY = 64
    const val PREWARM_CONNECTION = 65
    const val PLAYBACK_DEBUG_INFO = 66
    const val SNACKBAR_MESSAGE = 67
    const val NETWORK_TIMING = 68
    const val CUEPOINT_LIST = 69
    const val STITCHED_REGIONS_OF_INTEREST = 70
    const val STITCHED_SEGMENTS_METADATA_LIST = 71
    const val PROBE_SUCCESS = 72

    /** Okunmuş UMP varint değeri + sonraki okuma konumu. */
    data class Varint(val value: Long, val nextOffset: Int)

    fun writeVarint(value: Long): ByteArray {
        require(value in 0L..0xFFFF_FFFFL) { "UMP varint 32 bit işaretsiz aralığında olmalı" }
        return when {
            value < 128L -> byteArrayOf(value.toByte())
            value < 16_384L -> byteArrayOf(
                ((value and 0x3f) or 0x80).toByte(),
                (value ushr 6).toByte(),
            )
            value < 2_097_152L -> byteArrayOf(
                ((value and 0x1f) or 0xc0).toByte(),
                ((value ushr 5) and 0xff).toByte(),
                (value ushr 13).toByte(),
            )
            value < 268_435_456L -> byteArrayOf(
                ((value and 0x0f) or 0xe0).toByte(),
                ((value ushr 4) and 0xff).toByte(),
                ((value ushr 12) and 0xff).toByte(),
                (value ushr 20).toByte(),
            )
            else -> byteArrayOf(
                0xf0.toByte(),
                (value and 0xff).toByte(),
                ((value ushr 8) and 0xff).toByte(),
                ((value ushr 16) and 0xff).toByte(),
                ((value ushr 24) and 0xff).toByte(),
            )
        }
    }

    /** [offset]'ten başlayan UMP varint'i okur; veri eksikse `null`. */
    fun readVarint(data: ByteArray, offset: Int): Varint? {
        if (offset < 0 || offset >= data.size) return null
        val b1 = data[offset].toInt() and 0xff
        return when {
            b1 < 0x80 -> Varint(b1.toLong(), offset + 1)
            b1 < 0xc0 -> {
                if (offset + 2 > data.size) return null
                val b2 = data[offset + 1].toLong() and 0xff
                Varint((b1 and 0x3f).toLong() or (b2 shl 6), offset + 2)
            }
            b1 < 0xe0 -> {
                if (offset + 3 > data.size) return null
                val b2 = data[offset + 1].toLong() and 0xff
                val b3 = data[offset + 2].toLong() and 0xff
                Varint((b1 and 0x1f).toLong() or (b2 shl 5) or (b3 shl 13), offset + 3)
            }
            b1 < 0xf0 -> {
                if (offset + 4 > data.size) return null
                val b2 = data[offset + 1].toLong() and 0xff
                val b3 = data[offset + 2].toLong() and 0xff
                val b4 = data[offset + 3].toLong() and 0xff
                Varint(
                    (b1 and 0x0f).toLong() or (b2 shl 4) or (b3 shl 12) or (b4 shl 20),
                    offset + 4,
                )
            }
            else -> {
                if (offset + 5 > data.size) return null
                val v = (data[offset + 1].toLong() and 0xff) or
                    ((data[offset + 2].toLong() and 0xff) shl 8) or
                    ((data[offset + 3].toLong() and 0xff) shl 16) or
                    ((data[offset + 4].toLong() and 0xff) shl 24)
                Varint(v, offset + 5)
            }
        }
    }

    /** Tek bir UMP parçasını çerçeveler. */
    fun encodePart(type: Int, payload: ByteArray): ByteArray {
        val header = writeVarint(type.toLong()) + writeVarint(payload.size.toLong())
        return header + payload
    }

    fun encode(parts: List<UmpPart>): ByteArray {
        var total = 0
        val chunks = ArrayList<ByteArray>(parts.size)
        for (part in parts) {
            val chunk = encodePart(part.type, part.payload)
            chunks += chunk
            total += chunk.size
        }
        val out = ByteArray(total)
        var pos = 0
        for (chunk in chunks) {
            chunk.copyInto(out, pos)
            pos += chunk.size
        }
        return out
    }

    /**
     * UMP gövdesini parçalara ayırır. Eksik/bozuk başlıkta elde edilen parçalarla durur;
     * gövde parça ortasında biterse son parça `partial = true` ile döner (asla istisna atmaz).
     */
    fun parse(data: ByteArray): List<UmpPart> {
        val parts = ArrayList<UmpPart>()
        var pos = 0
        while (pos < data.size) {
            val typeRead = readVarint(data, pos) ?: break
            val sizeRead = readVarint(data, typeRead.nextOffset) ?: break
            if (typeRead.value > Int.MAX_VALUE || sizeRead.value > Int.MAX_VALUE) break
            val type = typeRead.value.toInt()
            val size = sizeRead.value.toInt()
            val start = sizeRead.nextOffset
            val remaining = data.size - start
            if (remaining < 0) break
            if (size > remaining) {
                parts += UmpPart(type, data.copyOfRange(start, data.size), partial = true)
                break
            }
            parts += UmpPart(type, data.copyOfRange(start, start + size), partial = false)
            pos = start + size
        }
        return parts
    }

    /** `MEDIA` yükünü `(headerId, ham baytlar)` çiftine ayırır; yük boşsa `null`. */
    fun splitMedia(payload: ByteArray): Pair<Int, ByteArray>? {
        if (payload.isEmpty()) return null
        val headerId = payload[0].toInt() and 0xff
        return headerId to payload.copyOfRange(1, payload.size)
    }

    fun mediaHeaderId(payload: ByteArray): Int? =
        if (payload.isEmpty()) null else payload[0].toInt() and 0xff

    fun mediaBytes(payload: ByteArray): ByteArray =
        if (payload.size <= 1) ByteArray(0) else payload.copyOfRange(1, payload.size)

    /** `MEDIA_END` yükü tek bayt headerId taşır. */
    fun mediaEndHeaderId(payload: ByteArray): Int? = mediaHeaderId(payload)
}
