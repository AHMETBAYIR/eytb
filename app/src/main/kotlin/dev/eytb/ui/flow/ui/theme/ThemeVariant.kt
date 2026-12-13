/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/theme/Theme.kt (ThemeVariant enum'u)
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.theme

/**
 * Bir paletin hangi varyantı. eytb iki varyantı da çiziyor (ticket 17): hangisinin
 * seçildiğine `AppTheme` karar verir (`SYSTEM` sistemin gece modunu izler).
 * `AMOLED` çıkarıldı: ayrı bir siyah merdiven eytb'nin kapsamında yok.
 */
enum class ThemeVariant { LIGHT, DARK }
