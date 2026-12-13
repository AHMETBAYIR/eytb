/*
 * Kaynak: Flow (GPL-3.0), ui/screens/player/PlaybackSpeedPolicy.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.screens.player

import dev.eytb.ui.flow.ui.components.shared.PlaybackSpeedLevels

/*
 * Özellik çıkarımı:
 * - `PlaybackSpeedContext` (video/channel/musicVideoType) ve `VideoPlayerUiState.speedContextFor`
 *   çıkarıldı: bunlar `PlayerPreferences`'ın "kanal başına hız" ve "müzik normal hızda" kurallarına
 *   hizmet ediyordu. Bizde kalıcı hız tercihi yok — hız **oturum boyunca** bellekte
 *   (`PlayerSessionSpeed`), süreç ölünce sıfırlanır.
 * - `decide`'ın karar tablosu korundu; girdileri bizim dünyamıza indirildi: hatırlanan hız var mı,
 *   yoksa dokunma.
 * - `isMusic` çıkarıldı: `VideoStreams` video türü/kategori taşımıyor (extractor'ın müzik
 *   meta verisi `:app`'e ulaşmıyor).
 */

/** What the player knows about a video when it picks a starting speed. */
internal data class PlaybackSpeedContext(
    /** Oturumda seçilmiş hız; `null` = bu oturumda hiç hız seçilmedi. */
    val rememberedSpeed: Float?,
)

internal sealed interface SpeedDecision {
    /** Applies to this video only; the speed it replaced comes back on the next one. */
    data class Override(
        val speed: Float,
    ) : SpeedDecision

    data class Remembered(
        val speed: Float,
    ) : SpeedDecision

    data object Keep : SpeedDecision
}

internal object PlaybackSpeedPolicy {

    fun decide(context: PlaybackSpeedContext): SpeedDecision =
        when {
            context.rememberedSpeed != null && context.rememberedSpeed in PlaybackSpeedLevels ->
                SpeedDecision.Remembered(context.rememberedSpeed)

            else -> SpeedDecision.Keep
        }

    /** Flow: `PlaybackSpeedChoice.saveChosenPlaybackSpeed` — seçimi oturum belleğine yazar. */
    fun apply(
        speed: Float,
        remember: (Float) -> Unit,
    ): Float {
        val chosen = speed.coerceIn(PlaybackSpeedLevels.first(), PlaybackSpeedLevels.last())
        remember(chosen)
        return chosen
    }
}
