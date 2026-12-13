/*
 * Kaynak: Flow (GPL-3.0), ui/components/videoplayer/controls/PlayerQualityLabel.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.controls

import androidx.compose.runtime.Composable


/**
 * What the quality pill shows, before it is turned into text.
 *
 * The ladder is kept resource-free so it stays a pure function: the marketing names are localisable
 * strings, the pixel heights are a template, and anything the ladder does not recognise is passed
 * through as the extractor wrote it.
 */
internal sealed interface PlayerQualityBadge {
    /** A named tier: 4K, QHD, FHD, HD, SD. */
    data class Named(
        val label: String,
    ) : PlayerQualityBadge

    /** A recognised height with no marketing name, rendered as `<height>p`. */
    data class Height(
        val height: Int,
    ) : PlayerQualityBadge

    /** A label the ladder could not read a height out of, shown unchanged. */
    data class Verbatim(
        val text: String,
    ) : PlayerQualityBadge
}

internal fun compactPlayerQualityBadge(qualityLabel: String): PlayerQualityBadge {
    val height =
        Regex("""\d+""")
            .find(qualityLabel)
            ?.value
            ?.toIntOrNull()
            ?.let(::normalizeQualityHeight)
    return when (height) {
        2160 -> PlayerQualityBadge.Named("4K")
        1440 -> PlayerQualityBadge.Named("QHD")
        1080 -> PlayerQualityBadge.Named("FHD")
        720 -> PlayerQualityBadge.Named("HD")
        480 -> PlayerQualityBadge.Named("SD")
        null -> PlayerQualityBadge.Verbatim(qualityLabel)
        else -> PlayerQualityBadge.Height(height)
    }
}

@Composable
internal fun playerQualityBadgeLabel(badge: PlayerQualityBadge): String =
    when (badge) {
        is PlayerQualityBadge.Named -> badge.label
        is PlayerQualityBadge.Height -> "${badge.height}p"
        is PlayerQualityBadge.Verbatim -> badge.text
    }

/**
 * Flow: `QualityManager.normalizeQualityHeight` — YouTube bazı yükseklikleri "1080" yerine
 * "1078" gibi veriyor; rozet basamağı en yakın standarda çekiyordu.
 */
internal fun normalizeQualityHeight(height: Int): Int =
    when {
        height >= 2000 -> 2160
        height >= 1300 -> 1440
        height >= 1000 -> 1080
        height >= 650 -> 720
        height >= 400 -> 480
        else -> height
    }
