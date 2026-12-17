/*
 * Kaynak: eytb (yeni dosya) — **dikiş #1: içerik yolu**.
 *
 * Flow oynatıcıya `EnhancedPlayerState` (kendi `QualityOption`/`AudioTrackOption`/`SubtitleOption`
 * listeleriyle) verir ve kalite seçimi `EnhancedPlayerManager` üzerinden *URL seçer*. Bizde
 * `:app` hiçbir zaman bir akış URL'si görmez: `PlaybackService` kaynağı **kapıdan** geçirip kurar
 * (ADR-0001), uygulamaya yalnızca `MediaController` ve `PlaybackOutcome` gelir.
 *
 * Bu yüzden Flow'un oynatıcı durumu iki kaynaktan türetilir:
 * - "**Kalite**" = hazırlama anında üretilen **seçenek listesi** (`VideoStreams.videoOptions`,
 *   servis onu `PlaybackRuntime` üzerinden yayınlıyor). `Tracks`'ten türetilmiyor: bizim DASH
 *   MPD'miz tek `Representation` taşıyor (`NewPipeExtractor v0.27.1` çok-temsilli VOD üreticisi
 *   sunmuyor), yani oynatıcı her zaman **tek** video izi bildirir ve menü tek satıra düşerdi.
 *   Seçenek listesi yoksa (eski yayın, kaynak liste sunmuyor) eski davranış: `Tracks`'teki iz.
 * - "**Ses parçası**" = `TRACK_TYPE_AUDIO` grupları; `VideoStreams` tek ses izi taşıdığı için
 *   tek satır.
 * - "**Altyazı**" = `TRACK_TYPE_TEXT` grupları — bunlar gerçek: `:playback` altyazıları
 *   `SingleSampleMediaSource` çocukları olarak videoya ekliyor, yani Media3 onları metin izi
 *   olarak bildiriyor. Liste boşsa videoda **altyazı yok** demektir; o durumda CC düğmesi ve
 *   "Açıklamalı Altyazılar" bölümü **gizlenir** (`showsSubtitleControls`).
 *
 * Flow'da bu üç liste extractor'ın verdiği formatlardan geliyordu; bizde extractor `:app`'e
 * görünmüyor (ADR-0001), o yüzden kalite listesi kapının DTO'sundan geliyor: kimlik + yükseklik
 * + kodek + bit hızı. Adres yok.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.settings

import androidx.media3.common.Format
import androidx.media3.common.Tracks
import dev.eytb.PlayerStatsSnapshot
import dev.eytb.gate.VideoOption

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
    /** Görünen ad: Türkçe dil adı ("Türkçe") ya da "Ses Parçası N". */
    val label: String,
    /** BCP-47 dil kodu ("tr"); bilinmiyorsa boş. */
    val language: String,
    /** Tür etiketi: "Dublaj" / "Orijinal" / "Betimleme" / "Alternatif"; yoksa `null`. */
    val kindLabel: String? = null,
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
    /** **"Önce hızlı aç"** anahtarı (ADR-0038) — ayarlar → Oynatma; tercih `ParentStore`'da. */
    val fastStartEnabled: Boolean = true,
    /**
     * **Canlı yayın** (ticket 37). Ayarlar sayfasının tek girdisi: hız kontrolü.
     *
     * GLOSSARY: canlı yayında **hız yok**. Hız satırı "1×" gösterip basınca boş bir sayfa
     * açsaydı, olmayan bir özelliği vaat eden bir yüzey olurdu; bu yüzden satır **hiç
     * çizilmiyor** (`showsSpeedControls`).
     */
    val isLive: Boolean = false,
    /** **İstatistikler** sayfası (meraklısı için): oynatıcının anlık teknik dökümü. */
    val statistics: PlayerStatsSnapshot = PlayerStatsSnapshot(),
) {
    /**
     * CC düğmesi ve "Açıklamalı Altyazılar" bölümü **tek** kurala bakar: metin izi yoksa
     * ikisi de görünmez. "Düğme var, satır yok" gibi bir tutarsızlık, bir yüzeyin
     * yalan söylemesi demek olurdu (altyazısı olmayan videoda "Altyazılar: Kapalı" satırı
     * açılabilir bir sayfa vaat ediyordu).
     */
    val showsSubtitleControls: Boolean get() = availableSubtitles.isNotEmpty()

    /**
     * Hız satırı görünür mü? Canlı yayında **hayır** (ticket 37).
     *
     * Tek kural, iki yüzey: ayarlar satırı ve alt bardaki hız hapı aynı bayrağa bakıyor.
     * Ayrı ayrı karar verilseydi biri "1×" gösterirken diğeri susardı.
     */
    val showsSpeedControls: Boolean get() = !isLive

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
            /** **"Önce hızlı aç"** tercihi (ADR-0038) — ayarlardaki anahtar (`ParentStore`). */
            fastStartEnabled: Boolean = true,
            /**
             * Hazırlama anında üretilen kalite seçenekleri (`VideoStreams.videoOptions`).
             * Boşsa kalite satırları `Tracks`'ten türetilir — tek izli eski davranış.
             */
            videoOptions: List<VideoOption> = emptyList(),
            /** Bu liste içinden **şu an seçili** olanın kimliği. */
            selectedVideoOption: String? = null,
            /** **Canlı yayın** (ticket 37): hız satırı çizilmez. */
            isLive: Boolean = false,
            /** **İstatistikler** sayfası için anlık teknik döküm (saf veri). */
            statistics: PlayerStatsSnapshot = PlayerStatsSnapshot(),
        ): PlayerSettingsState {
            val videoFormats = tracks.formatsOf(C_TRACK_TYPE_VIDEO)
            val selectedVideo = videoFormats.firstOrNull { it.second }

            // Oynayan temsilin yüksekliği. **Seçili seçenek önceliklidir**: tek
            // `Representation`'lı DASH/HLS kaynaklarında Media3 `Tracks` Format yüksekliği
            // geç/eksik güncellenebiliyor; servis seçilen kaliteyi `PreparedQuality` ile
            // kesin olarak yayınlıyor. `Tracks` yalnız seçenek yoksa yedek.
            val playingHeight = selectedVideo?.first?.height ?: 0
            val selectedOption = videoOptions.firstOrNull { it.id == selectedVideoOption }

            val qualities =
                if (videoOptions.isNotEmpty()) {
                    qualityRowsOf(videoOptions)
                } else {
                    videoFormats
                        .mapNotNull { it.first.height.takeIf { height -> height > 0 } }
                        .distinct()
                        .sortedDescending()
                        .map { height ->
                            QualityOption(
                                height = height,
                                label = "${height}p",
                                // Tek Representation: akış anahtarı yüksekliğe bağlı, çünkü
                                // oynatıcıda seçilecek başka bir video izi yok. `null` bırakmak
                                // satırın **seçilemez** olması demek (tek kalite = seçim yok).
                                streamKey = null,
                            )
                        }
                }

            val audioFormats = tracks.formatsOf(C_TRACK_TYPE_AUDIO)
            val selectedAudioIndex =
                audioFormats.indexOfFirst { it.second }.takeIf { it >= 0 } ?: 0

            val textFormats = tracks.formatsOf(C_TRACK_TYPE_TEXT)

            return PlayerSettingsState(
                availableQualities = qualities,
                // "Otomatik" satırı yok: seçenek listesi kaynağın sunduğu temsillerdir ve
                // seçim yapılmazsa zaten listenin başındaki (seçicinin seçtiği) oynar.
                currentQuality = selectedOption?.height ?: playingHeight,
                currentQualityKey = selectedOption?.id,
                effectiveQuality = effectiveQualityHeight(videoOptions, selectedVideoOption, playingHeight),
                availableAudioTracks =
                    audioFormats.mapIndexed { index, (format, _) -> audioTrackOptionOf(format, index) },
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
                isLive = isLive,
                isLooping = isLooping,
                isSkipSilenceEnabled = isSkipSilenceEnabled,
                fastStartEnabled = fastStartEnabled,
                statistics = statistics,
            )
        }

        /**
         * Kalite seçenekleri → menü satırları. Saf: `Tracks` de gerekmiyor, o yüzden
         * Android'siz test edilebiliyor (`PlayerSettingsStateTest`).
         *
         * Kurallar:
         * - **Sıra kaynağınki**: kaynak yükseklik azalan gönderiyor; menü onu yeniden
         *   sıralamaz (ikinci bir sıralama kuralı, iki farklı liste demek olurdu).
         * - **Etiket yükseklik**: kodek kullanıcıya gösterilmez (NewPipe da yükseklik
         *   gösteriyor). `codecKey` yalnız seçim verisi.
         * - **`streamKey` = seçenek kimliği**: kalite değişimi bu kimliği `ACTION_PREPARE`e
         *   koyuyor; `null` bırakmak satırı seçilemez yapardı.
         */
        /**
         * Alt bardaki kalite rozeti / "Otomatik" özeti için gerçek yükseklik: servisin
         * seçtiği seçenek (`selectedVideoOption`) varsa onun yüksekliği; yoksa `Tracks`'ten
         * gelen yükseklik. 2026-12-17: rozet sürekli eski/360p yükseklikte kalıyordu —
         * `Tracks` geç güncellenince seçili seçeneğin yüksekliği artık kazanıyor.
         */
        internal fun effectiveQualityHeight(
            videoOptions: List<VideoOption>,
            selectedVideoOption: String?,
            playingHeight: Int,
        ): Int {
            val selectedHeight =
                videoOptions.firstOrNull { it.id == selectedVideoOption }?.height?.takeIf { it > 0 } ?: 0
            return selectedHeight.takeIf { it > 0 } ?: playingHeight.takeIf { it > 0 } ?: 0
        }

        internal fun qualityRowsOf(videoOptions: List<VideoOption>): List<QualityOption> {
            val heightCounts = videoOptions.groupingBy { it.height }.eachCount()
            // Aynı yükseklik + aynı kodek ailesi birden fazla satırsa (ör. 720p VP9 30/60)
            // fps > 0 ve birbirinden farklıysa etikete fps eklenir; fps eşit/bilinmiyorsa
            // eski etiket ("720p VP9") korunur.
            val familyGroups = videoOptions
                .filter { it.height > 0 && it.id != VideoOption.AUTO_ID }
                .groupBy { it.height to codecFamilyKey(it.codec) }
            val fpsSuffixFor = HashMap<VideoOption, String>()
            for ((_, group) in familyGroups) {
                if (group.size < 2) continue
                if (group.any { it.fps <= 0 }) continue
                if (group.map { it.fps }.distinct().size < 2) continue
                for (option in group) fpsSuffixFor[option] = " ${option.fps}fps"
            }
            return videoOptions.map { option ->
                // Aynı yükseklikte iki satır olabilir (ör. HLS avc1 360p + SABR VP9 360p):
                // VP9/AV1 satırını kodek ailesiyle ayır ki menüde "360p" iki kez yazmasın.
                val duplicateHeight = option.height > 0 && (heightCounts[option.height] ?: 0) > 1
                val codecSuffix = if (duplicateHeight) {
                    when (codecFamilyKey(option.codec)) {
                        "av01" -> " AV1"
                        "vp9" -> " VP9"
                        else -> ""
                    }
                } else {
                    ""
                }
                val fpsSuffix = fpsSuffixFor[option].orEmpty()
                QualityOption(
                    height = option.height,
                    // Otomatik (ABR) satırı: yükseklik 0 gönderilir, etiketi "Otomatik"tir
                    // (ADR-0026). Kalite rozeti/özeti height<=0'ı zaten Otomatik gösterir.
                    label = when {
                        option.id == VideoOption.AUTO_ID -> "Otomatik"
                        codecSuffix.isNotEmpty() || fpsSuffix.isNotEmpty() ->
                            "${option.height}p$codecSuffix$fpsSuffix"
                        else -> "${option.height}p"
                    },
                    streamKey = option.id,
                    codecKey = option.codec,
                )
            }
        }

        /** Kodek ailesi anahtarı — `vp9`/`vp09` ve `av01`/`avc1` aynı ailede sayılır. */
        private fun codecFamilyKey(codec: String): String = when {
            codec.contains("av01", ignoreCase = true) -> "av01"
            codec.contains("vp9", ignoreCase = true) ||
                codec.contains("vp09", ignoreCase = true) -> "vp9"
            codec.contains("avc1", ignoreCase = true) ||
                codec.contains("h264", ignoreCase = true) -> "avc1"
            else -> codec.lowercase()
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
