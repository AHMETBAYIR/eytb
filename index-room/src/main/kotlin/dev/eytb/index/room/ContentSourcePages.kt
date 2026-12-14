package dev.eytb.index.room

import dev.eytb.gate.ContentSource
import dev.eytb.gate.UploadsCursor
import dev.eytb.gate.UploadsPage
import dev.eytb.gate.VideoSummary
import dev.eytb.index.FirstPageTally
import dev.eytb.index.backfill.BackfillPages
import dev.eytb.policy.ChannelId

/**
 * [BackfillPages] portunun gerçek adaptörü: sayfalar **[içerik kapısı]**ndan çekilir.
 *
 * `source` **`GatedContentSource` olmalıdır** (ADR-0001): doldurma da kapıdan geçer,
 * böylece allowlist dışı bir kanalın sayfası — bir hata olsa bile — indekse yazılamaz.
 * `GatedContentSource.channelUploads` ayrıca sayfa öğelerini allowlist'e göre süzer;
 * [RoomVideoSearchIndex.store] ikinci kez kanal uyuşmazlığını ayıklar.
 *
 * Yazma yolu Room'daki indekse gider; adaptör bilinçli olarak ince: karar mantığı
 * [dev.eytb.index.backfill.BackfillRules] ve [RoomVideoSearchIndex] içinde.
 */
class ContentSourcePages(
    private val source: ContentSource,
    private val index: RoomVideoSearchIndex,
    /**
     * #60: **ilk** sayfanın aşama damgaları. `null` = ölçüm yok.
     *
     * Damgalar burada, çünkü ağ/parse sınırı tam [fetch]'in içinde: `:app` süreyi
     * göremez, `BackfillRunner` ise ağ bilmez. Ölçüm kendi kendini kapatıyor
     * ([FirstPageTally.running]), yani sonraki sayfalarda nanoTime bile okunmaz.
     */
    private val tally: FirstPageTally? = null,
) : BackfillPages {

    override fun fetch(channel: ChannelId, cursor: UploadsCursor?): UploadsPage {
        tally?.toFetch()
        return source.channelUploads(channel, cursor)
    }

    override fun knownAmong(videoIds: List<String>): Set<String> {
        // Sayfa yazımının ilk yarısı: ağ bitti, DB başlıyor.
        tally?.toUpsert()
        return index.knownAmong(videoIds)
    }

    override fun store(channel: ChannelId, items: List<VideoSummary>): Int {
        tally?.toUpsert()
        return index.store(channel, items)
    }
}
