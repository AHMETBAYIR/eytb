/*
 * Kaynak: eytb (yeni dosya) — **dikiş #1: içerik yolu**.
 *
 * Flow oynatıcıya `EnhancedPlayerState` (kendi `QualityOption`/`AudioTrackOption`/`SubtitleOption`
 * listeleriyle) verir ve kalite seçimi `EnhancedPlayerManager` üzerinden *URL seçer*. Bizde
 * `:app` hiçbir zaman bir akış URL'si görmez: `PlaybackService` kaynağı **kapıdan** geçirip kurar
 * (ADR-0001), uygulamaya yalnızca `MediaController` ve `PlaybackOutcome` gelir.
 *
 * Bu yüzden Flow'un oynatıcı durumu burada **Media3'ün `Tracks`'inden türetilir**:
 * - "Kalite" = oynatıcıda **hazır olan tek video Representation'ı**. `VideoStreams` tek video
 *   izi taşıyor (extractor "sınırlı en iyi kodek" seçiyor), yani seçilecek ikinci bir kalite
 *   yok. Menü kopya, listesi tek satır.
 * - "Ses parçası" = `TRACK_TYPE_AUDIO` grupları; `VideoStreams` tek ses izi taşıdığı için tek satır.
 * - "Altyazı" = `TRACK_TYPE_TEXT` grupları; `VideoStreams` altyazı **taşımıyor**, yani liste boş.
 *
 * Flow'da bu üç liste extractor'ın verdiği formatlardan geliyordu; bizde o veri `:app`'e
 * ulaşmıyor (ulaşmamalı da). Veri modelimizde olmayan tek şey burada adıyla yazılı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.settings

import androidx.media3.common.Format
import androidx.media3.common.Tracks

/** Flow: `player.QualityOption`. Bizde seçilebilir tek akış var; alanlar adları korunarak taşındı. */
data class QualityOption(
    val height: Int,
    val label: String,
    val streamKey: String? = null,
    val codecKey: String = "",
    val isHdr: Boolean = false,
)

/** Flow: `player.AudioTrackOption`. */
data class AudioTrackOption(
    val label: String,
    val language: String,
)

/** Flow: `player.SubtitleOption`. Bizde kaynak altyazı üretmediği için liste boş kalıyor. */
data class SubtitleOption(
    val label: String,
    val language: String,
    val index: Int,
)

/**
 * Flow: `EnhancedPlayerState`. Oynatıcının o anki durumunun, ayarlar sayfasının ihtiyaç duyduğu
 * kadarı. Adlar Flow'la aynı ki, `PlayerSettings*` dosyaları neredeyse değişmeden okunsun.
 */
data class PlayerSettingsState(
    val availableQualities: List<QualityOption> = emptyList(),
    /** 0 = "Otomatik" (Flow'da olduğu gibi). */
    val currentQuality: Int = 0,
    val currentQualityKey: String? = null,
    /** Otomatik'te gerçekte oynayan yükseklik. */
    val effectiveQuality: Int = 0,
    val availableAudioTracks: List<AudioTrackOption> = emptyList(),
    val currentAudioTrack: Int = 0,
    val availableSubtitles: List<SubtitleOption> = emptyList(),
    val selectedSubtitleIndex: Int? = null,
    val playbackSpeed: Float = 1f,
    val isLooping: Boolean = false,
    /** Sessiz kısımları atla — ExoPlayer'ın `skipSilenceEnabled` özelliği (Flow `AudioFeaturesManager`). */
    val isSkipSilenceEnabled: Boolean = false,
) {
    companion object {
        /**
         * `Tracks` → ayarlar sayfasının durumu. Hiçbir şey uydurulmaz: oynatıcı bir iz
         * bildirmiyorsa liste boş kalır ve satır değeri "Otomatik" olur.
         */
        fun from(
            tracks: Tracks,
            playbackSpeed: Float,
            isLooping: Boolean,
            isSkipSilenceEnabled: Boolean = false,
        ): PlayerSettingsState {
            val videoFormats = tracks.formatsOf(C_TRACK_TYPE_VIDEO)
            val selectedVideo = videoFormats.firstOrNull { it.second }

            val qualities =
                videoFormats
                    .mapNotNull { it.first.height.takeIf { height -> height > 0 } }
                    .distinct()
                    .sortedDescending()
                    .map { height ->
                        QualityOption(
                            height = height ?: 0,
                            label = height?.let { "${it}p" } ?: "Kaynak",
                            // Tek Representation: akış anahtarı yüksekliğe bağlı, çünkü
                            // oynatıcıda seçilecek başka bir video izi yok.
                            streamKey = height?.let { "video-$it" },
                        )
                    }

            val audioFormats = tracks.formatsOf(C_TRACK_TYPE_AUDIO)
            val selectedAudioIndex =
                audioFormats.indexOfFirst { it.second }.takeIf { it >= 0 } ?: 0

            val textFormats = tracks.formatsOf(C_TRACK_TYPE_TEXT)

            return PlayerSettingsState(
                availableQualities = qualities,
                // "Otomatik" seçeneği yok: oynatılacak başka akış yok, seçim yapılamaz.
                currentQuality = selectedVideo?.first?.height ?: 0,
                currentQualityKey = selectedVideo?.first?.height?.let { "video-$it" },
                effectiveQuality = selectedVideo?.first?.height ?: 0,
                availableAudioTracks =
                    audioFormats.map { (format, _) ->
                        AudioTrackOption(
                            label = format.label ?: format.language ?: "Ses Parçası",
                            language = format.language.orEmpty(),
                        )
                    },
                currentAudioTrack = selectedAudioIndex,
                availableSubtitles =
                    textFormats.mapIndexed { index, (format, _) ->
                        SubtitleOption(
                            label = format.label ?: format.language ?: "Altyazı ${index + 1}",
                            language = format.language.orEmpty(),
                            index = index,
                        )
                    },
                selectedSubtitleIndex = textFormats.indexOfFirst { it.second }.takeIf { it >= 0 },
                playbackSpeed = playbackSpeed,
                isLooping = isLooping,
            isSkipSilenceEnabled = isSkipSilenceEnabled,
            )
        }

        private fun Tracks.formatsOf(trackType: Int): List<Pair<Format, Boolean>> =
            groups
                .filter { it.type == trackType && it.isSupported }
                .flatMap { group ->
                    (0 until group.length).map { index ->
                        group.getTrackFormat(index) to group.isTrackSelected(index)
                    }
                }
                .let { if (trackType == C_TRACK_TYPE_VIDEO) it.take(1) else it }

        private const val C_TRACK_TYPE_VIDEO = androidx.media3.common.C.TRACK_TYPE_VIDEO
        private const val C_TRACK_TYPE_AUDIO = androidx.media3.common.C.TRACK_TYPE_AUDIO
        private const val C_TRACK_TYPE_TEXT = androidx.media3.common.C.TRACK_TYPE_TEXT
    }
}
