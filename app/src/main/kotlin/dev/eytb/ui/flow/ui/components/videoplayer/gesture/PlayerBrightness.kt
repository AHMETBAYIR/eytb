/*
 * Kaynak: Flow (GPL-3.0), ui/screens/player/effects/PlayerVolumeBrightnessEffects.kt
 * (`PlayerBrightnessRestoreEffect`) + `ui/screens/player/effects/PlayerWindowEffects.kt`
 * (tam ekrandan çıkışta `BRIGHTNESS_OVERRIDE_NONE`)
 * eytb'ye uyarlanmıştır: Android'e dokunmayan arayüz + tek pencere uyarlaması.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.gesture

import android.app.Activity

/**
 * `WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE` — **-1** "bu pencere parlaklığa karışmıyor,
 * sistem uygulasın" demek.
 *
 * Android sabiti yerine burada durmasının sebebi: `:app`'in JVM testi sözleşmeyi (oto = negatif)
 * Android'e dokunmadan okuyabilsin; değer Android'inkiyle **aynı** (test bunu `WindowManager`
 * sabitine karşı doğruluyor).
 */
internal const val BRIGHTNESS_OVERRIDE_NONE = -1f

/**
 * Pencerenin `screenBrightness` değerinin **tek** okuma/yazma yeri.
 *
 * Neden tek yer: parlaklık pencereye yazılır, uygulama da **tek penceredir** — yazılıp geri
 * verilmezse oynatıcıdan çıkan çocuğun ana ekranı (ve veli PIN ekranı) kısık kalıyordu
 * (denetim `player-ui.md` #4). O yüzden yazma da, geri verme de ([restore]) buradan geçer.
 */
internal interface WindowBrightness {
    /** O andaki pencere değeri; `-1` (ya da hiç yazılmamış) = **otomatik**. */
    fun read(): Float

    /** Ham seviye yaz: `0..1` = sabit parlaklık, `-1` = otomatik. */
    fun write(level: Float)

    /** Oynatıcıdan çıkış: pencereyi parlaklık işine **sokmayı bırak**. */
    fun restore() {
        write(BRIGHTNESS_OVERRIDE_NONE)
    }
}

/** [WindowBrightness]'ın gerçek uyarlaması: etkinliğin penceresi (`null` = yazacak pencere yok). */
internal class ActivityWindowBrightness(
    private val activity: Activity?,
) : WindowBrightness {
    override fun read(): Float =
        runCatching { activity?.window?.attributes?.screenBrightness }.getOrNull() ?: BRIGHTNESS_OVERRIDE_NONE

    override fun write(level: Float) {
        runCatching {
            activity?.window?.let { window ->
                val layoutParams = window.attributes
                layoutParams.screenBrightness = level
                window.attributes = layoutParams
            }
        }
    }
}
