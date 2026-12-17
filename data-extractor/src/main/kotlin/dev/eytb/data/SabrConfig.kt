@file:Suppress("ArrayInDataClass")

package dev.eytb.data

import com.grack.nanojson.JsonObject
import dev.eytb.gate.AudioKind
import java.util.Base64

/** Player yanıtındaki `initRange`/`indexRange` gibi `{start,end}` çiftleri (JSON'da string). */
data class SabrByteRange(
    val start: Long = 0L,
    val end: Long = 0L,
)

/**
 * `streamingData.adaptiveFormats[]` içinden çıkarılan alanlar.
 *
 * Hem SABR (URL'siz formatlar; `serverAbrStreamingUrl` üzerinden UMP) hem doğrudan adresli
 * adaptif formatlar (`tv_samsung` yanıtı; `url` dolu) aynı künyeyi kullanır. `url` boşsa
 * format SABR'a aittir; doluysa `n` değeri çözülmüş doğrudan adrestir.
 */
data class SabrFormatInfo(
    val itag: Int,
    val mimeType: String,
    val codecs: String,
    val width: Int,
    val height: Int,
    val bitrate: Int,
    val initRange: SabrByteRange? = null,
    val indexRange: SabrByteRange? = null,
    val audioChannels: Int? = null,
    val audioSampleRate: Int? = null,
    val lastModified: Long? = null,
    val xtags: String? = null,
    /** Doğrudan adres (n çözülmüş); SABR/URL'siz formatlarda boş. */
    val url: String = "",
    /** Kare/sn (video); bilinmiyorsa 0. */
    val fps: Int = 0,
    /** DRC işaretli ses formatı mı; bilinmiyorsa `null`. */
    val isDrc: Boolean? = null,
    /** Yaklaşık süre (ms); bilinmiyorsa `null` (manifest süre yedeğine düşer). */
    val approxDurationMs: Long? = null,
    /** Dosya boyutu (bayt); bilinmiyorsa `null`. */
    val contentLength: Long? = null,
    /** Ses izi kimliği (`audioTrack.id`, "tr.1"/"en-US.0"); video formatlarında `null`. */
    val audioTrackId: String? = null,
    /** Ses izinin görünen adı (`audioTrack.displayName`, "Turkish original"); yoksa `null`. */
    val audioTrackName: String? = null,
    /** Ses izi türü (`xtags` `acont`); bilinmiyorsa `AudioKind.UNKNOWN`. */
    val audioKind: AudioKind = AudioKind.UNKNOWN,
    /** Otomatik dublaj (`audioTrack.isAutoDubbed`). */
    val isAutoDubbed: Boolean = false,
    /** Ses izinin BCP-47 dil kodu (`audioTrackId` öneki); bilinmiyorsa `null`. */
    val language: String? = null,
)

/**
 * Player yanıtından çıkarılan SABR yapılandırması:
 * - `streamingData.serverAbrStreamingUrl`
 * - `playerConfig.mediaCommonConfig.mediaUstreamerRequestConfig.videoPlaybackUstreamerConfig`
 *   (base64url → ham baytlar; istek alanı 5 zorunlu)
 * - `streamingData.adaptiveFormats` (itag/mime/codecs/boyut/bitrate/aralıklar/ses)
 *
 * URL'deki `n` (nsig) burada ÇÖZÜLMEZ; çağıran mevcut `YoutubeNsigSolver`/`NsigUrls`
 * yolundan geçirir. Eksik zorunlu alanda `null` döner.
 */
data class SabrConfig(
    val serverAbrStreamingUrl: String,
    val videoPlaybackUstreamerConfig: ByteArray,
    val formats: List<SabrFormatInfo>,
) {
    companion object {
        fun fromPlayerResponse(json: JsonObject): SabrConfig? {
            val streamingData = json.getObject("streamingData") ?: return null
            val url = streamingData.string("serverAbrStreamingUrl")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: return null
            val encodedConfig = json.getObject("playerConfig")
                ?.getObject("mediaCommonConfig")
                ?.getObject("mediaUstreamerRequestConfig")
                ?.string("videoPlaybackUstreamerConfig")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: return null
            val configBytes = decodeBase64Url(encodedConfig)?.takeIf { it.isNotEmpty() } ?: return null
            val formats = adaptiveFormatsOf(streamingData)
            return SabrConfig(
                serverAbrStreamingUrl = url,
                videoPlaybackUstreamerConfig = configBytes,
                formats = formats,
            )
        }

        /**
         * `streamingData.adaptiveFormats[]` — SABR URL'si olmasa da okunur (tv_samsung yanıtı).
         * URL taşıyan formatlarda `url` doldurulur; `signatureCipher` çözülemez (imza çözücü
         * yok) — yalnız doğrudan `url` kullanılır. `n` burada çözülmez (çağıran çözer).
         */
        internal fun adaptiveFormatsOf(streamingData: JsonObject): List<SabrFormatInfo> =
            streamingData.getArray("adaptiveFormats")
                ?.filterIsInstance<JsonObject>()
                ?.mapNotNull { formatOf(it) }
                .orEmpty()

        private fun formatOf(obj: JsonObject): SabrFormatInfo? {
            val itag = obj.int("itag") ?: return null
            val mimeType = obj.string("mimeType").orEmpty()
            val codecs = obj.string("codecs")?.takeIf { it.isNotBlank() }
                ?: obj.string("mimeType")?.let { codecsFromMimeType(it) }
                ?: ""
            val url = obj.string("url")?.trim()?.takeIf { it.isNotEmpty() }.orEmpty()
            val isAudio = mimeType.startsWith("audio/", ignoreCase = true)
            val audioTrack = obj.getObject("audioTrack")
            val trackId = audioTrack?.string("id")?.trim()?.takeIf { it.isNotEmpty() }
            val trackName = audioTrack?.string("displayName")?.trim()?.takeIf { it.isNotEmpty() }
            val autoDubbed = (audioTrack?.get("isAutoDubbed") as? Boolean) ?: false
            return SabrFormatInfo(
                itag = itag,
                mimeType = mimeType,
                codecs = codecs,
                width = obj.int("width") ?: 0,
                height = obj.int("height") ?: 0,
                bitrate = obj.int("bitrate") ?: 0,
                initRange = rangeOf(obj.getObject("initRange")),
                indexRange = rangeOf(obj.getObject("indexRange")),
                audioChannels = obj.int("audioChannels"),
                audioSampleRate = obj.int("audioSampleRate"),
                lastModified = obj.long("lastModified"),
                xtags = obj.string("xtags")?.takeIf { it.isNotEmpty() },
                url = url,
                fps = obj.int("fps") ?: 0,
                isDrc = obj["isDrc"] as? Boolean,
                approxDurationMs = obj.long("approxDurationMs"),
                contentLength = obj.long("contentLength"),
                audioTrackId = trackId.takeIf { isAudio },
                audioTrackName = trackName.takeIf { isAudio },
                audioKind = if (isAudio) AudioTrackMeta.kindFromXtags(obj.string("xtags")) else AudioKind.UNKNOWN,
                isAutoDubbed = isAudio && autoDubbed,
                language = if (isAudio) AudioTrackMeta.languageOf(trackId) else null,
            )
        }

        private fun rangeOf(obj: JsonObject?): SabrByteRange? {
            if (obj == null) return null
            val start = obj.long("start") ?: return null
            val end = obj.long("end") ?: return null
            return SabrByteRange(start = start, end = end)
        }

        private fun codecsFromMimeType(mimeType: String): String {
            val match = CODECS.find(mimeType) ?: return ""
            return match.groupValues.getOrNull(1).orEmpty().trim()
        }

        private fun decodeBase64Url(raw: String): ByteArray? {
            val cleaned = raw.filterNot { it.isWhitespace() }
            if (cleaned.isEmpty()) return null
            val padding = (4 - cleaned.length % 4) % 4
            val padded = cleaned + "=".repeat(padding)
            return runCatching { Base64.getUrlDecoder().decode(padded) }.getOrNull()
        }

        private fun JsonObject.string(key: String): String? = this[key] as? String

        private fun JsonObject.long(key: String): Long? =
            when (val value = this[key]) {
                is Number -> value.toLong()
                is String -> value.trim().toLongOrNull()
                else -> null
            }

        private fun JsonObject.int(key: String): Int? = long(key)?.toInt()

        private val CODECS = Regex("""codecs\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
    }
}
