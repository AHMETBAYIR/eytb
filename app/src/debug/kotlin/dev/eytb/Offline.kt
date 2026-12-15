package dev.eytb

import dev.eytb.data.HttpFetcher
import dev.eytb.data.HttpResult
import dev.eytb.download.RangeHttp
import dev.eytb.download.RangeHttpResponse
import dev.eytb.gate.ByteRange
import java.net.URL
import java.net.UnknownHostException

/**
 * **DEBUG ONLY — bu dosya `app/src/debug` altında; release'te hiç derlenmez.**
 * Release'nin aynı adlı nesnesi (`app/src/release/kotlin/dev/eytb/Offline.kt`) bayrağı
 * **sabit `false`** tutar, ağ katmanına hiçbir sarmalayıcı koymaz.
 *
 * Uygulama içi çevrimdışı bayrağı (ticket 46). Varlık sebebi somut bir kaza: çevrimdışı
 * davranışı test etmenin eski yolu **uçak moduydu** ve ajanın kendi model bağlantısı da
 * ağdan geçtiği için radyoyu kapatmak ajanı iki kez öldürdü, üstelik uçak modu açık kaldı
 * ve "ağ bozuk" diye yanlış teşhis kondu (`AGENTS.md`: cihaz ayarlarına dokunulmaz).
 *
 * Bu bayrak **yalnız süreç belleğinde** yaşar: hiçbir yere yazılmaz, hiçbir yerden okunmaz.
 * Süreç ölürse bayrak ölür — bilinçli. Kalıcı olsaydı açık unutulan bir bayrak, uçak
 * modunun düştüğü tuzağın aynısına düşerdi: "ağ bozuk" sanılırdı.
 *
 * Neden `fetcher`/`rangeHttp` sarmalayıcı döndürüyor: bayrak ağ katmanının **içinde**
 * değil, önünde duruyor. `on` iken istek hiç kurulmaz — `HttpsFetcher`'ın 20 sn'lik
 * bağlantı zaman aşımı beklenmez, anında `UnknownHostException` çıkar. Böylece test
 * saniyeler sürer, dakikalar değil; ve sahte fetcher sayacı "ağa hiç çıkılmadı"yı sayıyla
 * kanıtlar.
 */
internal object Offline {

    /**
     * Bayrak. `@Volatile`: köprü ayrı bir iş parçacığından yazabilir, ağ çağrıları da
     * başka iş parçacıklarında okur.
     */
    @Volatile
    var enabled: Boolean = false

    /** Extractor + RSS yolunun taşıyıcısı (tek içerik yolu) bayrağın arkasına alınır. */
    fun fetcher(delegate: HttpFetcher): HttpFetcher = object : HttpFetcher {
        override fun execute(
            method: String,
            url: String,
            headers: Map<String, List<String>>,
            body: ByteArray?,
        ): HttpResult {
            if (enabled) throw offlineError(url)
            return delegate.execute(method, url, headers, body)
        }
    }

    /** İndirme hattı (`RangeHttp`). Aynı bayrak, aynı anında hata. */
    fun rangeHttp(delegate: RangeHttp): RangeHttp = object : RangeHttp {
        override fun get(url: String, range: ByteRange): RangeHttpResponse {
            if (enabled) throw offlineError(url)
            return delegate.get(url, range)
        }

        // İptal **uçuştaki bağlantıyı** keser. Lambda sarmalayıcı bu çağrıyı delege etmiyordu:
        // cihazda ölçüldü, iptal 24 s (30 s okuma zaman aşımı) bekliyordu. Release'te sarmalayıcı
        // hiç yok (`rangeHttp(delegate) = delegate`); fark yalnız debug'daydı ve cihaz testi
        // debug'la yapılıyor.
        override fun disconnect() = delegate.disconnect()
    }

    /**
     * Gerçekçi hata: cihazda çevrimdışıyken `HttpURLConnection`ın ürettiği tip ve metin.
     * Uydurma bir tip seçilseydi arayüzün hata eşlemesi (IOException ailesi) test
     * edilmezdi.
     */
    private fun offlineError(url: String): UnknownHostException {
        val host = runCatching { URL(url).host }.getOrNull() ?: url
        return UnknownHostException(
            "Unable to resolve host \"$host\": No address associated with hostname (eytb debug offline)",
        )
    }
}
