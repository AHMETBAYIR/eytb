/*
 * SABR protobuf mesajları ve istek kodlayıcısı.
 *
 * Kaynak: Flow (GPL-3.0), commit `1ee128f` — `player/sabr/proto/SabrMessages.kt` ve
 * `player/sabr/core/SabrRequestBuilder.kt` (alan haritası + istek şekli). eytb için
 * sıfırdan yazılmıştır: protobuf-javalite yok, tel kodek bu dosyada; alan numaraları
 * googlevideo 5.2.0 üretilmiş JS'iyle doğrulandı (bkz. `docs/ATTRIBUTION.md`).
 * `ClientInfo` alanları Flow'dan farklıdır: doğru numaralar 1=hl, 10=deviceMake,
 * 13=deviceModel, 16=clientName, 17=clientVersion, 18=osName, 19=osVersion.
 */
@file:Suppress("ArrayInDataClass")

package dev.eytb.data

import java.io.ByteArrayOutputStream

/** Minimal protobuf wire kodeği — yalnız bu dosyanın ihtiyacı olan varint/fixed32/length-delimited. */
object SabrProto {

    const val WIRE_VARINT = 0
    const val WIRE_FIXED64 = 1
    const val WIRE_LENGTH_DELIMITED = 2
    const val WIRE_FIXED32 = 5

    data class Field(
        val number: Int,
        val wireType: Int,
        val varint: Long = 0L,
        val bytes: ByteArray = ByteArray(0),
        val fixed32: Int = 0,
    ) {
        fun asLong(): Long = varint
        fun asInt(): Int = varint.toInt()
        fun asBool(): Boolean = varint != 0L
        fun asString(): String = String(bytes, Charsets.UTF_8)
        fun asBytes(): ByteArray = bytes
        fun asFloat(): Float = Float.fromBits(fixed32)
    }

    class Writer {
        private val out = ByteArrayOutputStream()

        fun writeVarint(value: Long) {
            var v = value
            while (v and 0x7fL.inv() != 0L) {
                out.write(((v and 0x7f) or 0x80).toInt())
                v = v ushr 7
            }
            out.write((v and 0x7f).toInt())
        }

        fun writeTag(fieldNumber: Int, wireType: Int) {
            writeVarint(((fieldNumber shl 3) or wireType).toLong())
        }

        fun writeInt32(fieldNumber: Int, value: Int) {
            writeTag(fieldNumber, WIRE_VARINT)
            writeVarint(value.toLong())
        }

        fun writeInt64(fieldNumber: Int, value: Long) {
            writeTag(fieldNumber, WIRE_VARINT)
            writeVarint(value)
        }

        fun writeUInt64(fieldNumber: Int, value: Long) {
            writeTag(fieldNumber, WIRE_VARINT)
            writeVarint(value)
        }

        fun writeBool(fieldNumber: Int, value: Boolean) {
            writeInt32(fieldNumber, if (value) 1 else 0)
        }

        fun writeFloat(fieldNumber: Int, value: Float) {
            writeTag(fieldNumber, WIRE_FIXED32)
            val bits = value.toRawBits()
            out.write(bits and 0xff)
            out.write((bits ushr 8) and 0xff)
            out.write((bits ushr 16) and 0xff)
            out.write((bits ushr 24) and 0xff)
        }

        fun writeBytes(fieldNumber: Int, bytes: ByteArray) {
            writeTag(fieldNumber, WIRE_LENGTH_DELIMITED)
            writeVarint(bytes.size.toLong())
            out.write(bytes)
        }

        fun writeString(fieldNumber: Int, value: String) {
            writeBytes(fieldNumber, value.toByteArray(Charsets.UTF_8))
        }

        fun writeMessage(fieldNumber: Int, bytes: ByteArray) {
            writeBytes(fieldNumber, bytes)
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }

    class Reader(private val data: ByteArray) {
        private var pos = 0

        fun hasNext(): Boolean = pos < data.size

        fun readField(): Field {
            val tag = readVarint()
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 7L).toInt()
            require(fieldNumber > 0) { "geçersiz protobuf alan numarası" }
            return when (wireType) {
                WIRE_VARINT -> Field(fieldNumber, wireType, varint = readVarint())
                WIRE_FIXED64 -> {
                    skip(8)
                    Field(fieldNumber, wireType)
                }
                WIRE_LENGTH_DELIMITED -> {
                    val length = readVarint()
                    require(length >= 0L && length <= Int.MAX_VALUE) { "geçersiz uzunluk" }
                    val size = length.toInt()
                    require(size <= data.size - pos) { "kesik length-delimited alan" }
                    val value = data.copyOfRange(pos, pos + size)
                    pos += size
                    Field(fieldNumber, wireType, bytes = value)
                }
                WIRE_FIXED32 -> {
                    require(pos + 4 <= data.size) { "kesik fixed32 alanı" }
                    val bits = (data[pos].toInt() and 0xff) or
                        ((data[pos + 1].toInt() and 0xff) shl 8) or
                        ((data[pos + 2].toInt() and 0xff) shl 16) or
                        ((data[pos + 3].toInt() and 0xff) shl 24)
                    pos += 4
                    Field(fieldNumber, wireType, fixed32 = bits)
                }
                else -> throw IllegalArgumentException("desteklenmeyen protobuf wire tipi: $wireType")
            }
        }

        fun readAll(): List<Field> {
            val fields = ArrayList<Field>()
            while (hasNext()) fields += readField()
            return fields
        }

        private fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                require(pos < data.size) { "kesik protobuf varint" }
                val b = data[pos++].toInt() and 0xff
                if (shift < 64) {
                    result = result or ((b and 0x7f).toLong() shl shift)
                }
                if (b and 0x80 == 0) return result
                shift += 7
                require(shift < 70) { "protobuf varint çok uzun" }
            }
        }

        private fun skip(count: Int) {
            require(count <= data.size - pos) { "kesik protobuf alanı" }
            pos += count
        }
    }

    fun fields(data: ByteArray): List<Field> = Reader(data).readAll()

    fun encode(block: Writer.() -> Unit): ByteArray {
        val writer = Writer()
        writer.block()
        return writer.toByteArray()
    }

    // ---------------------------------------------------------------- FormatId / istek

    fun encodeFormatId(format: FormatId): ByteArray = encode {
        if (format.itag != 0) writeInt32(1, format.itag)
        format.lastModified?.let { writeUInt64(2, it) }
        format.xtags?.takeIf { it.isNotEmpty() }?.let { writeString(3, it) }
    }

    fun encodeClientInfo(
        clientVersion: String,
        clientName: Int = 56,
        hl: String = "en",
        osName: String = "Android",
        osVersion: String = "",
        deviceMake: String? = null,
        deviceModel: String? = null,
    ): ByteArray = encode {
        if (hl.isNotEmpty()) writeString(1, hl)
        deviceMake?.takeIf { it.isNotEmpty() }?.let { writeString(10, it) }
        deviceModel?.takeIf { it.isNotEmpty() }?.let { writeString(13, it) }
        writeInt32(16, clientName)
        if (clientVersion.isNotEmpty()) writeString(17, clientVersion)
        if (osName.isNotEmpty()) writeString(18, osName)
        if (osVersion.isNotEmpty()) writeString(19, osVersion)
    }

    fun encodeStreamerContext(
        clientInfo: ByteArray,
        poToken: ByteArray? = null,
        playbackCookie: ByteArray? = null,
    ): ByteArray = encode {
        writeBytes(1, clientInfo)
        if (poToken != null && poToken.isNotEmpty()) writeBytes(2, poToken)
        if (playbackCookie != null && playbackCookie.isNotEmpty()) writeBytes(3, playbackCookie)
    }

    fun encodeClientAbrState(
        playerTimeMs: Long = 0L,
        stickyResolution: Int? = null,
        bandwidthEstimate: Int? = null,
        visibility: Int? = null,
        playbackRate: Float? = null,
        enabledTrackTypesBitfield: Int? = null,
    ): ByteArray = encode {
        stickyResolution?.let { writeInt32(21, it) }
        bandwidthEstimate?.let { writeInt64(23, it.toLong()) }
        writeInt64(28, playerTimeMs)
        visibility?.let { writeInt32(34, it) }
        playbackRate?.let { writeFloat(35, it) }
        enabledTrackTypesBitfield?.let { writeInt32(40, it) }
    }

    fun encodeBufferedRange(range: SabrBufferedRange): ByteArray = encode {
        writeBytes(1, encodeFormatId(range.formatId))
        if (range.startTimeMs != 0L) writeInt64(2, range.startTimeMs)
        if (range.durationMs != 0L) writeInt64(3, range.durationMs)
        if (range.startSegmentIndex != 0) writeInt32(4, range.startSegmentIndex)
        if (range.endSegmentIndex != 0) writeInt32(5, range.endSegmentIndex)
    }

    fun encodeAbrRequest(request: SabrAbrRequest): ByteArray {
        val clientInfo = encodeClientInfo(
            clientVersion = request.clientVersion,
            clientName = request.clientName,
            hl = request.hl,
            osName = request.osName,
            osVersion = request.osVersion,
            deviceMake = request.deviceMake,
            deviceModel = request.deviceModel,
        )
        val streamerContext = encodeStreamerContext(
            clientInfo = clientInfo,
            poToken = request.poToken,
            playbackCookie = request.playbackCookie,
        )
        val audioFormats = request.audioFormats
            ?: request.audioItags.map { FormatId(itag = it) }
        val videoFormats = request.videoFormats
            ?: request.videoItags.map { FormatId(itag = it) }
        val selectedFormats = request.selectedFormats
            ?: request.selectedFormatItags.map { FormatId(itag = it) }

        return encode {
            if (request.includeAbrState) {
                writeMessage(
                    1,
                    encodeClientAbrState(
                        playerTimeMs = request.playerTimeMs,
                        stickyResolution = request.stickyResolution,
                        bandwidthEstimate = request.bandwidthEstimate,
                        visibility = request.visibility,
                        playbackRate = request.playbackRate,
                        enabledTrackTypesBitfield = request.enabledTrackTypesBitfield,
                    ),
                )
            }
            selectedFormats.forEach { writeBytes(2, encodeFormatId(it)) }
            request.bufferedRanges.forEach { writeBytes(3, encodeBufferedRange(it)) }
            writeInt64(4, request.mediaStartTimeMs ?: request.playerTimeMs)
            writeBytes(5, request.ustreamerConfig)
            audioFormats.forEach { writeBytes(16, encodeFormatId(it)) }
            videoFormats.forEach { writeBytes(17, encodeFormatId(it)) }
            writeBytes(19, streamerContext)
        }
    }

    // ---------------------------------------------------------------- çözücüler

    fun decodeFormatId(data: ByteArray): FormatId {
        var itag = 0
        var lastModified: Long? = null
        var xtags: String? = null
        for (field in fields(data)) {
            when (field.number) {
                1 -> itag = field.asInt()
                2 -> lastModified = field.asLong()
                3 -> xtags = field.asString()
            }
        }
        return FormatId(itag = itag, lastModified = lastModified, xtags = xtags)
    }

    fun decodeTimeRange(data: ByteArray): TimeRange {
        var startTicks = 0L
        var durationTicks = 0L
        var timescale = 0
        for (field in fields(data)) {
            when (field.number) {
                1 -> startTicks = field.asLong()
                2 -> durationTicks = field.asLong()
                3 -> timescale = field.asInt()
            }
        }
        return TimeRange(startTicks = startTicks, durationTicks = durationTicks, timescale = timescale)
    }

    fun decodeMediaHeader(data: ByteArray): MediaHeader {
        var headerId = 0
        var videoId = ""
        var itag = 0
        var lmt = 0L
        var xtags = ""
        var segmentByteRangeStart = 0L
        var compressionType = 0
        var isInitializationSegment = false
        var segmentNum = 0
        var bitrateBps = 0L
        var startMs = 0L
        var durationMs = 0L
        var formatId: FormatId? = null
        var segmentLengthBytes = 0L
        var timeRange: TimeRange? = null
        var segmentLmt = 0L
        var offsetFromStartOfSegment = 0L
        var partialBytesToReturn = 0L
        for (field in fields(data)) {
            when (field.number) {
                1 -> headerId = field.asInt()
                2 -> videoId = field.asString()
                3 -> itag = field.asInt()
                4 -> lmt = field.asLong()
                5 -> xtags = field.asString()
                6 -> segmentByteRangeStart = field.asLong()
                7 -> compressionType = field.asInt()
                8 -> isInitializationSegment = field.asBool()
                9 -> segmentNum = field.asInt()
                10 -> bitrateBps = field.asLong()
                11 -> startMs = field.asLong()
                12 -> durationMs = field.asLong()
                13 -> formatId = decodeFormatId(field.asBytes())
                14 -> segmentLengthBytes = field.asLong()
                15 -> timeRange = decodeTimeRange(field.asBytes())
                16 -> segmentLmt = field.asLong()
                17 -> offsetFromStartOfSegment = field.asLong()
                18 -> partialBytesToReturn = field.asLong()
            }
        }
        return MediaHeader(
            headerId = headerId,
            videoId = videoId,
            itag = itag,
            lmt = lmt,
            xtags = xtags,
            segmentByteRangeStart = segmentByteRangeStart,
            compressionType = compressionType,
            isInitializationSegment = isInitializationSegment,
            segmentNum = segmentNum,
            bitrateBps = bitrateBps,
            startMs = startMs,
            durationMs = durationMs,
            formatId = formatId,
            segmentLengthBytes = segmentLengthBytes,
            timeRange = timeRange,
            segmentLmt = segmentLmt,
            offsetFromStartOfSegment = offsetFromStartOfSegment,
            partialBytesToReturn = partialBytesToReturn,
        )
    }

    fun decodeStreamProtectionStatus(data: ByteArray): StreamProtectionStatus {
        var status = 0
        var maxRetries = 0
        for (field in fields(data)) {
            when (field.number) {
                1 -> status = field.asInt()
                2 -> maxRetries = field.asInt()
            }
        }
        return StreamProtectionStatus(status = status, maxRetries = maxRetries)
    }

    fun decodeNextRequestPolicy(data: ByteArray): NextRequestPolicy {
        var targetAudioReadaheadMs = 0L
        var targetVideoReadaheadMs = 0L
        var maxTimeSinceLastRequestMs = 0L
        var backoffTimeMs = 0L
        var minAudioReadaheadMs = 0L
        var minVideoReadaheadMs = 0L
        var playbackCookie: ByteArray? = null
        var videoId = ""
        var sendInitialSabrRequest = false
        for (field in fields(data)) {
            when (field.number) {
                1 -> targetAudioReadaheadMs = field.asLong()
                2 -> targetVideoReadaheadMs = field.asLong()
                3 -> maxTimeSinceLastRequestMs = field.asLong()
                4 -> backoffTimeMs = field.asLong()
                5 -> minAudioReadaheadMs = field.asLong()
                6 -> minVideoReadaheadMs = field.asLong()
                7 -> playbackCookie = field.asBytes()
                8 -> videoId = field.asString()
                9 -> sendInitialSabrRequest = field.asBool()
            }
        }
        return NextRequestPolicy(
            targetAudioReadaheadMs = targetAudioReadaheadMs,
            targetVideoReadaheadMs = targetVideoReadaheadMs,
            maxTimeSinceLastRequestMs = maxTimeSinceLastRequestMs,
            backoffTimeMs = backoffTimeMs,
            minAudioReadaheadMs = minAudioReadaheadMs,
            minVideoReadaheadMs = minVideoReadaheadMs,
            playbackCookie = playbackCookie,
            videoId = videoId,
            sendInitialSabrRequest = sendInitialSabrRequest,
        )
    }

    fun decodeSabrRedirect(data: ByteArray): SabrRedirect {
        var url = ""
        for (field in fields(data)) {
            if (field.number == 1) url = field.asString()
        }
        return SabrRedirect(url = url)
    }

    fun decodeSabrError(data: ByteArray): SabrError {
        var type = ""
        var code = 0
        for (field in fields(data)) {
            when (field.number) {
                1 -> type = field.asString()
                2 -> code = field.asInt()
            }
        }
        return SabrError(type = type, code = code)
    }

    fun decodeFormatInitializationMetadata(data: ByteArray): FormatInitializationMetadata {
        var videoId = ""
        var formatId: FormatId? = null
        var endTimeMs = 0L
        var endSegmentNum = 0L
        var mimeType = ""
        var endTimeTicks = 0L
        var endTimeTimescale = 0L
        var clipId = ""
        var formatStream = ByteArray(0)
        for (field in fields(data)) {
            when (field.number) {
                1 -> videoId = field.asString()
                2 -> formatId = decodeFormatId(field.asBytes())
                3 -> endTimeMs = field.asLong()
                4 -> endSegmentNum = field.asLong()
                5 -> mimeType = field.asString()
                9 -> endTimeTicks = field.asLong()
                10 -> endTimeTimescale = field.asLong()
                11 -> clipId = field.asString()
                12 -> formatStream = field.asBytes()
            }
        }
        return FormatInitializationMetadata(
            videoId = videoId,
            formatId = formatId,
            endTimeMs = endTimeMs,
            endSegmentNum = endSegmentNum,
            mimeType = mimeType,
            endTimeTicks = endTimeTicks,
            endTimeTimescale = endTimeTimescale,
            clipId = clipId,
            formatStream = formatStream,
        )
    }
}

// ---------------------------------------------------------------- mesaj modelleri

data class FormatId(
    val itag: Int = 0,
    val lastModified: Long? = null,
    val xtags: String? = null,
) {
    fun encode(): ByteArray = SabrProto.encodeFormatId(this)

    companion object {
        fun decode(data: ByteArray): FormatId = SabrProto.decodeFormatId(data)
    }
}

data class SabrBufferedRange(
    val formatId: FormatId,
    val startTimeMs: Long = 0L,
    val durationMs: Long = 0L,
    val startSegmentIndex: Int = 0,
    val endSegmentIndex: Int = 0,
)

data class SabrAbrRequest(
    val ustreamerConfig: ByteArray,
    val clientVersion: String,
    val playerTimeMs: Long = 0L,
    /** `null` ise `playerTimeMs` kullanılır (REPORT §3: ikisi aynı). */
    val mediaStartTimeMs: Long? = null,
    val videoItags: List<Int> = emptyList(),
    val audioItags: List<Int> = emptyList(),
    val poToken: ByteArray? = null,
    val playbackCookie: ByteArray? = null,
    val selectedFormatItags: List<Int> = emptyList(),
    val bandwidthEstimate: Int? = null,
    val stickyResolution: Int? = null,
    val clientName: Int = 56,
    val hl: String = "en",
    val osName: String = "Android",
    val osVersion: String = "",
    val deviceMake: String? = null,
    val deviceModel: String? = null,
    val visibility: Int? = 2,
    val playbackRate: Float? = 1.0f,
    val enabledTrackTypesBitfield: Int? = 0,
    val includeAbrState: Boolean = true,
    /** Dolu ise `videoItags` yerine bu zengin FormatId listesi kodlanır (lmt/xtags için). */
    val videoFormats: List<FormatId>? = null,
    val audioFormats: List<FormatId>? = null,
    val selectedFormats: List<FormatId>? = null,
    val bufferedRanges: List<SabrBufferedRange> = emptyList(),
)

data class TimeRange(
    val startTicks: Long = 0L,
    val durationTicks: Long = 0L,
    val timescale: Int = 0,
) {
    companion object {
        fun decode(data: ByteArray): TimeRange = SabrProto.decodeTimeRange(data)
    }
}

data class MediaHeader(
    val headerId: Int = 0,
    val videoId: String = "",
    val itag: Int = 0,
    val lmt: Long = 0L,
    val xtags: String = "",
    val segmentByteRangeStart: Long = 0L,
    val compressionType: Int = 0,
    val isInitializationSegment: Boolean = false,
    val segmentNum: Int = 0,
    val bitrateBps: Long = 0L,
    val startMs: Long = 0L,
    val durationMs: Long = 0L,
    val formatId: FormatId? = null,
    val segmentLengthBytes: Long = 0L,
    val timeRange: TimeRange? = null,
    val segmentLmt: Long = 0L,
    val offsetFromStartOfSegment: Long = 0L,
    val partialBytesToReturn: Long = 0L,
) {
    companion object {
        fun decode(data: ByteArray): MediaHeader = SabrProto.decodeMediaHeader(data)
    }
}

data class StreamProtectionStatus(
    val status: Int = 0,
    val maxRetries: Int = 0,
) {
    companion object {
        const val STATUS_OK = 1
        const val STATUS_ATTESTATION_PENDING = 2
        const val STATUS_ATTESTATION_REQUIRED = 3

        fun decode(data: ByteArray): StreamProtectionStatus =
            SabrProto.decodeStreamProtectionStatus(data)
    }
}

data class NextRequestPolicy(
    val targetAudioReadaheadMs: Long = 0L,
    val targetVideoReadaheadMs: Long = 0L,
    val maxTimeSinceLastRequestMs: Long = 0L,
    val backoffTimeMs: Long = 0L,
    val minAudioReadaheadMs: Long = 0L,
    val minVideoReadaheadMs: Long = 0L,
    val playbackCookie: ByteArray? = null,
    val videoId: String = "",
    val sendInitialSabrRequest: Boolean = false,
) {
    companion object {
        fun decode(data: ByteArray): NextRequestPolicy = SabrProto.decodeNextRequestPolicy(data)
    }
}

data class SabrRedirect(
    val url: String = "",
) {
    companion object {
        fun decode(data: ByteArray): SabrRedirect = SabrProto.decodeSabrRedirect(data)
    }
}

data class SabrError(
    val type: String = "",
    val code: Int = 0,
) {
    companion object {
        fun decode(data: ByteArray): SabrError = SabrProto.decodeSabrError(data)
    }
}

data class FormatInitializationMetadata(
    val videoId: String = "",
    val formatId: FormatId? = null,
    val endTimeMs: Long = 0L,
    val endSegmentNum: Long = 0L,
    val mimeType: String = "",
    val endTimeTicks: Long = 0L,
    val endTimeTimescale: Long = 0L,
    val clipId: String = "",
    val formatStream: ByteArray = ByteArray(0),
) {
    companion object {
        fun decode(data: ByteArray): FormatInitializationMetadata =
            SabrProto.decodeFormatInitializationMetadata(data)
    }
}
