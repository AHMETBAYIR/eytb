package dev.eytb

import java.time.Instant

/**
 * **Feed** (ticket 13 · 35) — akış bölmeleri, sıralama sinyalleri ve "son ziyaret" damgası.
 *
 * Neden ayrı sınıf: hub dosya yerine tek sahipli küçük dosya (ticket 64). İndeks
 * bağlantısı (`indexDb`) ve ziyaret deposu [AppContainer]'da tek örnek; burada ikinci bir
 * bağlantı açılmıyor.
 *
 * ## Akış artık **yerel**: ağ yok (ADR-0008)
 *
 * Ticket 35'ten önce feed, kanal başına `latestUploads` ağ okumasıyla kuruluyordu.
 * Şimdi kaynak **yerel indeks** (`IndexDao.feedPool`): aynı allowlist, aynı video
 * kümesi, ama çevrimdışı çalışıyor ve sıralamanın girdisi olacak geçmiş/künye
 * verisi yerelde. Kaçınılmaz sonucu da kabul ediyoruz: indekste olmayan video
 * akışta yok — indeks kanal başına [dev.eytb.index.backfill.BackfillRules.DEFAULT_DEPTH]
 * derinliğinde ve taranması arka planda (`IndexSweeper`), "Yenile" onu tetikliyor.
 */
internal class FeedHolder(private val c: AppContainer) {

    /** Akış havuzu — yalnız **izinli** kanalların indekslenmiş videoları. */
    private val feedPool: dev.eytb.index.room.RoomFeedPool by lazy {
        dev.eytb.index.room.RoomFeedPool(c.indexDb.indexDao())
    }

    /** Sıralayıcı — durumsuz, ayarları varsayılan (`RankConfig`). */
    private val ranker = dev.eytb.index.feed.OfflineRanker()

    /**
     * **İzleme sinyalleri** — sıralayıcının geçmişten gördüğü tek şey.
     *
     * Sınıflandırma burada **yapılmıyor**: `%3–%90 yarıda kalan` ve `bitirilmiş`
     * tanımı `:playback`'te ([dev.eytb.playback.ContinueWatchingRule]) tek yerde duruyor;
     * burada yalnız satırdan sinyale eşleme var ([watchSignalOf]). İkinci bir yüzde
     * eşiği yazmak, şerit ile sıralayıcının aynı videoya farklı karar vermesi demekti.
     *
     * Satırlar **aktif profilin**: indeks cihaz başına ortak, geçmiş değil (ADR-0006).
     */
    fun watchSignals(): List<dev.eytb.index.feed.WatchSignal> =
        c.watch.rows().mapNotNull(::watchSignalOf)

    /**
     * **Akış bölmeleri** — boru hattı (Flow'un `buildHomeFeedLanes`'i) + bizim sıralayıcı.
     *
     * Tek kurulum noktası: arayüz de debug köprüsü de buradan okuyor, yoksa "ekranda
     * gördüğüm sıra ile raporladığım sıra aynı mı" sorusunun iki cevabı olurdu.
     *
     * Önbellek anahtarı allowlist + profil + geçmiş parmak izi + indeks satır sayısı
     * ([dev.eytb.index.feed.FeedCache.keyOf]); kanal çıkarıldığı an anahtar değişir, yani
     * "anında düşer" maddesi bir `filter` satırına değil **anahtarın kendisine** dayanıyor.
     *
     * **Ana thread'den çağırma:** içinde iki Room okuması var (havuz + indeks sayacı).
     * Çağıranlar bunu `Dispatchers.IO` içinde yapıyor ([dev.eytb.EytbRoot] `ChildFeed`,
     * debug köprüsünün `feed` op'unda ayrı thread).
     */
    fun feedLanes(useCache: Boolean = true): dev.eytb.index.feed.FeedLanes {
        val at = c.now()
        val channels = c.store.allowlistIds()
        val history = watchSignals()
        val key = dev.eytb.index.feed.FeedCache.keyOf(
            profile = c.store.activeProfileId().value,
            allowList = channels,
            history = history,
            indexVideoCount = c.indexer.status().videoCount,
        )
        if (useCache) dev.eytb.index.feed.FeedCache.get(key, at)?.let { return it }

        val lanes = dev.eytb.index.feed.buildHomeFeedLanes(
            pool = feedPool.pool(channels),
            history = history,
            allowList = channels,
            now = at,
            // Sıralayıcı **parametre**: boru hattı motorsuz test edilebilsin (Flow'un kararı).
            rank = ranker::rank,
            nameOf = { id -> c.store.channelName(id) },
        )
        if (useCache) dev.eytb.index.feed.FeedCache.put(key, lanes, at)
        return lanes
    }

    /**
     * **Son feed ziyareti** — aktif profilin (ticket 13). `null` = ilk ziyaret.
     *
     * Okuma ve yazma ayrı anlardır: arayüz bu değeri **oturum başında bir kez** okur
     * (bölümleme ondan türer) ve liste göründüğünde [markFeedVisited] ile yenisini yazar.
     * Tek bir alanı hem okuyup hem yazmak, "yeni" bölümünü yazıldığı anda yok ederdi.
     */
    fun lastFeedVisit(): Instant? = c.feedVisits.lastVisit(c.store.activeProfileId())

    /** Feed görüldü damgası. Arayüz yazar; diske giden yol çağıranda (IO) kalır. */
    fun markFeedVisited(at: Instant = c.now()) {
        c.feedVisits.markVisited(c.store.activeProfileId(), at)
    }

    /**
     * Damgayı **doğrudan** yazar / siler ([at] `null` = ilk ziyaret).
     *
     * Yalnız debug köprüsü kullanıyor: "çocuk dün bakmıştı" durumunu yeniden üretmek
     * için gün beklemek yerine damga geriye alınıyor. Üründe çağıran yok — arayüz yolu
     * [markFeedVisited] ("şimdi").
     */
    fun setLastFeedVisit(at: Instant?) {
        val profile = c.store.activeProfileId()
        if (at == null) c.feedVisits.forget(profile) else c.feedVisits.markVisited(profile, at)
    }
}
