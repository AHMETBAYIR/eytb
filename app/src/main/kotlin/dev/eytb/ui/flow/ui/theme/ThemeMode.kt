/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/theme/Theme.kt (ThemeMode enum'u)
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.theme

/**
 * Flow'un tema modu. eytb v1 **tek** palet gönderiyor (Cream Paper); katalog, tema seçici
 * ve diğer 25 palet kapsam dışı olduğu için enum iki değere indirildi.
 *
 * `CREAM_LIGHT` adı Flow'daki kayıtlı seçimin karşılığıdır (`FlowPalettes.kt:717`):
 * sıcak "Cream Paper" paleti.
 */
enum class ThemeMode {
    /** Flow varsayılanı — eytb'de kullanılmıyor, yalnızca `forMode` geri düşüşü için. */
    DARK,

    /** Sıcak kâğıt paleti — eytb'nin varsayılanı. */
    CREAM_LIGHT,
}
