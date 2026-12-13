package dev.eytb.index.feed

import dev.eytb.gate.VideoSummary
import dev.eytb.policy.ChannelId
import java.time.Duration
import java.time.Instant

/**
 * **Çevrimdışı sıralayıcı** (ticket 35, ADR-0008).
 *
 * Flow'un `HomeFeedAssembly.kt`'si sıralayıcıyı **parametre** olarak alıyor
 * (`rank: suspend (List<Video>) -> List<Video>`) — yani boru hattı onların, motor bizim.
 * Bu sınıf o motor: yerel indeksin izinli havuzu + profilin izleme geçmişi girer,
 * **sıralı liste** çıkar.
 *
 * ## Neden `:data-index`, `:app` değil
 *
 * `:data-index` Android görmez (`kotlin.jvm`), `:net`/`:data-extractor`'a **bağlı
 * değildir**, dolayısıyla ağ tipi bu modülün sınıflarına derleme zamanında sızamaz.
 * "Çevrimdışı" bir yorum satırı değil, bir **modül sınırı**; `OfflineRankerNoNetworkTest`
 * derlenmiş sınıflarda `java/net`, `okhttp`, `ContentSource` adını arıyor.
 *
 * ## Beş kural — her biri kendi fonksiyonunda
 *
 * Sıra **sabittir** ve her adım tek başına test edilir:
 *
 * 1. [scopeToAllowList] — **politika**: izinli olmayan kanal havuza bile girmez
 *    (ADR-0001 fail-closed). Kural değil, kuralın **önkoşulu**; yine de ölçülür.
 * 2. [splitInProgress] — **kural 2**: yarıda kalanlar ana sıralamaya girmez, ayrı
 *    "Kaldığın yerden" çıktısına ayrılır.
 * 3. [orderByFreshness] — **kural 1**: son [RankConfig.freshWindow] içinde yayınlananlar
 *    öne; kendi içlerinde yeniden eskiye.
 * 4. [demoteFinished] — **kural 4**: izlenmiş **ve** bitirilmiş videolar geri çekilir
 *    (silinmez — çocuk onları yine bulabilir).
 * 5. [liftUnwatchedChannel] — **kural 5**: hiç izlenmemiş izinli kanaldan en az bir video
 *    ilk ekranda.
 * 6. [spreadChannels] — **kural 3**: aynı kanaldan üst üste en fazla
 *    [RankConfig.maxChannelRun] video.
 *
 * 5 ve 6 bu sırayla: öne alınan video bir seriyi bozarsa düzeltme **sondadır**, yoksa
 * "ilk ekranda görünür" garantisi kaybolurdu. [spreadChannels] 0. konumu **hiç**
 * oynatmaz, yani iki kural birbirini yiyemez.
 *
 * ## Neden "kara kutu" değil
 *
 * Derece/ağırlık yok: her adım ya bir **küme işlemi** (süz, ayır) ya da **kararlı bir
 * sıralama**. Rastgelelik, öğrenilmiş ağırlık, "benzerlik skoru" yok — çünkü geri
 * besleme yok: çocuk seçiyor, biz yalnız sıralıyoruz (ADR-0008). Aynı girdi her zaman
 * aynı çıktıyı verir; [RankMetrics] her kuralın **ölçüsünü** dışarı veriyor ki
 * cihazda/raporda iddia edilebilsin.
 *
 * ## Politika sınırı
 *
 * Havuz zaten allowlist ile dolu geliyor (`IndexDao.feedPool` → `channel_id IN
 * (:allowlist)`), ama [scopeToAllowList] **yine** süzüyor: kanal allowlist'ten çıktığı
 * an sıralamaya etkisi de düşsün. Süzgeç bir gün unutulursa oynatma yine kapıda durur
 * (ADR-0001) — ama o zaman "öneri" delinmiş olurdu, bu yüzden iki katman var.
 */
class OfflineRanker(private val config: RankConfig = RankConfig()) {

    /**
     * Havuzu sıralar.
     *
     * @param pool yerel indeksten gelen **izinli** videolar (sırası önemsiz).
     * @param history aktif profilin izleme sinyalleri — başka profilin geçmişi
     *   **verilmemeli** (ADR-0006): sıralama profilin kendi verisinden türer.
     * @param allowList **her çağrıda taze** okunan allowlist. Kopya tutulmaz; veli
     *   kanalı çıkardığında bir sonraki çağrı o kanalı hiç görmez.
     */
    fun rank(
        pool: List<VideoSummary>,
        history: List<WatchSignal>,
        allowList: Set<ChannelId>,
        now: Instant,
    ): RankedFeed {
        // 1. Politika önkoşulu.
        val allowed = scopeToAllowList(pool, allowList)

        // 2. Kural 2 — yarıda kalanlar ana sıralamadan çıkar.
        val (inProgress, rest) = splitInProgress(allowed, history)

        // 3. Kural 1 — tazelik.
        val ordered = orderByFreshness(rest, now, config.freshWindow)

        // 4. Kural 4 — bitirilmişler geri çekilir.
        val demoted = demoteFinished(ordered, history)

        // 5. Kural 5 — hiç izlenmemiş kanal ilk ekranda.
        val (bootstrapped, lifted) = liftUnwatchedChannel(
            videos = demoted,
            watchedChannels = history.watchedChannels(),
            firstScreen = config.firstScreen,
        )

        // 6. Kural 3 — kanal çeşitliliği (son adım: 0. konumu oynatmaz).
        val ranked = bootstrapped.spreadChannels(config.maxChannelRun)

        return RankedFeed(
            ranked = ranked,
            resume = orderResume(inProgress, history),
            metrics = RankMetrics(
                pool = pool.size,
                allowed = allowed.size,
                droppedByAllowList = pool.size - allowed.size,
                fresh = ranked.count { it.isFresh(now, config.freshWindow) },
                resume = inProgress.size,
                demotedFinished = ranked.count { it.videoId in history.finishedIds() },
                maxChannelRun = ranked.longestChannelRun(),
                headChannelRun = ranked.take(config.headWindow).longestChannelRun(),
                firstScreenChannels = ranked.take(config.firstScreen).map { it.channelId }.distinct(),
                liftedChannel = lifted,
            ),
        )
    }
}

/**
 * Sıralayıcının **ayarları**. Hepsi sayı, hepsi tek yerde: bir kural "hissedilerek"
 * değiştirilemesin.
 *
 * @param freshWindow kural 1: bu yaştan genç yayınlar taze.
 * @param maxChannelRun kural 3: aynı kanaldan üst üste en fazla bu kadar.
 * @param firstScreen kural 5: "ilk ekran" kaç kart. Dikeyde tek sütunda ekrana ~3 kart +
 *   iki bölüm başlığı sığıyor, yatayda 2 sütunda 4 kart; **4** ikisini de kapsıyor.
 * @param headWindow kural 3'ün **görünen** penceresi (bkz. [RankMetrics.headChannelRun]).
 */
data class RankConfig(
    val freshWindow: Duration = FRESH_WINDOW,
    val maxChannelRun: Int = 2,
    val firstScreen: Int = 4,
    val headWindow: Int = 24,
)

/** Sıralayıcının çıktısı: ana sıra + kural 2'nin ayırdığı şerit + ölçüm. */
data class RankedFeed(
    /** Ana akış sırası (kural 1 + 3 + 4 + 5 uygulanmış). */
    val ranked: List<VideoSummary>,
    /** Kural 2: yarıda kalanlar, en son izlenen önce. Şerit bunu hâlâ ticket 12'den çiziyor. */
    val resume: List<VideoSummary>,
    /** Her kuralın ölçüsü — "kara kutu değil" iddiasının sayıları. */
    val metrics: RankMetrics,
)

/**
 * Kural ölçümleri. Hepsi **sonuçtan** okunuyor (girdiden değil): "uyguladım" demek
 * yerine "sonuçta şu var" demek.
 */
data class RankMetrics(
    val pool: Int,
    val allowed: Int,
    /** Allowlist dışı olduğu için havuza girmeyen satır sayısı (politika kanıtı). */
    val droppedByAllowList: Int,
    /** Sonuçta taze olan video sayısı (kural 1). */
    val fresh: Int,
    /** Şeride ayrılan yarıda kalan video sayısı (kural 2). */
    val resume: Int,
    /** Sonuçta bitirilmiş olarak **geri çekilmiş** satır sayısı (kural 4). */
    val demotedFinished: Int,
    /** Sonuçtaki en uzun aynı-kanal dizisi (kural 3; `maxChannelRun`'ı aşmamalı). */
    val maxChannelRun: Int,
    /**
     * **İlk [RankConfig.headWindow] kartta** en uzun aynı-kanal dizisi — çocuğun gerçekten
     * gördüğü pencere.
     *
     * Neden ayrı: havuzun çoğu tek kanaldaysa listenin **sonu** ister istemez o kanaldan
     * olur (kalan tek kova odur; videoyu silmek sessiz kesme olurdu). Ölçüyü tüm listeden
     * almak, görünmeyen bir kuyruğu "kural bozuldu" gibi gösterirdi. İki sayı yan yana
     * okunur: `headChannelRun` kuralın tuttuğu yer, `maxChannelRun` verinin sınırı.
     */
    val headChannelRun: Int,
    /** İlk ekranda görünen kanallar (kural 5 ve çeşitlilik kanıtı). */
    val firstScreenChannels: List<ChannelId>,
    /** Kural 5 bu kanalı öne aldıysa kimliği; `null` = gerekmedi. */
    val liftedChannel: ChannelId?,
)

// --------------------------------------------------------------------------- kurallar

/**
 * **Politika önkoşulu** — izinli olmayan kanal havuzda kalmaz.
 *
 * `drop` değil `fail-closed`: allowlist **boşsa** havuz da boş döner. Boş bir allowlist'i
 * "süzgeç yok" diye yorumlamak, kapıyı tam da velinin hiçbir kanal bırakmadığı anda
 * açmak olurdu (ADR-0001'in fail-closed kuralı).
 */
internal fun scopeToAllowList(
    pool: List<VideoSummary>,
    allowList: Set<ChannelId>,
): List<VideoSummary> {
    if (allowList.isEmpty()) return emptyList()
    return pool.filter { it.channelId in allowList }
}

/**
 * **Kural 2 — yarıda kalan ana sıralamaya girmez.**
 *
 * FLOW'UN FARKI: Flow `filterWatched` ile izlenmişleri (≥%90) listeden **atıyordu**. Bizde
 * iki ayrı davranış var çünkü ikisi farklı sorular:
 * - **yarıda kalan** (`%3 ≤ x ≤ %90`) → ana sıradan **çıkar**, şeride gider: "yerimde
 *   duruyor" hissi bozulmasın diye aynı video hem akışta hem şeritte görünmemeli.
 * - **bitirilmiş** (≥ süre) → **kalır ama geri çekilir** ([demoteFinished]) — tamamen
 *   gizlemek, çocuğun sevdiği videoyu bir daha bulamaması demek olurdu.
 *
 * Eşik burada **yok**: sınıf `:playback`'te bir kez verilir ([WatchState]); ikinci bir
 * yüzde hesabı yazılmadı (tek kural ilkesi, `ContinueWatchingRule`).
 */
internal fun splitInProgress(
    videos: List<VideoSummary>,
    history: List<WatchSignal>,
): Pair<List<VideoSummary>, List<VideoSummary>> {
    val inProgress = history.inProgressIds()
    if (inProgress.isEmpty()) return emptyList<VideoSummary>() to videos
    val (resume, rest) = videos.partition { it.videoId in inProgress }
    return resume to rest
}

/**
 * **Kural 1 — yenilik.** Son [window] içinde yayınlananlar öne, kendi içlerinde yeniden
 * eskiye; tarihi bilinmeyenler sonda.
 *
 * Akış **kararlı** (`sortedWith` TimSort): eşit tarihli videolar (extractor tarihi gün
 * çözünürlüğünde veriyor, ticket 22) her çağrıda aynı sırada kalır. Rastgele bir ikinci
 * anahtar eklemek, aynı havuzun her açılışta başka türlü sıralanması olurdu.
 */
internal fun orderByFreshness(
    videos: List<VideoSummary>,
    now: Instant,
    window: Duration = FRESH_WINDOW,
): List<VideoSummary> = videos.sortedWith(
    compareBy<VideoSummary> { freshnessTier(it, now, window) }
        .thenByDescending { it.uploadedAt },
)

/**
 * **Kural 4 — görülmüşü geri çek.** İzlenip **bitirilmiş** videolar listenin sonuna
 * taşınır; sıra içindeki düzenleri korunur.
 *
 * Flow'un `filterWatched`'i bunları **siliyordu**; ticket 35 kuralı "düşük ağırlık"
 * diyor, "yok et" demiyor. Silmek ayrıca yanlış olurdu: bitirmek videonun kötü olduğu
 * anlamına gelmez, "bir kez gördüm" demektir.
 */
internal fun demoteFinished(
    videos: List<VideoSummary>,
    history: List<WatchSignal>,
): List<VideoSummary> {
    val finished = history.finishedIds()
    if (finished.isEmpty()) return videos
    val (watched, rest) = videos.partition { it.videoId in finished }
    return rest + watched
}

/**
 * **Kural 5 — taze kanal önyükleme.** Hiç izlenmemiş izinli bir kanaldan **en az bir
 * video** ilk [firstScreen] kartta görünür.
 *
 * Neden gerekli: yeni eklenen kanal, aksi hâlde eski videolarıyla listenin dibinde
 * kalır ve veli "ekledim ama görünmüyor" der. Kural **bir kez** iş görür: o kanaldan
 * bir şey izlendiği an kanal "izlenmiş" olur ve öne alma kendiliğinden durur.
 *
 * Uygulama biçimi bilinçli olarak **en ucuz** olan: aday listenin başına alınır. "İlk
 * ekranda olsun" için 3. konuma gömmek de yeterdi, ama o zaman tazelik sırasının
 * ortasına bir yabancı sokulurdu; baş, tazelik iddiasının **en zayıf** olduğu yer
 * değil, en görünür yeridir — kuralın amacı da görünürlük. [spreadChannels] hiç
 * üretilmemiş kanallar arasında giriş sırasını koruduğu için öne alınan video 0. konumda
 * kalıyor.
 *
 * @return (yeni liste, öne alınan kanal ya da `null`)
 */
internal fun liftUnwatchedChannel(
    videos: List<VideoSummary>,
    watchedChannels: Set<ChannelId>,
    firstScreen: Int,
): Pair<List<VideoSummary>, ChannelId?> {
    if (videos.isEmpty() || firstScreen <= 0) return videos to null
    // Kural zaten sağlanıyor mu? (İlk ekranda hiç izlenmemiş bir kanal var.)
    if (videos.take(firstScreen).any { it.channelId !in watchedChannels }) return videos to null

    val index = videos.indexOfFirst { it.channelId !in watchedChannels }
    if (index < 0) return videos to null

    val lifted = videos[index]
    val rest = videos.filterIndexed { i, _ -> i != index }
    return (listOf(lifted) + rest) to lifted.channelId
}

/**
 * **Kural 3 — kanal çeşitliliği.** Aynı kanaldan üst üste en fazla [maxRun] video.
 *
 * Yöntem: kanal başına **kuyruk** (kendi içinde tazelik sırası korunur), sonra
 * **en uzun süredir üretilmeyen kanal** seçilir (ing. *least recently used* round-robin).
 * Hiç üretilmemiş kanallar giriş sırasına göre öne geçer, yani ilk tur "önce taze
 * kanal" gibi davranır. Seri limiti dolmuş kanal aday olamaz; başka kanal kalmadıysa
 * seri kaçınılmazdır ve üretilir (tek kanallı havuzun sonu).
 *
 * ## Kural 1 ile gerilim — bilinçli tercih
 *
 * "Taze önce" (kural 1) ile "tek kanal doldurmasın" (kural 3) çelişebilir: bir kanalın
 * 40 taze, diğerinin 40 eski videosu varsa, üst üste 2'yi aşmamak için eski videolar da
 * üst bölgeye girer. Kural 3 burada **daha güçlü** — ticket'ın gerekçesi "tek kanal
 * feed'i doldurmasın". Tazelik iddiası kaybolmuyor, yeri değişiyor: kendi kanal
 * kovasının **içinde** korunuyor (`metrics.fresh` taze kapsamı ölçüyor).
 *
 * 0. konum oynatılmaz: hiç üretilmemiş kanallar arasında giriş sırası öne geçtiği için
 * kural 5'in öne aldığı video başta kalır.
 */
internal fun List<VideoSummary>.spreadChannels(maxRun: Int = 2): List<VideoSummary> {
    if (maxRun < 1 || size <= 1) return this

    // Kovalar giriş sırasına göre: kanal içi tazelik sırası böylece korunuyor.
    val queues = LinkedHashMap<ChannelId, ArrayDeque<VideoSummary>>()
    for (video in this) queues.getOrPut(video.channelId) { ArrayDeque() }.addLast(video)
    if (queues.size <= 1) return this

    val order = queues.keys.toList()
    val position = order.withIndex().associate { (i, channel) -> channel to i }
    val lastEmitted = HashMap<ChannelId, Int>()
    val out = ArrayList<VideoSummary>(size)
    var lastChannel: ChannelId? = null
    var run = 0
    var tick = 0

    while (out.size < size) {
        val pending = order.filter { queues.getValue(it).isNotEmpty() }
        if (pending.isEmpty()) break
        // Seri limiti dolmuş kanal aday olamaz.
        val legal = pending.filterNot { it == lastChannel && run >= maxRun }
        val pick = if (legal.isEmpty()) {
            // Yalnızca son kanal kaldı: seri kaçınılmaz, son kalanı üret.
            pending.first()
        } else {
            legal.minWith(
                compareBy({ lastEmitted[it] ?: -1 }, { position.getValue(it) }),
            )
        }
        val video = queues.getValue(pick).removeFirst()
        run = if (pick == lastChannel) run + 1 else 1
        lastChannel = pick
        out += video
        lastEmitted[pick] = tick++
    }
    return out
}

/** Sonuçtaki en uzun aynı-kanal serisi — kural 3'ün ölçüsü ve testin dayanağı. */
internal fun List<VideoSummary>.longestChannelRun(): Int {
    var longest = 0
    var run = 0
    var previous: ChannelId? = null
    for (video in this) {
        run = if (video.channelId == previous) run + 1 else 1
        previous = video.channelId
        if (run > longest) longest = run
    }
    return longest
}

/**
 * Kural 2'nin çıktısı: **en son yarıda bırakılan** önce.
 *
 * Şeridin sırası ticket 12'de `:playback`'te (`updatedAtMs` azalan) — aynı soruya iki
 * cevap olmasın diye burada da **aynı** anahtar kullanılıyor.
 */
internal fun orderResume(
    resume: List<VideoSummary>,
    history: List<WatchSignal>,
): List<VideoSummary> {
    if (resume.isEmpty()) return resume
    val at = history.byVideo()
    return resume.sortedWith(
        compareByDescending<VideoSummary> { at[it.videoId]?.lastWatchedAt ?: Instant.EPOCH },
    )
}
