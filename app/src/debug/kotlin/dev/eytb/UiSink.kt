package dev.eytb

import android.app.Activity
import java.lang.ref.WeakReference

/**
 * **DEBUG ONLY** — release'te aynı adlı stub var (`app/src/release/kotlin/dev/eytb/UiSink.kt`).
 *
 * Ajan köprüsünün `op ui` op'u iki şeyi bilmek zorunda: (1) **hangi durak** açık, (2) hangi
 * `Activity`'nin semantik ağacı okunacak. İkisi de tahmin edilmez: [EytbRoot] her rota
 * değişiminde buraya **uygulamanın kendi** `Screen` değerini yazar, kompozisyon da etkinliği
 * bağlar (ticket 61).
 *
 * Neden `WeakReference`: bu nesne süreç ömürlüdür, etkinlik ise değil. Güçlü referans
 * tutmak, döndürme/yeniden kurulumda eski `Activity`'yi (ve tüm ağacını) sızdırırdı.
 * Referans ölüyse köprü "arayüz yok" der — eski bir ağaçtan **yanlış** cevap vermez.
 */
internal object UiSink {

    @Volatile
    private var name: String = "?"

    @Volatile
    private var activityRef: WeakReference<Activity>? = null

    fun setScreen(value: String) {
        name = value
    }

    /** Açık durağın kısa adı (`feed`, `indirilenler`, …); hiç yazılmadıysa `?`. */
    fun screen(): String = name

    fun attach(activity: Activity) {
        val current = activityRef?.get()
        if (current !== activity) activityRef = WeakReference(activity)
    }

    fun activity(): Activity? = activityRef?.get()
}
