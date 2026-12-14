package dev.eytb

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.theme.FlowFontFamily
import dev.eytb.ui.flow.ui.theme.FlowPalettes
import dev.eytb.ui.flow.ui.theme.ThemeMode
import dev.eytb.ui.flow.ui.theme.ThemeVariant
import dev.eytb.ui.flow.ui.theme.flowTypography
import dev.eytb.ui.flow.ui.theme.toColorScheme

/**
 * Üslup: **D — Flow**. Renk, tipografi ve şekiller Flow'dan **kopyalanmış** dosyalardan
 * geliyor (`app/src/main/kotlin/dev/eytb/ui/flow/`), elle yazılmış token'lardan değil:
 *
 * - Palet: `FlowPalettes.kt` → iki mod, ikisi de Flow'un kendi değerleri.
 * - Tipografi: `Type.kt` → `flowTypography(FlowFontFamily)`; `cardTitle` 16/20,
 *   `bodySmall` 12/16, `labelSmall` 11/16.
 * - Şekiller: Material varsayılanı; Flow shapes override etmiyor, yani `large` = **16 dp**
 *   (kart/thumbnail) ve `extraSmall` = **4 dp** (süre rozeti) — tasarımın istediği sayılar.
 *
 * ## Karanlık mod (ticket 17, D11)
 *
 * Üç mod, cihaz başına (`AppTheme`): `SYSTEM` sistemin gece modunu izler, `LIGHT`/`DARK` onu
 * ezer. Çözümleme tek satır: `theme.isDark(isSystemInDarkTheme())` — Flow'un
 * `resolveFlowThemeSlot` fikri, 26 paletli katalog ve `AMOLED` ekseni olmadan.
 *
 * İki palet, ikisi de Flow'dan:
 * - **Koyu** → `ThemeMode.DARK` koyu bloğu (yüzey `#1D1D1D`, birincil `#FF0000`). Bu, ürün
 *   sahibinin onayladığı referans ekranın paleti (`docs/design/reference/flow-player-settings.png`);
 *   cihaz gece modundayken görünen şey **değişmiyor**.
 * - **Açık** → `ThemeMode.CREAM_LIGHT` açık bloğu ("Cream Paper", sıcak kâğıt).
 *
 * **Dinamik renk opt-in.** Flow'da dinamik renk bir *mod*dur (`Theme.kt:219-226`), varsayılan
 * değil; burada da öyle: varsayılan paletler, ebeveyn modundaki "Görünüm" anahtarı açıksa ve
 * API ≥ 31 ise sistem paleti. Koyu varyantta `dynamicDarkColorScheme` (Flow `Theme.kt:222-224`),
 * yani sistem paleti de temanın karanlığını izler.
 */
@Composable
internal fun EytbTheme(
    theme: AppTheme,
    dynamicColor: Boolean,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val dark = theme.isDark(androidx.compose.foundation.isSystemInDarkTheme())
    val variant = if (dark) ThemeVariant.DARK else ThemeVariant.LIGHT

    val scheme =
        if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            val mode = if (dark) ThemeMode.DARK else ThemeMode.CREAM_LIGHT
            FlowPalettes.forMode(mode).colorsFor(variant).toColorScheme(variant)
        }

    MaterialTheme(
        colorScheme = scheme,
        typography = flowTypography(FlowFontFamily),
        content = content,
    )
}

/**
 * Ölçü sabitleri — ekranların ihtiyaç duyduğu birkaç karar tek yerde; her biri kaynağını taşır.
 * Bileşenlerin kendi ölçüleri kopyalanan dosyaların içinde (ör. `VideoCardDefaults.Inset`).
 */
internal object EytbMetrics {
    /** Yan boşluk: `FW MediaVideoCard.kt:34,41` → kopyada `VideoCardDefaults.Inset`. */
    val SideInset = 12.dp

    /** Dokunma hedefi: `docs/design/v1-screens.md` §0 — normal istemci yoğunluğu, 48 dp. */
    val TouchTarget = 48.dp

    /**
     * Yan gezinme rayının genişliği (ticket 38) — M3'ün `NavigationRail` konteyner ölçüsü ve
     * `NavigationRailItem`'in kendi genişliği; ticket'ın istediği 72–80 dp aralığının içi.
     * Bir öğe rayın **tam** genişliğini kaplıyor (80 × ≥56 dp), yani rayın "kompakt" olması
     * dokunma hedefini [TouchTarget]'ın altına indirmiyor.
     */
    val NavigationRailWidth = 80.dp

    /** Kontrol katmanı 3 sn sonra kaybolur — `FW PlayerControlsAutoHideEffects.kt:9`. */
    const val ControlsAutoHideMs = 3_000L

    /** Oynatıcı yüzeyi: siyah (`docs/design/v1-screens.md` Ek: "Tam ekran, siyah"). */
    val PlayerSurface = Color(0xFF000000)
}
