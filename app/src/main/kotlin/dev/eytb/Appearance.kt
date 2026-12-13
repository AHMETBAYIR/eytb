/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/theme/Theme.kt (`resolveFlowThemeSlot`, 246-260)
 * eytb'ye uyarlanmıştır: 26 paletli katalog, `AMOLED`, `CustomTheme`,
 * `systemLightThemeMode`/`systemDarkThemeMode` eksenleri çıkarıldı; iki değerli varyant
 * (`ThemeVariant`) + üç değerli tema modu kaldı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb

import androidx.compose.runtime.staticCompositionLocalOf
import dev.eytb.gate.ThumbnailQuality

/**
 * **Görünüm tercihleri** (ticket 17) — hepsi **cihaz başına**, profil başına değil.
 *
 * Gerekçe (D11): tema, profil seçiminden **önce** çizilmek zorunda (ADR-0006 açılışta profil
 * seçimi istiyor), karanlık mod PIN kapısını/ebeveyn ekranını/oynatıcıyı da kapsar ve
 * thumbnail/veri tasarrufu bir bant genişliği–cihaz meselesidir, çocuk meselesi değil. Bugüne
 * kadarki tek görünüm anahtarı (`dynamic_color`) da zaten cihaz başındaydı; dördünü başka
 * yere koymak iki ayrı kural üretirdi.
 *
 * Hepsi `ParentStore` (dosya `eytb_parent`) içinde durur — **çocuk modunda değiştirilemez**,
 * yüzeyi yalnız ebeveyn ekranı (PIN arkasında).
 */

/**
 * Karanlık mod: `SYSTEM` / `LIGHT` / `DARK`.
 *
 * Flow'un çözümleme **fikri** (`resolveFlowThemeSlot`): `SYSTEM` ise sistemin karanlığına bak,
 * değilse seçilen. Kodu alınmadı: orada palet kataloğu, `AMOLED` ve iki ayrı "sistemde hangi
 * palet" ekseni var; bizde tek palet çifti ve tek eksen var.
 */
enum class AppTheme {
    SYSTEM,
    LIGHT,
    DARK,
    ;

    /** Bu modda, sistem [systemInDark] iken koyu varyant çizilir mi? */
    fun isDark(systemInDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemInDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        /**
         * Depodan gelen ham metni çözer. Bilinmeyen/bozuk değer **`SYSTEM`**'e düşer: sistem
         * ayarından kopmak, sessiz bir görünüm değişikliği olurdu.
         */
        fun fromName(name: String?): AppTheme = entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

/**
 * Feed düzeni. **Varsayılan `LIST`** (ticket 17) ve **normal istemci yoğunluğunda** —
 * çocuk için büyütülmüş dokunma hedefi ya da dev metin yok (spec §"Yoğunluk kuralı").
 *
 * **Sütun sayısı** (ticket 34) bu tercihin kendisinde değil, ölçülen genişlikte:
 * `ui/flow/ui/components/FeedGridLayout.kt` (`feedGridLayoutFor`).
 *
 * - `LIST` → **otomatik**: dar/dikey pencerede tek sütun (bugünkü liste), geniş pencerede
 *   sığdığı kadar sütun (2–3). Ürün sahibinin "yatayda ızgara" isteği varsayılan seçenekte
 *   teslim olsun diye otomatik dal burada.
 * - `GRID` → **sabit iki sütun**, her genişlikte (ticket 17'nin cihazda doğrulanmış
 *   davranışı). Kullanıcı tercihi varsa sabit sütun — Flow'un `columnPreference` dalı.
 */
enum class FeedLayout {
    LIST,
    GRID,
    ;

    companion object {
        /** Bilinmeyen/bozuk değer **`LIST`**'e düşer: tek sütun her genişlikte okunur. */
        fun fromName(name: String?): FeedLayout = entries.firstOrNull { it.name == name } ?: LIST
    }
}

/**
 * **Veri tasarrufu** açıkken video parçası tavanı (D12). Bugünkü genel tavan 720p
 * (`:data-extractor/TrackSelector.MAX_VIDEO_HEIGHT`); veri tasarrufu onu 480p'ye indirir.
 *
 * Thumbnail kalitesini **ezmez**: iki ayrı anahtar, gizli bağ yok (ticket 17).
 */
const val DataSaverMaxHeight: Int = 480

/** Veri tasarrufu kapalıyken tavan — `TrackSelector.MAX_VIDEO_HEIGHT` ile aynı sayı. */
const val DefaultMaxHeight: Int = 720

/**
 * Thumbnail kalitesi, ağacın her yerinde okunabilen tek değer.
 *
 * Neden `CompositionLocal`: kart bileşenleri (`ui/flow/…/card/…`) Flow'dan **kopyalanmış**
 * imzalara sahip ve her çağrı yerine (`EytbRoot`, `ChannelsTab`, `HistoryTab`,
 * `PlaylistDetailRoute`, `ContinueWatchingShelf`) bir parametre eklemek, kopya dosyaların
 * imzasını beş yerde değiştirmek demekti. Varsayılan `HIGH` = bugünkü davranış, yani
 * sağlayıcı olmadan da kartlar aynı görseli ister.
 */
val LocalThumbnailQuality = staticCompositionLocalOf { ThumbnailQuality.HIGH }
