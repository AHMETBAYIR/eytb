/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/MediaPlaybackSpeedSlider.kt
 * (yalnızca hız **seviyeleri** ve etiket yardımcıları alındı)
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

/*
 * Özellik çıkarımı:
 * - **Slider UI'si yok**: Flow onu `speedSliderEnabled` tercihi açıkken gösteriyor. Bizde
 *   `PlayerPreferences` yok — hız tercihi oturum boyunca bellekte tutuluyor
 *   (`PlayerSessionSpeed`), yani ikinci bir arayüz kipini besleyecek bir ayar da yok.
 * - **Özel hız listeleri yok** (`customSpeedsEnabled`, `customSpeedPresetsRaw`): aynı sebep.
 * - Seviye listesi ürün kararına göre daraltıldı: **0,5 · 0,75 · 1 · 1,25 · 1,5 · 1,75 · 2**
 *   (Flow'un 0,1'in altı ve 2'nin üstü yok — çocuk için anlamlı aralık bu).
 * - `speedToSlider`/`sliderToSpeed`/`roundedPlaybackSpeed` (slider eğrisi) çıkarıldı.
 */

internal const val NORMAL_PLAYBACK_SPEED = 1.0f

/** Ürün kararı (ticket 30/D7): görünür hız merdiveni. */
internal val PlaybackSpeedLevels =
    listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

/** Flow: `playbackSpeedOptions(customSpeedsEnabled, customSpeedPresetsRaw)` — özel liste desteği yok. */
internal fun playbackSpeedOptions(): List<Float> = PlaybackSpeedLevels
