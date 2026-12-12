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
 *
 * ## İki kurucu: sabit motor ve motor tedarikçisi
 *
 * `AllowList` bir **snapshot** (`:policy/Types.kt`) ve `PolicyEngine` onu kurucuda alıyor.
 * Uzun yaşayan tek bir motor örneği, allowlist değişikliğini **görmez**: ebeveynin
 * kaldırdığı kanal oynamaya devam eder. Bu yüzden üretim yolu
 * [GatedContentSource]`(delegate, engineProvider)` kurucusunu kullanır: motor **her
 * kararda yeniden okunur**, dolayısıyla allowlist değişikliği bir sonraki `streams()`/
 * `latestUploads()` çağrısında **anında** etkilidir — süreç yeniden başlatmak gerekmez.
 * Sabit motor alan kurucu testler ve ömrü boyunca tek ayarla çalışan yollar içindir.
 *
 * Aynı tuzağın indirme tarafındaki ikizi: `download/.../LocalPlaybackGate.kt`
 * ("Neden `engine: () -> PolicyEngine`"). İki dosya aynı gerekçeyi taşır; biri
 * değişirse diğeri de okunmalı.
 */
class GatedContentSource private constructor(
    private val delegate: ContentSource,
    private val engine: PolicyEngine?,
    private val engineProvider: (() -> PolicyEngine)?,
) : ContentSource {

    /** Sabit motor: kurulumdan sonra politika değişmiyorsa (testler, tek ayarlı yollar). */
    constructor(delegate: ContentSource, engine: PolicyEngine) : this(delegate, engine, null)

    /**
     * Üretim yolu: politika **her kararda** yeniden okunur (yukarıdaki KDoc).
     * Tedarikçi ucuz olmalı — motor kurmak yalnızca birkaç nesne ayırmaktır, ağ yok.
     */
    constructor(delegate: ContentSource, engineProvider: () -> PolicyEngine) :
        this(delegate, null, engineProvider)

    private fun policy(): PolicyEngine = engineProvider?.invoke() ?: requireNotNull(engine) {
        "GatedContentSource: motor ya da tedarikçi verilmeli"
    }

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

        return when (val decision = policy().decide(video, streams.channelId)) {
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
        policy().decideChannel(channel) is PolicyDecision.Allowed
}

/** Kapının reddi. Gerekçeyi taşır ki kullanıcıya "neden" anlatılabilsin. */
class ContentDenied(
    val video: VideoId,
    val reason: DenyReason,
) : RuntimeException("video $video reddedildi: $reason")
