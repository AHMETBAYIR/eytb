package dev.eytb

import dev.eytb.data.HttpFetcher
import dev.eytb.download.RangeHttp

/**
 * Release'te **çevrimdışı bayrağı yok**: bu aynı adlı nesne `debug` varyantındaki
 * `Offline` ile **imza aynı** olmak zorunda (aynı desen: `ParentSeed`), ama gövdesi boş.
 *
 * - [enabled] `val` ve **her zaman `false`**: yazacak bir yol yok, dolayısıyla bir setter
 *   aranıp bulunamaz. `var` olsaydı release'te de bir bayrak olurdu.
 * - [fetcher] ve [rangeHttp] sarmalayıcı **koymaz**: ağ yolu release'te bir kat daha
 *   derinleşmez, tek satırlık geçiş.
 *
 * Köprü (`dev.eytb.debug.DebugBridge`) yalnız `debug` kaynak setinde derlendiği için
 * release APK'sında `offline` op'u, receiver'ı ve `dump`ı hiç yoktur.
 */
internal object Offline {

    /** Hiçbir koşulda `true` olmaz — release'te bayrak kavramı yok. */
    val enabled: Boolean = false

    fun fetcher(delegate: HttpFetcher): HttpFetcher = delegate

    fun rangeHttp(delegate: RangeHttp): RangeHttp = delegate
}
