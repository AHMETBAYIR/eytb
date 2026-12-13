package dev.eytb.index.room

import dev.eytb.gate.VideoSummary
import dev.eytb.policy.ChannelId

/**
 * **Akış havuzu** (ticket 35): yerel indeksten, allowlist'teki kanalların videoları.
 *
 * Tasarım kuralı arama yoluyla **aynı** (ADR-0003/ADR-0008): akışın kaynağı yereldir.
 * Bu dosyadaki hiçbir tip `ContentSource`, `HttpFetcher` ya da InnerTube görmez; tek
 * bağımlılık [IndexDao]. Sıralama da burada değil (`:data-index` içindeki
 * [dev.eytb.index.feed.OfflineRanker]) — burada yalnız **okuma** var.
 *
 * ## Allowlist iki katmanda
 *
 * 1. **Depoda yok.** Kanal allowlist'ten çıkınca satırları silinir
 *    ([RoomVideoSearchIndex.removeChannel]) — filtre unutulabilir, silinmiş satır
 *    unutulamaz.
 * 2. **Sorguda süzülür.** İndeks cihaz başına tektir, profillerin allowlist'i farklıdır
 *    (ADR-0006): `WHERE channel_id IN (:channelIds)`.
 *
 * Üçüncü katman sıralayıcıdır ([dev.eytb.index.feed.scopeToAllowList]) — aynı kümeyle
 * bir kez daha süzer, çünkü önbelleklenmiş bir havuz çağrıdan çağrıya taşınabilir.
 * Havuz **izin değildir**: oynatma yine kapıdan geçer (ADR-0001).
 */
class RoomFeedPool(private val dao: IndexDao) {

    /**
     * @param channelIds aktif profilin **izinli** kanalları (boş olamaz: `IN ()`
     *   SQLite'ta sözdizimi hatasıdır; boş allowlist çağrılmadan önce boş havuz döner).
     */
    fun pool(channelIds: Collection<ChannelId>): List<VideoSummary> {
        if (channelIds.isEmpty()) return emptyList()
        // Sıralı: aynı allowlist her zaman aynı SQL metnini üretsin (plan önbelleği,
        // testlerin deterministik olması — `VideoSearch` ile aynı gerekçe).
        val ids = channelIds.map { it.value }.sorted()
        return dao.feedPool(ids).map { it.toSummary() }
    }
}
