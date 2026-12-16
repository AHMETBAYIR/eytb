package dev.eytb.data

import dev.eytb.gate.AudioKind

/**
 * Extractor'ın `AudioStream`'inden çıkan **saf** ses izi künyesi (2026-12-16) — Android'siz
 * test edilir (`AudioTrackSelectionTest`).
 */
internal data class AudioStreamInfo(
    /** `StreamInfo.audioStreams` içindeki konum. */
    val index: Int,
    val itag: Int,
    val codec: String,
    val bitrate: Int,
    /** YouTube `audioTrackId` (`tr.3`); dublajsız/tek izli yanıtta `null`. */
    val audioTrackId: String?,
    /** BCP-47 dil kodu (`tr`, `en`, `zh-Hans`); bilinmiyorsa `null`. */
    val language: String?,
    /** YouTube görünen adı (`Turkish`, `English original`); bilinmiyorsa `null`. */
    val name: String?,
    val kind: AudioKind,
    val isAutoDubbed: Boolean,
) {
    /** Aynı ses izinin anahtarı: `audioTrackId`, yoksa dil, ikisi de yoksa tek "default" grup. */
    val groupKey: String
        get() = audioTrackId ?: language?.let { "lang:$it" } ?: DEFAULT_GROUP_KEY

    private companion object {
        const val DEFAULT_GROUP_KEY = "default"
    }
}

/** Aynı ses izinin (dilin) farklı itag'leri — format seçimi grup içinde `TrackSelector` ile. */
internal data class AudioTrackGroup(
    val key: String,
    val members: List<AudioStreamInfo>,
    val language: String?,
    val name: String?,
    val kind: AudioKind,
    val audioTrackId: String?,
    val isAutoDubbed: Boolean,
)

/**
 * **Dublaj gruplaması** — hangi ses akışları aynı izi oluşturur ve hangi sırayla sunulur.
 *
 * - Grup anahtarı `audioTrackId`'dir (YouTube her dil için "tr.3", "en.4" gibi tek bir kimlik
 *   verir; o dilin 139/140/249/250/251 itag'leri aynı kimliği taşır). Kimlik yoksa dil kodu,
 *   o da yoksa tek "default" grup (dublajsız videolarda davranış eskisiyle aynıdır).
 * - **Sıra**: özgün iz (`kind == ORIGINAL`) her zaman ilk sıradadır — varsayılan seçim budur;
 *   dublajlar dil koduna göre alfabetik, dili bilinmeyenler sonda.
 */
internal object AudioTrackSelection {

    fun groups(streams: List<AudioStreamInfo>): List<AudioTrackGroup> {
        if (streams.isEmpty()) return emptyList()
        val byKey = LinkedHashMap<String, MutableList<AudioStreamInfo>>()
        for (stream in streams) {
            byKey.getOrPut(stream.groupKey) { ArrayList() } += stream
        }
        val groups =
            byKey.map { (key, members) ->
                AudioTrackGroup(
                    key = key,
                    members = members,
                    language = members.firstNotNullOfOrNull { it.language },
                    name = members.firstNotNullOfOrNull { it.name },
                    kind =
                        members.map { it.kind }.firstOrNull { it != AudioKind.UNKNOWN }
                            ?: AudioKind.UNKNOWN,
                    audioTrackId = members.firstNotNullOfOrNull { it.audioTrackId },
                    isAutoDubbed = members.any { it.isAutoDubbed },
                )
            }
        return groups.sortedWith(
            compareBy<AudioTrackGroup> { if (it.kind == AudioKind.ORIGINAL) 0 else 1 }
                .thenBy { it.language ?: "\uFFFF" }
                .thenBy { it.key },
        )
    }
}
