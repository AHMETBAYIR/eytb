package dev.eytb.policy

/** Bir YouTube kanalının kimliği. **kanal allowlist** üyeliği bu kimlikle belirlenir. */
@JvmInline
value class ChannelId(val value: String) {
    init {
        require(value.isNotBlank()) { "ChannelId boş olamaz" }
    }
}

/** Bir videonun kimliği. */
@JvmInline
value class VideoId(val value: String) {
    init {
        require(value.isNotBlank()) { "VideoId boş olamaz" }
    }
}

/** Süre, dakika cinsinden. Negatif olamaz. */
@JvmInline
value class Minutes(val value: Long) : Comparable<Minutes> {
    init {
        require(value >= 0) { "Minutes negatif olamaz: $value" }
    }

    operator fun plus(other: Minutes): Minutes = Minutes(value + other.value)

    override fun compareTo(other: Minutes): Int = value.compareTo(other.value)

    override fun toString(): String = "${value}dk"

    companion object {
        val ZERO = Minutes(0)
    }
}

/**
 * **kanal allowlist** — ebeveynin izin verdiği kanallar kümesi.
 *
 * Boş allowlist hiçbir şeye izin vermez; bu bir eksiklik değil, doğru varsayılandır.
 */
class AllowList(channelIds: Set<ChannelId>) {

    private val ids: Set<ChannelId> = channelIds.toSet()

    val isEmpty: Boolean get() = ids.isEmpty()

    val size: Int get() = ids.size

    fun contains(channel: ChannelId): Boolean = ids.contains(channel)

    companion object {
        val EMPTY = AllowList(emptySet())
    }
}
