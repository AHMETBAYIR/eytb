package dev.eytb

import dev.eytb.data.HttpFetcher
import dev.eytb.data.HttpResult
import java.util.concurrent.atomic.AtomicLong

/**
 * #60 — ağ süresini **kümülatif** sayan sarmalayıcı.
 *
 * Neden gerekli: ilk indeks sayfası iki istek atıyor (kanal künyesi + videolar sekmesi),
 * ve `≈4 600 ms`'in ne kadarı ağdaysa geri kalanı parse'tır. İkisi aynı çağrı yığınının
 * içinde olduğu için profiler olmadan ayrılmıyor; fetcher'a bir `nanoTime` çifti
 * ekleyerek ayrılıyor (`docs/research/architecture-options.md` §3'te bu bölünme
 * **ölçülmedi** yazıyordu).
 *
 * Sayaç **kümülatif**: `FirstPageTally` iki damga arasındaki farkı alıyor, yani RSS
 * isteği gibi hazırlık aşamasındaki ağ da ağ payına karışmıyor (fetch damgasında sıfır
 * kabul edilir).
 */
internal class TimedFetcher(private val delegate: HttpFetcher) : HttpFetcher {

    private val nanos = AtomicLong()

    /** Şimdiye kadar ağda geçen toplam süre. */
    val elapsedMs: Long get() = nanos.get() / 1_000_000L

    override fun execute(
        method: String,
        url: String,
        headers: Map<String, List<String>>,
        body: ByteArray?,
    ): HttpResult {
        val started = System.nanoTime()
        try {
            return delegate.execute(method, url, headers, body)
        } finally {
            // `finally`: hata yolu da süre sayar (zaman aşımı bir ağ maliyetidir).
            nanos.addAndGet(System.nanoTime() - started)
        }
    }
}
