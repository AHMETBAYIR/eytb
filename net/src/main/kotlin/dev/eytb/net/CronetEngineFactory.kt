package dev.eytb.net

import android.content.Context
import org.chromium.net.CronetEngine

/**
 * Süreç ömürlü tek Cronet motoru.
 *
 * Tek örnek olması tesadüf değil: motor kendi bağlantı havuzunu, DNS önbelleğini ve
 * QUIC oturumlarını taşır. Her istekte yeni motor kurmak, kazandığımız her şeyi
 * (bağlantı yeniden kullanımı, 0-RTT) çöpe atar ve native kaynak sızdırır.
 */
object CronetEngineFactory {

    @Volatile
    private var engine: CronetEngine? = null

    /**
     * @param userAgent uygulamanın kendi kimliği. Chrome taklidi **değil**: extractor
     *   zaten istek başına kendi başlıklarını veriyor, buradaki UA yalnızca
     *   googlevideo medya isteklerinde görünür (bkz. ADR-0002 kontenjans notu).
     */
    fun get(context: Context, userAgent: String = DEFAULT_USER_AGENT): CronetEngine =
        engine ?: synchronized(this) {
            engine ?: CronetEngine.Builder(context.applicationContext)
                .enableHttp2(true)
                // QUIC/HTTP-3: asıl kazanç burada. googlevideo QUIC sunuyor; kayıplı
                // mobil ağda TCP baş açma (head-of-line) takılmasını azaltıyor.
                .enableQuic(true)
                .enableBrotli(true)
                .setUserAgent(userAgent)
                .build()
                .also { engine = it }
        }

    const val DEFAULT_USER_AGENT = "eytb/0.1 (Android)"
}
