/*
 * Kaynak: Flow (GPL-3.0), ui/components/videoplayer/settings/PlayerSettingsMainPage.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.settings

import dev.eytb.ui.flow.ui.components.shared.FlowGlyphs

import androidx.compose.runtime.Composable
import dev.eytb.ui.flow.ui.components.shared.FlowNavRow
import dev.eytb.ui.flow.ui.components.shared.FlowRowGroup
import dev.eytb.ui.flow.ui.components.shared.FlowSectionHeader
import dev.eytb.ui.flow.ui.components.shared.FlowSwitchRow
import dev.eytb.ui.flow.ui.components.shared.flowRowGroupShape
import dev.eytb.ui.flow.ui.components.shared.playbackSpeedLabel

/*
 * Özellik çıkarımı — hedef ekran `docs/design/reference/flow-player-settings.png` ile
 * karşılaştırıldığında **kalan** bölümler: Video, Oynatma, Ses Ayarları, Açıklamalı Altyazılar.
 *
 * Çıkarılanlar (hepsi ürünün kapsamı dışında, hiçbiri "kapalı" olarak da gemide değil):
 * - **"Sonraki Videoyu Otomatik Oynat" satırı**: ürün otomatik oynatmayı yasakladı (ticket 12).
 *   Satır silindi, devre dışı bırakılmadı.
 * - **"Not" bölümü** (`PlayerNotes`), **"Kare kaydet"** (ekran görüntüsü hattı).
 * - **"Yayın kontrolü"**: cast (Cast SDK kapalı kaynak — AGENTS değişmezi), PiP, uyku zamanlayıcısı.
 * - **"Ses efektleri"**: eşkolayzır, sessizlik atlama, ses normalleştirme, kararlı ses.
 * - **"Ekran"**: ambient mod/parlaklık, 360° küre, zoom-to-fill, `stats_for_nerds`.
 * - `sponsorBlock*`, `onStreamOnline`, `useGroupedQualitySelector` parametreleri.
 * - Satır başındaki ikonlar: `material-icons-extended` bağımlılığı yok (bkz. `FlowGlyphs.kt`).
 *   Flow'un satır **yerleşimi** korunuyor — etiket solda, değer ve `›` sağda.
 */

private const val VIDEO_ROWS = 1
private const val AUDIO_ROWS = 1
private const val CAPTION_ROWS = 1

@Composable
internal fun PlayerSettingsMainPage(
    playerState: PlayerSettingsState,
    subtitlesEnabled: Boolean,
    onNavigateToPage: (PlayerSettingsPage) -> Unit,
    onLoopToggle: (Boolean) -> Unit,
    onSkipSilenceToggle: (Boolean) -> Unit,
    onPreferAutoToggle: (Boolean) -> Unit = {},
) {
    val qualityResolution =
        qualitySummaryResolution(
            currentQuality = playerState.currentQuality,
            currentQualityKey = playerState.currentQualityKey,
            effectiveQuality = playerState.effectiveQuality,
            options = playerState.availableQualities,
        )
    FlowSectionHeader("Video")
    FlowRowGroup {
        FlowNavRow(
            title = "Kalite",
            leadingIcon = FlowGlyphs.Hd,
            trailingText = qualityResolution ?: "Otomatik",
            shape = flowRowGroupShape(0, VIDEO_ROWS),
            onClick = { onNavigateToPage(PlayerSettingsPage.Quality) },
        )
    }

    // Canlı yayında (ticket 37) hız satırı **yok**: canlıda hız kontrolü yok (GLOSSARY).
    // Satır sayısı da buna göre değişiyor — olmayan satır için yer ayırmak, grubun köşe
    // yuvarlamasını bozardı (`flowRowGroupShape(index, count)`).
    val playbackRows = if (playerState.showsSpeedControls) 4 else 3
    FlowSectionHeader("Oynatma")
    FlowRowGroup {
        if (playerState.showsSpeedControls) {
            FlowNavRow(
                title = "Oynatma Hızı",
                leadingIcon = FlowGlyphs.Speed,
                trailingText = playbackSpeedLabel(playerState.playbackSpeed),
                shape = flowRowGroupShape(0, playbackRows),
                onClick = { onNavigateToPage(PlayerSettingsPage.Speed) },
            )
        }
        FlowSwitchRow(
            title = "Videoyu döngüye al",
            leadingIcon = FlowGlyphs.Repeat,
            checked = playerState.isLooping,
            shape = flowRowGroupShape(if (playerState.showsSpeedControls) 1 else 0, playbackRows),
            onCheckedChange = onLoopToggle,
        )

        FlowSwitchRow(
            title = "Sessiz kısımları atla",
            supportingText = "Konuşma aralarındaki sessizliği atlar",
            leadingIcon = FlowGlyphs.VolumeUp,
            checked = playerState.isSkipSilenceEnabled,
            shape = flowRowGroupShape(if (playerState.showsSpeedControls) 2 else 1, playbackRows),
            onCheckedChange = onSkipSilenceToggle,
        )

        // **"Önce hızlı aç"** (2026-12-17): açıkken yedek HLS videolarında (`web_embedded`)
        // varsayılan kalite `Otomatik` (ABR) olur — video düşük bit hızıyla hemen başlar,
        // bant genişliğine göre yükselir. Kapalıyken kodek öncelikli ortak havuz (ADR-0035).
        FlowSwitchRow(
            title = "Önce hızlı aç (Otomatik kalite)",
            supportingText = "Video düşük kaliteyle başlar, bant genişliğine göre yükselir",
            leadingIcon = FlowGlyphs.Speed,
            checked = playerState.preferAutoQuality,
            shape = flowRowGroupShape(if (playerState.showsSpeedControls) 3 else 2, playbackRows),
            onCheckedChange = onPreferAutoToggle,
        )
    }

    // "Dublaj" bölümü yalnızca **birden fazla ses izi** varsa görünür (dublajlı video): tek
    // izli videoda "Orijinal" satırı, olmayan bir seçim sunardı.
    if (playerState.availableAudioTracks.size > 1) {
        FlowSectionHeader("Ses Ayarları")
        FlowRowGroup {
            FlowNavRow(
                title = "Dublaj",
                trailingText =
                    audioTrackSummaryLabel(
                        playerState.availableAudioTracks.getOrNull(playerState.currentAudioTrack),
                        playerState.currentAudioTrack,
                    ),
                shape = flowRowGroupShape(0, AUDIO_ROWS),
                onClick = { onNavigateToPage(PlayerSettingsPage.Audio) },
            )
        }
    }

    // "Açıklamalı Altyazılar" bölümü **yalnızca gerçekten metin izi varsa** görünür.
    // Kural tek yerde: `PlayerSettingsState.showsSubtitleControls` — CC hapı da aynı kurala
    // bakıyor, yoksa iki yüzeyden biri "altyazı var" derken diğeri susardı. Altyazısı
    // olmayan videoda açılabilir bir sayfa vaat etmek, tıklayıp yalnız "Kapalı" satırı
    // görmek demekti (ürün sahibinin bildirdiği davranış).
    if (playerState.showsSubtitleControls) {
        FlowSectionHeader("Açıklamalı Altyazılar")
        FlowRowGroup {
            FlowNavRow(
                title = "Altyazılar",
                trailingText = if (subtitlesEnabled) "Açık" else "Kapalı",
                shape = flowRowGroupShape(0, CAPTION_ROWS),
                onClick = { onNavigateToPage(PlayerSettingsPage.Subtitles) },
            )
        }
    }

    // **İstatistikler** (2026-12-16): meraklısı için teknik döküm — kodek, bit hızı, tampon,
    // çözücü, bant genişliği tahmini. Her videoda erişilebilir; içerik sırrı/adres taşımaz.
    FlowSectionHeader("Gelişmiş")
    FlowRowGroup {
        FlowNavRow(
            title = "İstatistikler",
            supportingText = "Kodek, bit hızı, tampon, çözücü…",
            leadingIcon = FlowGlyphs.Info,
            shape = flowRowGroupShape(0, 1),
            onClick = { onNavigateToPage(PlayerSettingsPage.Statistics) },
        )
    }
}
