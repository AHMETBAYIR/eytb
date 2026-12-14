package dev.eytb

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dev.eytb.policy.ChannelId

/**
 * **Yerel arama indeksi** (ticket 06 · 26 · 29) — tarama sürücüsü ve sayaçları.
 *
 * Neden ayrı sınıf: hub dosya yerine tek sahipli küçük dosya (ticket 64). Veritabanı
 * bağlantısı **burada açılmıyor**: `indexDb` [AppContainer]'da tek örnek (sıfırlama onu
 * kapatıyor, arama yolu aynı dosyayı okuyor). İkinci bir bağlantı ikinci bir göç yolu olurdu.
 */
internal class IndexHolder(private val c: AppContainer) {

    /**
     * **Tam indeks taraması** (ticket 29) — açılışta ve kanal değişiminde çalışan sürücü.
     *
     * `content` alanı veriliyor, yani `GatedContentSource`: tarama da tek kapıdan geçer
     * (ADR-0001). Yeni bir içerik yolu **yok**.
     */
    private val sweeper: IndexSweeper by lazy {
        IndexSweeper(
            index = c.index,
            content = c.content,
            // RSS tazelik yolu: tek istek, extractor yok. Aynı `HttpFetcher` (HttpsFetcher).
            feed = dev.eytb.data.RssChannelFeed(c.fetcher),
            // **Bütün** profillerin birleşimi: indeks cihaz başına tek önbellek, arama
            // aktif profilin allowlist'iyle süzülüyor (ADR-0006).
            allowListed = { allProfileChannels() },
            nameOf = { id -> channelNameAnyProfile(id) },
            // Compose durumu ana thread'de yazılır; `revision` gibi bu da bir sürüm sayacı.
            onChanged = { c.mainHandler.post { sweepRevision++ } },
            // #60: ilk sayfanın aşamaları. `Process.getStartUptimeMillis()` süreç
            // başlangıcı (dex/class-init dahil), `uptimeMillis()` aynı saat tabanı.
            tally = dev.eytb.index.FirstPageTally(
                processStartMs = android.os.Process.getStartUptimeMillis(),
                clock = { android.os.SystemClock.uptimeMillis() },
                networkMs = { c.timedFetcher.elapsedMs },
            ),
        )
    }

    /** Tarama ilerlemesinin arayüz sürümü — ebeveyn ekranı bunu okur. */
    var sweepRevision: Int by mutableIntStateOf(0)
        private set

    /** Bütün profillerin allowlist birleşimi — tarama kapsamı. */
    private fun allProfileChannels(): Set<ChannelId> =
        c.store.profileIds().flatMapTo(HashSet()) { c.store.allowlistIds(it) }

    private fun channelNameAnyProfile(id: ChannelId): String? =
        c.store.channelName(id) ?: c.store.profileIds().firstNotNullOfOrNull { c.store.channelName(it, id) }

    /**
     * Ebeveyn ekranının tarama satırları — **aktif profilin** kanalları.
     *
     * Başka profilin kanalı indekste olabilir (indeks cihaz başına ortak), ama bu ekranda
     * görünmez: veli "benim çocuğumun kanalları" listesine bakar (ADR-0006).
     */
    fun sweeps(): List<dev.eytb.index.room.ChannelSweep> {
        val active = c.store.allowlistIds()
        return sweeper.sweeps().filter { it.channel in active }
    }

    /** İndeks sayaçları (arama ekranının alan altı satırı da bunu okur). */
    fun status(): dev.eytb.index.room.IndexStatus = c.index.status()

    /** Taramayı başlat; `force` = RSS/tazelik bütçesini yok say (ebeveyn "Yenile"). */
    fun start(force: Boolean = false) = sweeper.request(force)

    /** Veli "Durdur": sayfa sınırında durur, indeksteki satırlar ve imleç korunur. */
    fun cancel() = sweeper.cancel()

    /**
     * **İndeksi sıfırla** — yalnız türetilmiş veri (kanal satırları + videolar).
     *
     * Allowlist, bütçe, geçmiş, listeler **etkilenmez**: onlar başka dosyalarda ve
     * türetilmiş değil. Ürün yüzeyi yok; debug köprüsü "0'dan N'e" kanıtını tekrar
     * edilebilir kılmak için çağırıyor (`index-reset`).
     */
    fun reset() {
        c.index.forgetAll()
        c.bump()
        start()
    }

    /** **Debug köprüsü** için: taramayı çağıran thread'de koşar (sayısal kanıt beklemek için). */
    fun sweepBlocking(force: Boolean) = sweeper.sweepBlocking(force)

    /**
     * **Açılış taraması** (ticket 29) — [EytbApplication] kurulumdan sonra bir kez çağırır.
     *
     * Neden `init` içinde değil: `sweeper` alanı `init`'ten **sonra** tanımlı ve `by lazy`;
     * `init` içinden çağırmak `Lazy.getValue()` üzerinde NPE veriyor (cihazda ölçüldü —
     * uygulama açılmadan çöküyordu). Kurulum bittikten sonra çağırmak bu sıralamayı
     * belirsizlikten çıkarıyor.
     */
    fun startOnLaunch() {
        // Kanal allowlist'i boşsa hiçbir istek atılmaz (`IndexSweeper.sweepLocked` erken döner).
        start()
    }
}
