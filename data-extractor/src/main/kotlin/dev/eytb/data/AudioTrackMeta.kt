package dev.eytb.data

import dev.eytb.gate.AudioKind
import java.util.Base64

/**
 * `adaptiveFormats[]` içindeki **ses izi künyesi** (2026-12-17, `tv_samsung` dublaj yolu).
 *
 * YouTube her ses formatına `audioTrack` nesnesi ekler (`id` "tr.1"/"en-US.0", `displayName`
 * "Turkish original"/"English (US)") ve `xtags` (base64url protobuf) içine `acont` anahtarıyla
 * türü yazar ("original"/"dubbed"/"dubbed-auto"/"descriptive"/"secondary"). Extractor bu
 * alanları `ItagItem`'a aynı kurallarla çeviriyor
 * (`YoutubeParsingHelper.extractAudioTrackType`); burada saf Kotlin karşılığı duruyor.
 */
internal object AudioTrackMeta {

    private val BCP47 = Regex("^[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*$")

    /**
     * `audioTrack.id` öneki ("zh-Hans.3" → "zh-Hans", "en-US.0" → "en-US"); geçerli bir
     * BCP-47 kodu değilse `null`. (`tr.3` → "tr".)
     */
    fun languageOf(trackId: String?): String? {
        val prefix = trackId?.substringBefore('.')?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return prefix.takeIf { BCP47.matches(it) }
    }

    /**
     * `xtags` (base64url kodlu protobuf: `XTags { repeated KeyValuePair xtags = 1 }`,
     * `KeyValuePair { string key = 1; string value = 2 }`) içinden `acont` değerini okur.
     * Herhangi bir bozulmada `UNKNOWN` döner (asla patlamaz).
     */
    fun kindFromXtags(xtags: String?): AudioKind {
        val raw = xtags?.trim()?.takeIf { it.isNotEmpty() } ?: return AudioKind.UNKNOWN
        val bytes = decodeBase64Url(raw) ?: return AudioKind.UNKNOWN
        return runCatching { parseAcont(bytes) }.getOrNull() ?: AudioKind.UNKNOWN
    }

    private fun parseAcont(bytes: ByteArray): AudioKind? {
        var i = 0
        while (i < bytes.size) {
            val (tag, next) = readVarint(bytes, i) ?: return null
            i = next
            val field = (tag ushr 3).toInt()
            val wire = (tag and 7L).toInt()
            if (wire != 2) return null // tüm alanlar length-delimited
            val (len, next2) = readVarint(bytes, i) ?: return null
            i = next2
            val end = i + len.toInt()
            if (len < 0 || end > bytes.size || end < i) return null
            if (field == 1) {
                val kind = parseKeyValue(bytes, i, end)
                if (kind != null) return kind
            }
            i = end
        }
        return null
    }

    private fun parseKeyValue(bytes: ByteArray, from: Int, to: Int): AudioKind? {
        var i = from
        var key: String? = null
        var value: String? = null
        while (i < to) {
            val (tag, n1) = readVarint(bytes, i) ?: return null
            i = n1
            val field = (tag ushr 3).toInt()
            val wire = (tag and 7L).toInt()
            if (wire != 2) return null
            val (len, n2) = readVarint(bytes, i) ?: return null
            i = n2
            val end = i + len.toInt()
            if (len < 0 || end > to || end < i) return null
            val text = String(bytes, i, end - i, Charsets.UTF_8)
            if (field == 1) key = text else if (field == 2) value = text
            i = end
        }
        if (key != "acont") return null
        return when (value) {
            "original" -> AudioKind.ORIGINAL
            "dubbed", "dubbed-auto" -> AudioKind.DUBBED
            "descriptive" -> AudioKind.DESCRIPTIVE
            "secondary" -> AudioKind.SECONDARY
            else -> AudioKind.UNKNOWN
        }
    }

    private fun decodeBase64Url(raw: String): ByteArray? {
        val cleaned = raw.filterNot { it.isWhitespace() }
        if (cleaned.isEmpty()) return null
        val padded = cleaned + "=".repeat((4 - cleaned.length % 4) % 4)
        return runCatching { Base64.getUrlDecoder().decode(padded) }
            .recoverCatching { Base64.getDecoder().decode(padded) }
            .getOrNull()
    }

    /** Protobuf varint; `(değer, sonraki konum)`; gövde biterse `null`. */
    private fun readVarint(bytes: ByteArray, from: Int): Pair<Long, Int>? {
        var result = 0L
        var shift = 0
        var i = from
        while (i < bytes.size) {
            val b = bytes[i].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            i += 1
            if (b and 0x80 == 0) return result to i
            shift += 7
            if (shift > 63) return null
        }
        return null
    }
}
