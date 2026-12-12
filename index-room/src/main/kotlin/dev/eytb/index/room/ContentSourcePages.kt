package dev.eytb.index.room

import dev.eytb.gate.ContentSource
import dev.eytb.gate.UploadsCursor
import dev.eytb.gate.UploadsPage
import dev.eytb.gate.VideoSummary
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
) : BackfillPages {

    override fun fetch(channel: ChannelId, cursor: UploadsCursor?): UploadsPage =
        source.channelUploads(channel, cursor)

    override fun knownAmong(videoIds: List<String>): Set<String> = index.knownAmong(videoIds)

    override fun store(channel: ChannelId, items: List<VideoSummary>): Int = index.store(channel, items)
}
