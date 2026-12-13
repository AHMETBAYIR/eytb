/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/theme/FlowPalettes.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Flow'un palet çifti — **tek çifte indirildi**: sıcak "Cream Paper" (açık) ve Flow'un
 * `ThemeMode.DARK` bloğu (koyu). Hangisinin çizileceğine `AppTheme` karar verir (ticket 17:
 * sistem/açık/koyu); dinamik renk opt-in (`docs/design/v1-screens.md` §"Seçilen üslup: D").
 * Flow'un diğer 25 paleti, özel tema editörü ve `AMOLED` kapsam dışı olduğu için çıkarıldı;
 * **değerler** Flow'un kendi `CREAM_LIGHT` (`FlowPalettes.kt:717-748`) ve `DARK`
 * (`FlowPalettes.kt:36-45`) girdilerinden birebir alındı.
 */
object FlowPalettes {
    private val palettes: Map<ThemeMode, PalettePair> =
        mapOf(
            ThemeMode.DARK to
                PalettePair(
                    id = "flow-dark",
                    light =
                        PaletteSeed(
                            primary = Color(0xFF7F6157),
                            onPrimary = Color(0xFFFFFFFF),
                            secondary = Color(0xFFA1887F),
                            background = Color(0xFFFFFBF0),
                            surface = Color(0xFFF5F5DC),
                            onSurface = Color(0xFF3E2723),
                            onSurfaceVariant = Color(0xFF6D5C52),
                            outline = Color(0xFFDCD3BD),
                            error = Color(0xFFB3261E),
                        ),
                    // Flow `ThemeMode.DARK` karanlık bloğu (FlowPalettes.kt:36-45) — birebir.
                    // Referans görüntüdeki #1D1D1D yüzey bu değerden geliyor.
                    dark =
                        PaletteSeed(
                            primary = Color(0xFFFF0000),
                            onPrimary = Color(0xFFFFFFFF),
                            secondary = Color(0xFFAAAAAA),
                            background = Color(0xFF0F0F0F),
                            surface = Color(0xFF1D1D1D),
                            onSurface = Color(0xFFF4F4F4),
                            onSurfaceVariant = Color(0xFFB8B8B8),
                            outline = Color(0xFF343434),
                            error = Color(0xFFEF5350),
                        ),
                ),
            ThemeMode.CREAM_LIGHT to
                PalettePair(
                    id = "cream-paper",
                    light =
                        PaletteSeed(
                            primary = Color(0xFF7F6157),
                            onPrimary = Color(0xFFFFFFFF),
                            secondary = Color(0xFFA1887F),
                            background = Color(0xFFFFFBF0),
                            surface = Color(0xFFF5F5DC),
                            onSurface = Color(0xFF3E2723),
                            onSurfaceVariant = Color(0xFF6D5C52),
                            outline = Color(0xFFDCD3BD),
                            error = Color(0xFFB3261E),
                        ),
                    dark =
                        PaletteSeed(
                            primary = Color(0xFFD7B7A8),
                            onPrimary = Color(0xFF3B2620),
                            secondary = Color(0xFFBCAAA4),
                            background = Color(0xFF1A1712),
                            surface = Color(0xFF25211A),
                            onSurface = Color(0xFFF1EBDF),
                            onSurfaceVariant = Color(0xFFCFC4B3),
                            outline = Color(0xFF4A4336),
                            error = Color(0xFFFFB4AB),
                        ),
                ),
        )

    /** The palette behind [mode], or Cream Paper for a mode eytb does not ship. */
    fun forMode(mode: ThemeMode): PalettePair = palettes[mode] ?: default

    val default: PalettePair get() = palettes.getValue(ThemeMode.CREAM_LIGHT)
}
