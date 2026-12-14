package dev.eytb

import dev.eytb.gate.ThumbnailQuality

/**
 * **Görünüm** (ticket 17) — tema, feed düzeni, thumbnail kalitesi, veri tasarrufu, altyazı.
 *
 * Neden ayrı sınıf: hub dosya yerine tek sahipli küçük dosya (ticket 64). Yazma tarafı
 * [AppContainer.store] (tek depo); burada ikinci bir ayar deposu yok.
 *
 * Oynatma için çözünürlük tavanı **burada değil** [AppContainer.streamHeightCap]'te: o
 * değer extractor kurulurken okunuyor, yani kutunun çekirdeğinde duruyor.
 */
internal class AppearanceHolder(private val c: AppContainer) {

    /** Dinamik renk opt-in; varsayılan kapalı (sıcak Cream Paper paleti). */
    fun dynamicColor(): Boolean = c.store.dynamicColor()

    fun saveDynamicColor(enabled: Boolean) {
        c.store.saveDynamicColor(enabled)
        c.bump()
    }

    /**
     * **Karanlık mod** (ticket 17, D11): `SYSTEM` / `LIGHT` / `DARK`, cihaz başına.
     * `revision` artırılıyor: `MainActivity` onu okuduğu için tema aynı karede yeniden kurulur
     * (yeniden başlatma istemez).
     */
    fun themeMode(): AppTheme = c.store.themeMode()

    fun saveThemeMode(mode: AppTheme) {
        c.store.saveThemeMode(mode)
        c.bump()
    }

    /** **Feed düzeni**: liste (varsayılan) veya ızgara. */
    fun feedLayout(): FeedLayout = c.store.feedLayout()

    fun saveFeedLayout(layout: FeedLayout) {
        c.store.saveFeedLayout(layout)
        c.bump()
    }

    /**
     * **Thumbnail kalitesi**. Yazma `bump()` çağırıyor ama feed'i **yeniden çekmiyor**:
     * `ChildFeed` artık `revision`'a değil allowlist değerine bağlı (risk R1), yalnız
     * kartlar yeniden çizilir — yani ağ turu yok, uçak modunda liste silinmez.
     */
    fun thumbnailQuality(): ThumbnailQuality = c.store.thumbnailQuality()

    fun saveThumbnailQuality(quality: ThumbnailQuality) {
        c.store.saveThumbnailQuality(quality)
        c.bump()
    }

    /** **Veri tasarrufu** (D12): açıkken oynatma tavanı 480p. Thumbnail'i ezmez. */
    fun dataSaver(): Boolean = c.store.dataSaver()

    fun saveDataSaver(enabled: Boolean) {
        c.store.saveDataSaver(enabled)
        c.bump()
    }

    /**
     * Altyazı **varsayılan açık** tercihi (ticket 16). Global anahtar (D9): dil tercihi
     * profilin kısıtı değil. Oynatıcı her yeni videoda bunu okur.
     */
    fun subtitleDefaultOn(): Boolean = c.store.subtitleDefaultOn()

    fun saveSubtitleDefaultOn(enabled: Boolean) {
        c.store.saveSubtitleDefaultOn(enabled)
        c.bump()
    }
}
