package dev.eytb.download

import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import dev.eytb.policy.Minutes
import dev.eytb.policy.PolicyDecision
import dev.eytb.policy.PolicyEngine
import dev.eytb.policy.VideoId
import java.io.File

/**
 * "Bu **indirme** oynatılabilir mi?" sorusunun **tek** cevabı.
 *
 * ## Neden ayrı bir kural seti değil
 *
 * ADR-0001'in indirme ayağı: *bir dosyanın var olması, oynatılabilirlik kararının girdisi
 * değildir.* Karar yalnızca dosyanın **sahibi olan kanal** (`DownloadRecord.channelId`),
 * **kanal allowlist**, **program penceresi** ve **günlük bütçe** üzerinden verilir — ve bu
 * dördü zaten `PolicyEngine`'de. Bu sınıf kendi kuralını **yazmaz**; `PolicyEngine.decide`'ı
 * çağırır. Ayrı bir kural seti yazmak, "indirme = muafiyet" hatasının (WizeStream'in
 * fail-open yaklaşımı) bir başka kılıkta geri gelmesi olurdu.
 *
 * ## Neden `engine: () -> PolicyEngine`
 *
 * `AllowList` bir **snapshot** (`:policy/Types.kt`) ve `PolicyEngine` onu kurucuda alıyor.
 * Uzun yaşayan tek bir motor örneği, allowlist değişikliğini **görmez**: kanal kaldırıldıktan
 * sonra indirme oynamaya devam eder. Bu, "bir sonraki senkron" hatasının süreç içi hâli
 * (araştırma §5.1/3). Çözüm `:policy` API'sini değiştirmeden burada: motor **her kararda
 * yeniden okunur**. Politika yazan taraf (ebeveyn modu) yeni bir motor kurup bu tedarikçiye
 * verdiği anda iptal **anında** etkilidir — `:policy` ve `:gate` değişmez.
 *
 * ## Neden iptal dosyayı silmez
 *
 * Silme bir **güvenlik kontrolü değil**, bir yer politikasıdır: açık bir dosya tanıtıcısıyla
 * oynayan oturum, mux sırasında gelen iptal ya da `.part`'ı final sanan bir yarış "sildim ama
 * hâlâ oynuyor" üretir; ayrıca yanlışlıkla kaldırılan bir kanalın içeriği geri gelmez. Kanal
 * yeniden eklenirse dosya **anında** yeniden oynar, yeniden indirme yok. Bu yüzden durum
 * türetilir: kayıt `READY` kalır, karar `Refused(CHANNEL_NOT_ALLOWED)` olur, liste "izni geri
 * alındı — oynatılamaz" gösterir.
 *
 * ## Dürüst sınır (ADR-0001 "İptalin dürüst sınırı")
 *
 * Bu kapı **uygulamanın içinde** ve uygulamanın dışa açtığı yüzeylerde geçerlidir. Baytlar
 * sandbox'tan çıktığında (root, `adb pull` edilebilir debuggable build, Android 10 öncesi
 * harici dizin, ekran kaydı) hiçbir istemci-taraflı tasarım izni geri alamaz: MP4 her yerde
 * oynar. Bunu geri almanın tek gerçek mekanizması at-rest şifrelemedir (Keystore türevli
 * AES-CTR + aralık okuyan özel `DataSource`) ve **v1 kapsamında değil** (araştırma §5.2).
 * Yani "geri alınabilir indirme" iddiası bu sınırla birlikte okunmalı; yanlış güven vermek
 * korumamaktan kötüdür.
 */
class LocalPlaybackGate(
    private val engine: () -> PolicyEngine,
    private val library: LocalLibrary,
    private val log: (String) -> Unit = {},
) {

    /**
     * Karar. `NotDownloaded` bir **ret değil**: yerel kopya yok, çağıran çevrimiçi yola
     * düşebilir. `Refused` ise kesin: oynatma yok, gerekçe var.
     */
    fun decide(videoId: VideoId): LocalPlaybackDecision {
        val record = library.get(videoId) ?: return LocalPlaybackDecision.NotDownloaded(videoId)

        // 1) Dosya gerçekten tamamlanmış mı? `READY`/`PAIRED` dışındaki her durum rettir:
        //    yarım bir `.part`'ı oynatmak, sessizce bozuk bir deneyim üretir.
        if (!record.playableByState) {
            return LocalPlaybackDecision.Refused(videoId, record.channelId, DenyReason.UNDECIDABLE)
        }

        // 2) Kayıt "var" diyor ama dosya yok/boş: çelişkili durum, fail-closed.
        val files = library.files(record)
        if (files.isEmpty() || files.any { !it.isFile || it.length() <= 0L }) {
            return LocalPlaybackDecision.Refused(videoId, record.channelId, DenyReason.UNDECIDABLE)
        }

        // 3) **İçerik kapısı** — allowlist + program penceresi + günlük bütçe. Tek karar noktası.
        return when (val decision = engine().decide(videoId, record.channelId)) {
            is PolicyDecision.Allowed -> LocalPlaybackDecision.Playable(
                record = record,
                files = files,
                remaining = decision.remaining,
            )

            is PolicyDecision.Denied -> LocalPlaybackDecision.Refused(
                videoId = videoId,
                channelId = record.channelId,
                reason = decision.reason,
            )
        }
    }

    /** Kısayol: oynatma izni var mı? `false` ise oynatma yolu **kurulmaz**. */
    fun mayPlay(videoId: VideoId): Boolean = decide(videoId) is LocalPlaybackDecision.Playable

    /**
     * Listeleme için toplu karar — "izni geri alınmış indirmeler kullanıcıya görünür"
     * (ticket 10) kriteri: dosya listede kalır, ama oynatılamaz olarak işaretlenir.
     */
    fun decideAll(): List<LocalPlaybackDecision> =
        library.all().map { decide(it.videoId) }

    /** Yalnızca **kanal izni geri alınmış** kayıtlar (silme değil, işaretleme). */
    fun revoked(): List<DownloadRecord> = library.all().filter { record ->
        val decision = decide(record.videoId)
        decision is LocalPlaybackDecision.Refused && decision.reason == DenyReason.CHANNEL_NOT_ALLOWED
    }

    /**
     * İndirme **sürerken** sorulan soru: kanal hâlâ allowlist'te mi?
     *
     * `decide` burada kullanılamaz — dosya henüz tamamlanmadığı için `UNDECIDABLE` dönerdi.
     * Ve bilinçli olarak **yalnızca kanal üyeliği** soruluyor: bütçe/saat bitmesi indirmeyi
     * değil, **oynatmayı** reddeder (araştırma Açık soru 6: "indirme devam eder, oynatma
     * reddedilir"). Kanal kaldırmak ise dosyayı `READY` olmaktan çıkarmalı: indirilmesi
     * biterken izni geri alınan içerik, diske hiç yazılmamış `READY` bir dosya bırakmasın.
     */
    fun channelRevoked(channel: ChannelId): Boolean {
        val decision = engine().decideChannel(channel)
        return decision is PolicyDecision.Denied && decision.reason == DenyReason.CHANNEL_NOT_ALLOWED
    }

    /**
     * İndirilmiş içerikten izleme de **günlük bütçe**'yi tüketir.
     *
     * Yoksa "bugün indir, yarın sınırsız izle" bir açık olur (ADR-0001, ticket 10). `:policy`
     * dakika cinsinden çalışıyor; burada kalan saniyeler biriktirilir ki 4 × 20 s'lik kısa
     * oynatmalar 1 dakika etsin, sıfıra yuvarlanıp kaybolmasın.
     *
     * @param elapsedMs oynatıcının ölçtüğü **gerçek** ilerleme (duvar saati değil).
     */
    fun recordWatch(videoId: VideoId, elapsedMs: Long): WatchUse {
        if (elapsedMs <= 0) return WatchUse(Minutes.ZERO, remainingFor(videoId))
        val record = library.get(videoId) ?: return WatchUse(Minutes.ZERO, null)

        val pending = (remainders[videoId] ?: 0L) + elapsedMs
        val wholeMinutes = pending / MS_PER_MINUTE
        remainders[videoId] = pending % MS_PER_MINUTE

        if (wholeMinutes <= 0) return WatchUse(Minutes.ZERO, remainingFor(videoId))

        val policy = engine()
        // `recordWatch` bütçeyi yazar; süre **indirilmiş** içerikten de aynı deftere gider.
        val consumed = policy.recordWatch(Minutes(wholeMinutes))
        log("indirilmiş izleme: ${wholeMinutes}dk, döngüde tüketilen $consumed")
        return WatchUse(consumed, remainingAfter(policy, record.channelId))
    }

    private fun remainingFor(videoId: VideoId): Minutes? {
        val record = library.get(videoId) ?: return null
        return remainingAfter(engine(), record.channelId)
    }

    private fun remainingAfter(policy: PolicyEngine, channel: ChannelId): Minutes? =
        when (val decision = policy.decideChannel(channel)) {
            is PolicyDecision.Allowed -> decision.remaining
            is PolicyDecision.Denied -> if (decision.reason == DenyReason.BUDGET_EXHAUSTED) Minutes.ZERO else null
        }

    /** İzleme muhasebesinin sonucu. `remaining = null` → karar verilemiyor (ret). */
    data class WatchUse(val consumedToday: Minutes, val remaining: Minutes?)

    /** Video başına 60 saniyeye ulaşmamış artık. Tek worker'da erişildiği için kilit yok. */
    private val remainders = HashMap<VideoId, Long>()

    private companion object {
        const val MS_PER_MINUTE = 60_000L
    }
}

/** [LocalPlaybackGate.decide] sonucu. */
sealed interface LocalPlaybackDecision {

    /** Oynatılabilir: dosyalar **ve** içerik kapısı izni birlikte var. */
    data class Playable(
        val record: DownloadRecord,
        /** İz demeti: video **önce** ([LocalLibrary.files] sıralıyor). */
        val files: List<File>,
        /** Bu döngüde kalan **günlük bütçe**. */
        val remaining: Minutes,
    ) : LocalPlaybackDecision {

        /**
         * ADR-0010'un oynatma kuralı: **N=1 → dosyayı doğrudan aç, N>1 → `MergingMediaSource`**.
         *
         * Karar burada, çağıranın (oynatıcı) elinde tek bayrak olarak duruyor: iki dosyayı
         * hangi sırayla birleştireceğini bilmesi için `MuxPath` gibi bir alana bakması
         * gerekmiyor — demetin kendisi söylüyor.
         */
        val merge: Boolean get() = files.size > 1
    }

    /**
     * Kesin ret. `channelId` `null` olabilir: kaydı olmayan bir dosya için kanal da yok.
     * `reason` `:policy`'nin kendi gerekçesidir; burada **yeni bir gerekçe üretilmez**.
     */
    data class Refused(
        val videoId: VideoId,
        val channelId: ChannelId?,
        val reason: DenyReason,
    ) : LocalPlaybackDecision

    /** Yerel kopya yok — ret değil; çağıran çevrimiçi yola düşebilir. */
    data class NotDownloaded(val videoId: VideoId) : LocalPlaybackDecision
}
