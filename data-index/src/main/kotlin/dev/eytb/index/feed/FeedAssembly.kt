/*
 * Kaynak: Flow (GPL-3.0), ui/screens/home/HomeFeedAssembly.kt (283 satır)
 * eytb'ye uyarlanmıştır: tek havuz (allowlist), sıralayıcı parametresi korundu,
 * kota karıştırıcısı / keşif / ilgili-video / abonelik kovaları çıkarıldı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.index.feed

import dev.eytb.gate.VideoSummary
import dev.eytb.policy.ChannelId
import java.time.Instant

/**
 * Akışın **bölmeleri** (lane). Flow'da beş kova vardı (abonelik/taze/keşif/hafıza/komşu);
 * bizde **tek havuz** var: allowlist'in yerel indeksi (ADR-0008). Bu yüzden bölmeler
 * "kaynak" değil, **kural çıktısı**:
 *
 * - [ranked] ana sıralama (kural 1 + 3 + 4 + 5),
 * - [resume] kural 2'nin ayırdığı yarıda kalanlar,
 * - [channelNames] kanal başına **bir kez** çözülmüş ad (Flow'un zenginleştiricisi ağdan
 *   ad+avatar çekiyordu; bizde ad yerel allowlist deposundan, avatar **yok**).
 *
 * Kırpma (target size) **yok**: sessiz kesme yasağı (ticket 29) — liste, indeksteki
 * bütün izinli videolar. Kaydırma `LazyVerticalGrid`'de, sayfalama yok.
 */
data class FeedLanes(
    val ranked: List<VideoSummary>,
    val resume: List<VideoSummary>,
    val channelNames: Map<ChannelId, String>,
    val metrics: RankMetrics,
)

/**
 * Ham havuzu akış bölmelerine çevirir.
 *
 * [rank] motorun ta kendisi, **parametre** olarak geçiyor — Flow'un aynı kararı:
 * *"rank is the engine call, passed in so the whole pipeline can be exercised without
 * one"*. Bizde bu, motorun (ve dolayısıyla ağın) boru hattından ayrı test edilebilmesi
 * demek; `FeedAssemblyTest` sahte bir sıralayıcıyla boru hattını koşuyor.
 *
 * Flow'un havuz süzgeçleri burada **tek** yerde: `filterValid` (shorts dışı) ve
 * [distinctById] (kanal kanal okunan kaynaklarda tekrar olabilir). Allowlist süzgeci
 * burada **değil**, [OfflineRanker.rank] içinde: onu iki yerde yazmak, birini unutma
 * riski demekti.
 *
 * @param nameOf kanal adı çözümü — `:app`'in yerel allowlist deposu. Ağ yok: bu bir
 *   `(ChannelId) -> String?` ve Flow'un `repository.enrichMissingChannelMetadata`
 *   çağrısının yerine geçen tek şey.
 */
fun buildHomeFeedLanes(
    pool: List<VideoSummary>,
    history: List<WatchSignal>,
    allowList: Set<ChannelId>,
    now: Instant,
    rank: (List<VideoSummary>, List<WatchSignal>, Set<ChannelId>, Instant) -> RankedFeed,
    nameOf: (ChannelId) -> String? = { null },
    config: RankConfig = RankConfig(),
): FeedLanes {
    val valid = pool.distinctById().filterValid()
    val outcome = rank(valid, history, allowList, now)
    return FeedLanes(
        ranked = outcome.ranked,
        resume = outcome.resume,
        channelNames = channelNamesOf(outcome.ranked + outcome.resume, nameOf),
        // Kural 5'in ölçüsü motorda hesaplanıyor; ilk ekran penceresi de orada.
        metrics = outcome.metrics.let { metrics ->
            if (metrics.firstScreenChannels.size <= config.firstScreen) {
                metrics
            } else {
                metrics.copy(firstScreenChannels = metrics.firstScreenChannels.take(config.firstScreen))
            }
        },
    )
}
