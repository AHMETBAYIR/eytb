/*
 * eytb GPL-3.0. Kaynak fikir: Flow (GPL-3.0), controls/TopBarToggleIconButton.kt (checked
 * durumu) ve MediaThumbnail.kt. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.controls

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState

/**
 * Oynatıcı taşıma düğmelerinin erişilebilirlik metni (parity #18, `player-ui.md` #7).
 *
 * Sorun: üç düğme de **çizim** (`Canvas`) ve **sayı** (`10`) dışında hiçbir semantik
 * yaymıyordu; TalkBack "düğme" diyor, adını söylemiyordu. Etiketler tek yerde: ekranda
 * çizilenle okunan aynı kaynaktan geliyor.
 */
internal const val SKIP_STEP_SECONDS = 10

/** Oynat/duraklat düğmesinin adı; hangi simge çiziliyorsa **o** söylenir. */
internal fun playPauseLabel(
    buffering: Boolean,
    hasEnded: Boolean,
    isPlaying: Boolean,
): String =
    when {
        buffering -> "Yükleniyor"
        hasEnded -> "Baştan oynat"
        isPlaying -> "Duraklat"
        else -> "Oynat"
    }

/** ±10 sn düğmesinin adı: eylem + sayı, düğmenin üstünde yazan sayıyla aynı. */
internal fun skipLabel(
    seconds: Int,
    forward: Boolean,
): String = if (forward) "$seconds saniye ileri" else "$seconds saniye geri"

/**
 * Taşıma düğmeleri **düğme**dir: `Role.Button`. `clickable` rol verilmedince TalkBack
 * düğmeyi "düğme" diye anons etmiyor, yalnız "çift dokunun" ipucunu veriyordu.
 */
internal fun transportRole(): Role = Role.Button

/**
 * Altyazı anahtarının **işaret durumu** (parity #18, `player-ui.md` #8).
 *
 * Anahtar bugüne kadar `IconButton`'dı: TalkBack altyazıların açık mı kapalı mı olduğunu
 * söylemiyordu, çünkü düğme ikili bir şey değil, sıradan bir eylem gibi duyuruluyordu.
 * `ToggleableState(true)` = işaretli (altyazı açık), `ToggleableState(false)` = işaretsiz.
 */
internal fun subtitleToggleableState(enabled: Boolean): ToggleableState = ToggleableState(enabled)

/** İşaretlenebilir altyazı anahtarının rolü: TalkBack "aç/kapa anahtarı" der. */
internal fun subtitleToggleRole(): Role = Role.Switch
