/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/shared/VideoMetadataLine.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

/**
 * The line under a card's title: `channel · date`, and **nothing else**.
 *
 * ## Özellik çıkarımı
 *
 * Flow'un sürümü `R.string` şablonları, görüntüleme sayısı (`CardTextFormatter.byline`),
 * canlı/yaklaşan yayın, prömiyer ve DeArrow tarih ayarlarını birleştiriyor. eytb v1'de:
 *
 * - **Görüntüleme sayısı yok** — ebeveyn denetimli üründe sosyal kanıt sinyali gereksiz
 *   (`docs/research/ui-variant-design-languages.md` "Feed satırında hangi metadata var?").
 * - **Canlı / yaklaşan / prömiyer / DeArrow yok** — v1 kapsamı dışı.
 * - Tarih geldiğinde tek ayraç `" · "`; iki parça da boşsa boş dize (asılı ayraç olmaz).
 *
 * `uploadedLabel` çağıran tarafından `null` veriliyor: tarih **altyapıda hazır** ama feed
 * henüz göstermiyor (ticket 19/13 işi). Verildiği gün satır kendiliğinden `kanal · tarih`
 * olur; etiket `:gate`'in `VideoSummary.uploadedAtText(now, zone)` çıktısıdır ve tarih
 * yoksa `null` döner — "bilinmiyor" yazılmaz.
 */
fun videoMetadataLine(
    channelName: String?,
    uploadedLabel: String?,
): String =
    listOfNotNull(
        channelName?.takeIf { it.isNotBlank() },
        uploadedLabel?.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
