/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/theme/Theme.kt (ThemeVariant enum'u)
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.theme

/**
 * Bir paletin hangi varyantı. eytb v1 açık temayla çalışıyor; `DARK` palette dosyasında
 * duruyor (Flow'un kendi Cream Paper karanlık değerleri) ama arayüz onu seçmiyor.
 * `AMOLED` çıkarıldı: kapsamda karanlık mod yok.
 */
enum class ThemeVariant { LIGHT, DARK }
