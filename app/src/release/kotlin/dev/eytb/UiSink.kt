package dev.eytb

import android.app.Activity

/**
 * **Release stub'ı** — `op ui` release'te yok, dolayısıyla ekran adını ve etkinliği tutan
 * hiçbir şey de yok: burada ne bir alan ne bir referans var.
 *
 * Neden aynı adla iki dosya: `app/src/main` içindeki [EytbRoot] iki varyantta da derleniyor
 * ve orada `UiSink` çağrılıyor. Debug sürümü gerçek referansı tutar; bu stub çağrıları
 * **yutar**. Aynı desen `Offline` için de kullanılıyor (`OfflineReleaseTest`).
 */
internal object UiSink {

    fun setScreen(value: String) = Unit

    fun screen(): String = "?"

    fun attach(activity: Activity) = Unit

    fun activity(): Activity? = null
}
