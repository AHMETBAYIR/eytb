package dev.eytb.gate

import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import dev.eytb.policy.PolicyDecision
import dev.eytb.policy.PolicyEngine
import dev.eytb.policy.VideoId

/**
 * **İçerik kapısı** — `ContentSource`'un üstünde bir decorator (ADR-0001).
 *
 * Kural tek cümle: kanalı **kanal allowlist**'te olmayan bir video hiçbir yoldan
 * oynanamaz. Oynatılamaz demek, oynatılabilir adresin çağırana **hiç verilmemesi**
 * demektir — arayüzde gizlemek yetmez.
 *
 * Fail-closed: karar verilemeyen her durumda ret.
 */
class GatedContentSource(
    private val delegate: ContentSource,
    private val engine: PolicyEngine,
) : ContentSource {

    override fun channelUploads(channel: ChannelId, cursor: UploadsCursor?): UploadsPage {
        // Allowlist dışı kanal için kaynağa hiç gitmiyoruz: ağ isteği bile yok.
        if (!isAllowed(channel)) return UploadsPage(emptyList(), next = null)

        val page = delegate.channelUploads(channel, cursor)

        // Savunmacı filtre: kanal akışı başka kanalların önerilerini karıştırabilir;
        // tek bir satır bile sızmamalı.
        return page.copy(items = page.items.filter { isAllowed(it.channelId) })
    }

    override fun latestUploads(channel: ChannelId, max: Int): List<VideoSummary> {
        if (!isAllowed(channel)) return emptyList()
        return delegate.latestUploads(channel, max).filter { isAllowed(it.channelId) }
    }

    override fun streams(video: VideoId): VideoStreams {
        // Kanal kimliği ancak kaynaktan öğrenilebilir; bu yüzden burada bir çağrı
        // kaçınılmaz. Kritik olan, adresin karardan önce çağırana verilmemesi.
        val streams = delegate.streams(video)

        return when (val decision = engine.decide(video, streams.channelId)) {
            is PolicyDecision.Allowed -> streams
            is PolicyDecision.Denied -> throw ContentDenied(video, decision.reason)
        }
    }

    override fun related(video: VideoId): List<VideoSummary> =
        delegate.related(video).filter { isAllowed(it.channelId) }

    /** Ebeveyn modu: kanal çözmek izinli. Çocuk modu bu yolu çağırmaz. */
    override fun resolveChannel(handleOrUrl: String): ChannelSummary? =
        delegate.resolveChannel(handleOrUrl)

    /** Ebeveyn modu: kanal aramak izinli. */
    override fun searchChannels(query: String): List<ChannelSummary> =
        delegate.searchChannels(query)

    private fun isAllowed(channel: ChannelId): Boolean =
        engine.decideChannel(channel) is PolicyDecision.Allowed
}

/** Kapının reddi. Gerekçeyi taşır ki kullanıcıya "neden" anlatılabilsin. */
class ContentDenied(
    val video: VideoId,
    val reason: DenyReason,
) : RuntimeException("video $video reddedildi: $reason")
