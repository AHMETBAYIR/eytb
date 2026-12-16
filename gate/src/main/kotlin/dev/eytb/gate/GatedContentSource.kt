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
 *
 * ## Denetim kaydı (ticket 18)
 *
 * Ret, isteğe bağlı bir [DenialRecorder] ile **bildirilir** ([denial]) — karar aynı kalır:
 * yazıcı fırlatsa bile aşağıdaki `ContentDenied` fırlar. Kayıt yalnız
 * [streams]'te, yani **gerçek bir içerik denemesinde** yazılır; [listed] (liste süzgeci)
 * her karede onlarca kez çağrıldığı için oraya kayıt koymak denetim kaydını kullanılmaz
 * hâle getirirdi. Süzgecin reddi deneme değil, satır görünürlüğüdür.
 */
class GatedContentSource private constructor(
    private val delegate: ContentSource,
    private val engine: PolicyEngine?,
    private val engineProvider: (() -> PolicyEngine)?,
    private val denial: DenialRecorder,
    private val playlistFilter: PlaylistFilterSink,
) : ContentSource {

    /** Sabit motor: kurulumdan sonra politika değişmiyorsa (testler, tek ayarlı yollar). */
    constructor(
        delegate: ContentSource,
        engine: PolicyEngine,
        denial: DenialRecorder = DenialRecorder.NONE,
        playlistFilter: PlaylistFilterSink = PlaylistFilterSink.NONE,
    ) : this(delegate, engine, null, denial, playlistFilter)

    /**
     * Üretim yolu: politika **her kararda** yeniden okunur (yukarıdaki KDoc).
     * Tedarikçi ucuz olmalı — motor kurmak yalnızca birkaç nesne ayırmaktır, ağ yok.
     */
    constructor(
        delegate: ContentSource,
        engineProvider: () -> PolicyEngine,
        denial: DenialRecorder = DenialRecorder.NONE,
        playlistFilter: PlaylistFilterSink = PlaylistFilterSink.NONE,
    ) : this(delegate, null, engineProvider, denial, playlistFilter)

    private fun policy(): PolicyEngine = engineProvider?.invoke() ?: requireNotNull(engine) {
        "GatedContentSource: motor ya da tedarikçi verilmeli"
    }

    override fun channelUploads(channel: ChannelId, cursor: UploadsCursor?): UploadsPage {
        // Allowlist dışı kanal için kaynağa hiç gitmiyoruz: ağ isteği bile yok.
        if (!listed(channel)) return UploadsPage(emptyList(), next = null)

        val page = delegate.channelUploads(channel, cursor)

        // Savunmacı filtre: kanal akışı başka kanalların önerilerini karıştırabilir;
        // tek bir satır bile sızmamalı.
        return page.copy(items = page.items.filter { listed(it.channelId) })
    }

    override fun latestUploads(channel: ChannelId, max: Int): List<VideoSummary> {
        if (!listed(channel)) return emptyList()
        return delegate.latestUploads(channel, max).filter { listed(it.channelId) }
    }

    override fun streams(video: VideoId, option: String?): VideoStreams {
        // Kanal kimliği ancak kaynaktan öğrenilebilir; bu yüzden burada bir çağrı
        // kaçınılmaz. Kritik olan, adresin karardan önce çağırana verilmemesi.
        //
        // **Kalite seçimi karardan önce geçiyor ama kararı değiştirmiyor** (ADR-0001):
        // istenen temsil kaynakta seçilir, sonra "bu videonun kanalı izinli mi" sorusu
        // **aynı** biçimde sorulur. Seçenek kimliği bir izin değil, bir tercih.
        val streams = delegate.streams(video, option)

        return when (val decision = policy().decide(video, streams.channelId)) {
            is PolicyDecision.Allowed -> streams
            is PolicyDecision.Denied -> {
                record(video, streams.channelId, decision.reason)
                throw ContentDenied(video, decision.reason)
            }
        }
    }

    /**
     * Kalite listesi — **kapıdan** geçerek, yani [streams] ile aynı yoldan.
     *
     * Neden kaynağın hafif listesini doğrudan çağırmıyoruz: liste kanal kimliği
     * taşımadığı için yetki verilemezdi ve iki farklı karar noktası doğardı. Burada
     * maliyet bir extraction fazlası değil: `streams()` zaten listenin üretildiği
     * çağrıdır. İzin verilmeyen kanalda bu metot **fırlatır** — liste, reddin
     * görünmez bir kopyası olmamalı.
     */
    /**
     * Oynatıcının kaynak hatası bildirimi — kaynağın kendi hatırlaması için olduğu gibi geçer.
     * **Karar değildir**: allowlist/bütçe/pencere dokunulmaz; kaynak yalnız bir sonraki
     * `streams()` seçiminde reddedilen yoldan (SABR) kaçınır. Seçim kapıdan geçmeye devam
     * eder (ADR-0001).
     */
    override fun noteStreamFailure(video: VideoId, path: String) {
        delegate.noteStreamFailure(video, path)
    }

    override fun videoOptions(video: VideoId): List<VideoOption> = streams(video).videoOptions

    /**
     * İndirme seçenekleri — **[streams] ile aynı kapıdan**, aynı kararla.
     *
     * Neden kaynağın kendi listesini çağırmıyoruz: liste kanal kimliği taşımadığı için tek
     * başına yetkilendirilemezdi, ve ikinci bir karar noktası doğardı (ADR-0001). Bu yüzden
     * liste, izin verilmiş bir videonun **çözümünden** türüyor: aynı `streams()` çağrısı.
     *
     * Ret durumunda **boş liste** döner (fırlatmaz): popup seçenek çizmez, indirme zaten
     * başlamaz ([streams] aynı videoyu yine reddeder) ve denetim kaydı [streams] içinde
     * yazılmıştır. Fırlatmak, "seçenek yok" ile "izin yok"u UI'da aynı yere düşürürdü —
     * ama ikisinin de sonucu aynı: indirilecek bir şey yok.
     */
    override fun downloadOptions(video: VideoId): List<DownloadOption> =
        try {
            streams(video).downloadOptions
        } catch (denied: ContentDenied) {
            emptyList()
        }

    /**
     * Denetim kaydı — **yan etki, karar değil** ([DenialRecorder] sözleşmesi).
     *
     * `runCatching` bilinçli: yazıcı patlarsa (disk dolu, kapanmış veritabanı) ret yine
     * ret olarak kalmalı. Kaydı fırlatmaya bırakmak, ya reddi teknik bir hataya çevirirdi
     * (tasarım §4: "ret asla ağ hatası gibi görünmez") ya da daha kötüsü, çağıranın
     * hatayı "belki izin vardır" diye yorumlamasına yol açardı (fail-open).
     */
    private fun record(video: VideoId, channel: ChannelId, reason: DenyReason) {
        runCatching { denial.record(DeniedAttempt(video, channel, reason)) }
    }

    override fun related(video: VideoId): List<VideoSummary> =
        delegate.related(video).filter { listed(it.channelId) }

    /**
     * Kanalın **canlı** yayınları (ticket 37).
     *
     * Allowlist dışı kanal için kaynağa hiç gitmiyoruz (aynı kural [channelUploads] ile) ve
     * dönen satırlar kanal bazında süzülüyor: canlı sekmesi de bir **liste**dir, izin değil
     * (ADR-0007). Oynatma yine [streams] üzerinden kapıdan geçer.
     */
    override fun channelLive(channel: ChannelId): List<VideoSummary> =
        if (!listed(channel)) emptyList() else delegate.channelLive(channel).filter { listed(it.channelId) }

    /**
     * Kanalın **kendi listeleri**. Allowlist dışı kanal için kaynağa hiç gitmiyoruz (aynı
     * kural [channelUploads] ile): kanal listeden çıkınca listeleri de anında düşer.
     */
    override fun channelPlaylists(channel: ChannelId): List<ChannelPlaylist> =
        if (!listed(channel)) emptyList() else delegate.channelPlaylists(channel)

    /**
     * Liste içindeki videolar — **kanal bazında** süzülür (ADR-0007).
     *
     * Buradaki filtre bir gizleme değil veri filtresidir: düşen satırın kimliği arayüze
     * hiç ulaşmaz, yani "kullanılamıyor" diye bir satır **doğamaz**. Liste bir izin
     * birimi değildir; süzgeç düşse bile oynatma yolu zaten kapıdan geçer ([streams]).
     *
     * Süzgecin çalıştığı [playlistFilter] makbuzuyla kanıtlanır — yan etki, karar değil.
     */
    override fun playlistItems(playlistId: String): List<VideoSummary> {
        val items = delegate.playlistItems(playlistId)
        val kept = items.filter { listed(it.channelId) }
        runCatching {
            playlistFilter.record(
                PlaylistFilterReceipt(playlistId = playlistId, total = items.size, kept = kept.size),
            )
        }
        return kept
    }

    /**
     * Hakkında sekmesinin künyesi. Allowlist dışı kanal için `null`: sayfa zaten boş açılır
     * ([channelUploads]), künye de onu takip eder (fail-closed).
     */
    override fun channelDetails(channel: ChannelId): ChannelDetails? =
        if (!listed(channel)) null else delegate.channelDetails(channel)

    /**
     * Ebeveyn modu: kanal çözmek izinli. Çocuk modu bu yolu çağırmaz.
     *
     * Aşağıdaki iki metot **kapıya tabi değil** ve denetim kaydına da girmez: kanal arama
     * bir video denemesi değildir. İzin verdikleri şey yalnız bir kanal **künyesi**dir;
     * içerik bu yoldan çıkmaz (ADR-0001).
     */
    override fun resolveChannel(handleOrUrl: String): ChannelSummary? =
        delegate.resolveChannel(handleOrUrl)

    /** Ebeveyn modu: kanal aramak izinli. */
    override fun searchChannels(query: String): List<ChannelSummary> =
        delegate.searchChannels(query)

    /**
     * **Liste yolları** için üyelik: kanal aktif profilin allowlist'inde mi?
     *
     * Pencere, bütçe ve kanal tavanı **oynatma** kararına girer ([streams]); listeye girmez.
     * Neden: liste yolunun "kaynağa hiç gitme" kararı boş bir sayfa (`next = null`) üretir
     * ve indeks doldurucusu bunu "liste bitti" sayar. Tam karar sorulduğunda kilitliyken
     * (pencere dışı / bütçe bitti) izinli kanal bile bu duruma düşüyor ve tarama hiç istek
     * yapmadan kanalı "hazır" damgalıyordu (cihazda ölçüldü: pending → ready 2 ms, ağ=0).
     * Kural değişmedi: izin listesinde olmayan kanalın satırı hiçbir listeye giremez;
     * oynatma yine [streams] üzerinden tam politika ile karar verilir (ADR-0001).
     */
    private fun listed(channel: ChannelId): Boolean = policy().isAllowListed(channel)
}

/** Kapının reddi. Gerekçeyi taşır ki kullanıcıya "neden" anlatılabilsin. */
class ContentDenied(
    val video: VideoId,
    val reason: DenyReason,
) : RuntimeException("video $video reddedildi: $reason")
