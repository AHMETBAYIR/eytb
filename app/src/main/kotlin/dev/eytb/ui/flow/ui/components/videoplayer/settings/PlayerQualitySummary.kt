/*
 * Kaynak: Flow (GPL-3.0), ui/components/videoplayer/settings/PlayerQualitySummary.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.settings

/** The resolution part of an option's label: "1080p60" from "1080p60 VP9". */
internal fun QualityOption.resolutionLabel(): String = label.substringBefore(' ').takeIf { it.isNotBlank() } ?: "${height}p"

/**
 * The resolution the quality row shows (#1725): the picked option's, or in Auto the one Auto is
 * playing. Null in Auto until a stream has played, when the row shows plain "Auto".
 *
 * eytb notu: Otomatik seçenek bizde **yok** (seçilecek ikinci akış yok) — bu yol, oynatıcı henüz
 * hiçbir iz bildirmediğinde çağrılıyor.
 */
internal fun qualitySummaryResolution(
    currentQuality: Int,
    currentQualityKey: String?,
    effectiveQuality: Int,
    options: List<QualityOption>,
): String? =
    if (currentQuality == 0) {
        options.firstOrNull { it.height != 0 && it.height == effectiveQuality }?.resolutionLabel()
            ?: effectiveQuality.takeIf { it > 0 }?.let { "${it}p" }
    } else {
        (
            options.firstOrNull { it.streamKey != null && it.streamKey == currentQualityKey }
                ?: options.firstOrNull { it.height == currentQuality }
        )?.resolutionLabel() ?: "${currentQuality}p"
    }
