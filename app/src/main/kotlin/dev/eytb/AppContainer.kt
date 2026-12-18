package dev.eytb

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.eytb.auth.PinChangeResult
import dev.eytb.auth.PinSetupResult
import dev.eytb.data.NewPipeContentSource
import dev.eytb.data.RssChannelFeed
import dev.eytb.download.DownloadSpec
import dev.eytb.download.LocalLibrary
import dev.eytb.download.LocalPlaybackGate
import dev.eytb.gate.ChannelFeedSource
import dev.eytb.gate.ChannelPlaylist
import dev.eytb.gate.ChannelSummary
import dev.eytb.gate.ContentSource
import dev.eytb.gate.DownloadOption
import dev.eytb.gate.GatedContentSource
import dev.eytb.gate.ImportReport
import dev.eytb.gate.ThumbnailQuality
import dev.eytb.lists.AddOutcome
import dev.eytb.lists.Playlist
import dev.eytb.lists.PlaylistId
import dev.eytb.lists.PlaylistItem
import dev.eytb.lists.PlaylistQueuePlan
import dev.eytb.lists.SavedChannelPlaylist
import dev.eytb.lists.VisibleItems
import dev.eytb.playback.BudgetPersister
import dev.eytb.playback.BudgetSnapshot
import dev.eytb.playback.CONTINUE_WATCHING_LIMIT
import dev.eytb.playback.HistorySections
import dev.eytb.playback.PlaybackEnforcer
import dev.eytb.playback.PlaybackRuntime
import dev.eytb.playback.SessionAccountant
import dev.eytb.playback.UsageMeter
import dev.eytb.playback.WatchRow
import dev.eytb.policy.BudgetKey
import dev.eytb.policy.BudgetLedger
import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import dev.eytb.policy.Minutes
import dev.eytb.policy.PolicyDecision
import dev.eytb.policy.PolicyEngine
import dev.eytb.policy.Profile
import dev.eytb.policy.ProfileDeletion
import dev.eytb.policy.ProfileId
import dev.eytb.policy.Schedule
import dev.eytb.policy.TrustedClock
import dev.eytb.policy.Usage
import dev.eytb.policy.ValveOutcome
import dev.eytb.policy.VideoId
import dev.eytb.policy.Window
import dev.eytb.policy.ZoneChange
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Uygulama ömürlü tek nesne grafiği — elle DI, çerçeve yok.
 *
 * Dört değişmez:
 *
 * 1. **Tek `ContentSource`.** Feed de oynatma da indirme de aynı örneği kullanır
 *    ([PlaybackRuntime]); iki ayrı örnek iki ayrı kapı demek olurdu (ADR-0001).
 * 2. **Tek `BudgetLedger` ve tek `TrustedClock`.** Motor her ayar değişikliğinde yeniden
 *    kuruluyor, ama defter ve saat *paylaşılan*: yeni bir defter bütçeyi sıfırlar, yeni
 *    bir saat "zaman ilerlemedi" varsayımıyla saat hilesini geri getirir. Defterin içinde
 *    ayrım **profil anahtarıyla** yapılır (ADR-0006) — profiller birbirinin süresini görmez,
 *    ama ikisi de aynı defterde durur ki tek yazmayla kalıcı olsunlar.
 * 3. **Tek yazar.** **Kanal allowlist**, bütçe ve pencere yalnızca buradan yazılır; yazan
 *    her yol [revision]'ı artırır, arayüz onu okuyarak yeniden çizilir.
 * 4. **Tek aktif profil.** Motor, allowlist, bütçe, pencere ve "bugün" **aktif** profilden
 *    okunur; geçiş şifresizdir ([ProfileHolder.switchProfile]) ve geçiş anında etkilidir.
 *
 * ## Kalıcılık buradan başlar
 *
 * Defter ve saat **bellekte** yaşar ama doğuşları diskten gelir: açılışta
 * [dev.eytb.playback.BudgetJournal] bir kez okunur (profil başına), `TrustedClock` [TrustedClock.fromAnchor]
 * ile o çıpadan kurulur, defter yazılan dakikalarla geri oynatılır ([BudgetPersister.restore]).
 * Yazma tarafı 60 s'de bir, defter satırları + çıpa **tek** işlemde ([SqliteBudgetJournal]).
 * Bu olmadan force-stop bütçeyi sıfırlıyordu — yani "bugün 40 dakika" iddiası yalandı.
 *
 * ## Kim ölçer
 *
 * [SessionAccountant] (önplan ∪ arka plan sesi) ve [SessionSupervisor] (saniyelik tur,
 * kilit kararı). İkisi de `:playback`'te: orada zaten emülatörsüz JVM testleri var ve
 * Android tipi görmüyorlar.
 *
 * ## Neden `engine()` bir fonksiyon, bir alan değil
 *
 * `AllowList` bir snapshot. Tek uzun ömürlü motor, ebeveynin kaldırdığı kanalı
 * **görmezdi** — kanal silinse bile oynamaya devam ederdi (aynı tuzak:
 * `download/.../LocalPlaybackGate.kt`, `:gate/GatedContentSource.kt`). Bu yüzden kapıya
 * motor **tedarikçisi** veriliyor; her karar güncel ayarı okur. Profil geçişi de aynı
 * mekanizmayla anında etkili olur: yeni profil, yeni motor.
 *
 * ## Bölünmüş dosyalar (ticket 64)
 *
 * Bu sınıf artık **paylaşılan grafiği** ve **tek satırlık yönlendirmeleri** tutuyor; her
 * özelliğin gövdesi kendi holder'ında: [DownloadHolder], [IndexHolder], [SearchHolder],
 * [ListHolder], [HistoryHolder], [AuditHolder], [ProfileHolder], [ChannelHolder],
 * [FeedHolder], [SettingsHolder], [AppearanceHolder], [PinHolder], [PlaybackHolder],
 * [ResetHolder]. Holder'lar **kendi bağlantılarını kurmuyor**: defter, saat, extractor,
 * kütüphane ve depolar burada tek örnek. Aksi halde iki defter, iki saat, iki kapı
 * doğardı (ADR-0001, ADR-0006).
 */
class AppContainer(internal val context: Context) {

    /**
     * Ana looper — **Compose durumuna yazan tek yol** (ve ilk tanımlı alan olmak zorunda:
     * `init` blokları ve `observeChanges` geri çağrısı onu kullanıyor, Kotlin alanları
     * bildirim sırasıyla kuruyor).
     *
     * Neden gerekli: kutu artık **IO iş parçacığında** kuruluyor (`EytbApplication` açılış
     * kapısı, `:app/StartupGate`). Disk işini ana thread'den almak yeterli değildi —
     * gözlemlenebilir durumun da ana thread'de yazılması gerekiyor, yoksa arayüzün gördüğü
     * sayaçları arka plandan yazan ikinci bir yol doğardı.
     */
    internal val mainHandler = Handler(Looper.getMainLooper())

    init {
        // Sıfırlama (ticket 45) denetim kaydına yazılamaz — kayıt da siliniyor. İz
        // işaretten okunur; tek satır log burada düşer ve işaret silinir.
        ResetMarker.logIfReset(context)
    }

    /** Ebeveynin yazdığı her şey; süreç ölürse buradan devam edilir. */
    val store = ParentStore(context)

    /**
     * **Kanallar sekmesi**'nin son bilinen anlık görüntüsü (ticket 19). Kalıcı: uçak
     * modunda **soğuk** açılışta bile kanal listesi dolu açılsın. İçerik taşımaz — yalnızca
     * "bu kanalın son videosu şu andı". Kanal künyesi profile değil **kanala** aittir,
     * bu yüzden profil başına çoğaltılmaz (silme onayındaki sayılar kullanım/geçmiş/liste).
     */
    val channelSnapshots = ChannelSnapshotStore(context)

    /**
     * **Son feed ziyareti** (ticket 13): "yeni videolar" bölümünün karşılaştırma noktası.
     * Kalıcı ve **profil anahtarlı**; içerik taşımaz, yalnız bir an ([FeedVisitStore]).
     */
    val feedVisits = FeedVisitStore(context)

    /**
     * **Oynatma arızası sayacı** (ticket 77): son 7 günün tür başına toplamı.
     *
     * Ayrı dosya (`eytb_failures`) ve ayrı ömür: bu bir **kapı kararı** değil, cihazın
     * o anki hâlinin sayısıdır — denetim kaydına ([denialLog]) karışmaz
     * (`PlayerFailure` KDoc'undaki sınır). Video kimliği/kanal yok, yalnız üç tür.
     */
    internal val failureCounts = PrefsFailureCountStore(context)

    /** Defter + çıpa deposu. Açılışta bir kez okunur — **profil başına** satır kümesi. */
    internal val journal: SqliteBudgetJournal = SqliteBudgetJournal(context)

    /**
     * **İzleme geçmişi** deposu (ticket 12): devam konumu + "tekrar izle" satırları.
     *
     * Ayrı dosya (`eytb_watch.db`), ayrı yazma sıklığı (10 sn) ve ayrı ömür: bütçe
     * kaydıyla aynı tabloya girmek, birinin göçünü diğerine taşımak olurdu. Satır
     * `profile_id` taşıyor (ADR-0006): iki kardeş birbirinin geçmişini görmez.
     */
    internal val watchJournal: SqliteWatchJournal = SqliteWatchJournal(context)

    /**
     * **Yerel oynatma listeleri** deposu (ticket 21) — ayrı dosya (`eytb_playlists.db`).
     *
     * Ayrı dosya çünkü `eytb-index.db` `fallbackToDestructiveMigration` ile silinebilir ve
     * bütçe de bu yüzden ayrı dosyada: kullanıcı verisi kaybolabilecek bir dosyaya konmaz.
     * Satır `profile_id` taşıyor (ADR-0006): iki kardeş birbirinin listelerini görmez.
     */
    internal val playlistJournal: SqlitePlaylistStore = SqlitePlaylistStore(context)

    /**
     * **Denetim kaydı** deposu (ticket 18) — ayrı dosya (`eytb_audit.db`).
     *
     * Kapının reddettiği denemeleri yazan taraf burasıdır: `:gate` olayı bildirir
     * ([dev.eytb.gate.DenialRecorder]), saat ve profil buradan gelir. [content]'ten **önce**
     * kuruluyor çünkü kapı kurulurken yazıcı olarak bu alan geçiyor.
     */
    internal val denialLog = SqliteDenialLog(context)

    /**
     * Bellekteki tek kopya — arayüz buradan okur, servis buraya yazar.
     *
     * `PlaybackRuntime.watch` ile **aynı** örnek: ikinci bir örnek, oynatmanın yazdığı
     * satırı feed'in görmemesi demek olurdu.
     */
    val watch = PlaybackRuntime.watch

    init {
        // **İlerleme bandı itmeli tazelensin** (denetim `feed-cards.md` #3): depo yazınca
        // abone haber veriyor, kart 30 sn'lik saati beklemiyor. Toplu değişimde (`null`:
        // hidratlama, profil silme, geçmişi temizleme) bütün sayaçlar artıyor.
        //
        // **Ana thread'e post**: kutu IO'da kuruluyor, yani bu geri çağrı hem açılış
        // hidratlamasından (IO) hem oynatıcıdan (main) gelebiliyor. Compose durumunu yazan
        // tek yol `mainHandler`; `post` FIFO olduğu için hidratlamanın sıfırlaması geri
        // yükleme bitmeden oynatılan yayından **önce** koşar (sıra test ediliyor).
        watch.observeChanges { row ->
            mainHandler.post {
                if (row == null) {
                    WatchProgressRevisions.reset()
                } else {
                    WatchProgressRevisions.mark(row.video)
                }
            }
        }
    }

    private val restored: List<BudgetSnapshot> = runCatching { journal.read() }
        .onFailure { android.util.Log.e("EytbApp", "bütçe kaydı okunamadı", it) }
        .getOrDefault(emptyList())

    /** Bütçe defteri: tek örnek, her motor onu paylaşır; profil ayrımı anahtarda. */
    internal val ledger = BudgetLedger()

    /**
     * **Güvenilir saat** — tek örnek. İki örnek iki ayrı zaman çizgisi demek olurdu ve
     * saat ileri sarma hilesi tam bu yüzden geri gelirdi. `System.nanoTime()` **değil**:
     * derin uykuda ilerlemez (bkz. `:policy/TrustedClock`).
     *
     * Diskte çıpa varsa oradan, yoksa sıfırdan. Çıpadan doğmak, süreç öldüğünde zamanın
     * da geri sarmasını engeller — bütçenin sıfırlanmaması bunun ikinci yarısıdır.
     *
     * **Saat dilimi cihaz düzeyi sabit ayardan gelir** (ticket 78): `ZoneId.systemDefault()`
     * değil `ParentStore.deviceZone()`. Android dilimi değişse bile pencere kaymaz.
     * **Son doğrulanmış gün/an** da diskten okunur (ticket 79): çevrimdışı yeniden
     * başlatmada yeni gün açılmaz.
     */
    val clock: TrustedClock = run {
        val zone = store.deviceZone()
        val baseline = store.clockBaselineDay()
            ?: LocalDate.now(zone).also { store.saveClockBaselineDay(it) }
        val validatedAt = store.clockValidatedAt()
        val serverSeen = store.clockServerSeen()
        restored.firstOrNull()?.anchor?.toAnchor()?.let { anchor ->
            TrustedClock.fromAnchor(
                anchor = anchor,
                zone = zone,
                wallNow = { Instant.now() },
                elapsedNow = { Duration.ofMillis(SystemClock.elapsedRealtime()) },
                bootNow = { bootCount() },
                baselineDay = baseline,
                lastValidatedAt = validatedAt,
                lastServerSeen = serverSeen,
            )
        } ?: TrustedClock.fresh(
            zone = zone,
            wallNow = { Instant.now() },
            elapsedNow = { Duration.ofMillis(SystemClock.elapsedRealtime()) },
            bootNow = { bootCount() },
            baselineDay = baseline,
            lastValidatedAt = validatedAt,
            lastServerSeen = serverSeen,
        )
    }

    /**
     * `:app` extractor'a değil, yalnızca `HttpFetcher` arayüzüne bağlı.
     *
     * `Offline` sarmalayıcısı **varyanta göre** geliyor (`ParentSeed` ile aynı desen):
     * debug'da `op offline on` bayrağını okuyup isteği anında düşürebilen bir kat,
     * release'te hiçbir şey — delegasyonu aynen döner, ağ yolu tek kat kalır.
     */
    /**
     * #60: ağ süresi sayacı. Yalnız **ölçüm** — isteği değiştirmiyor; `Offline` katının
     * altında duruyor ki çevrimdışı bayrak açıkken ağ payı 0 çıksın.
     *
     * Ticket 79: `ServerTimeFetcher` mevcut yanıtın `Date` başlığını gözler; ek istek yok.
     */
    internal val timedFetcher = TimedFetcher(
        ServerTimeFetcher(HttpsFetcher()) { server -> onServerTimeObserved(server) },
    )

    internal val fetcher: dev.eytb.data.HttpFetcher = Offline.fetcher(timedFetcher)

    /** Sunucu `Date` başlığından gelen an (ticket 79): güvenilir saatin üst sınırı. */
    private fun onServerTimeObserved(server: Instant) {
        // Belirgin **geri** düzeltmede (duvar saati hilesi) döngü anahtarı değişebilir:
        // eski döngünün tüketimi yeni anahtara taşınır ki doğrulama süre iade etmesin.
        // İleri doğrulama yeni günü meşru açar; o yüzden yalnız geri düzeltmede taşınır.
        val beforeTrusted = clock.tick().instant
        val backward = Duration.between(server, beforeTrusted) > Duration.ofSeconds(2)
        val profiles = if (backward) store.profiles() else emptyList()
        val oldKeys = profiles.associate { it.id to cycleKeyFor(it, beforeTrusted, clock.zone) }

        val observation = runCatching { clock.observeServerTime(server) }
            .onFailure { android.util.Log.w("EytbApp", "sunucu saati uygulanamadı", it) }
            .getOrNull() ?: return
        if (observation.stale) {
            android.util.Log.d("EytbApp", "bayat sunucu saati yok sayıldı: $server")
        }
        observation.anomaly?.let { android.util.Log.i("EytbApp", "saat düzeltmesi: $it") }

        // Monoton sunucu tabanı diske en çok dakikada bir yazılır (ADR-0019): bayat Date'ler
        // süreç yeniden başladıktan sonra da yok sayılsın. Saniyeye yuvarlanır (taban geriye
        // yuvarlanır — muhafazakâr yön).
        if (!observation.stale) {
            val persisted = store.clockServerSeen()
            val candidate = Instant.ofEpochSecond(server.epochSecond)
            if (persisted == null || candidate.isAfter(persisted.plusSeconds(60))) {
                store.saveClockServerSeen(candidate)
            }
        }

        if (backward) {
            for (profile in profiles) {
                val old = oldKeys[profile.id] ?: continue
                val new = cycleKeyFor(profile, observation.trusted, clock.zone) ?: continue
                if (old != new) ledger.carry(old, new)
            }
        }

        // Yalnız gün değişince (ilk doğrulama ya da yeni gün) diske yaz: her yanıtta
        // commit etmek gereksiz; aynı günün tekrarı doğrulanmış günü değiştirmez.
        if (observation.dayChanged) {
            store.saveClockValidatedAt(server)
            mainHandler.post { bump() }
        }
    }

    /**
     * Milisaniye → dakika → **kaydedildiği andaki profilin** defter hanesi. Kanal bilgisi
     * buradan geçer; `null` = kanal bilinmeyen süre (feed'de gezinme).
     */
    internal val meter = UsageMeter(
        profileOf = { store.activeProfileId() },
        record = { profile, minutes, channel -> record(profile, minutes, channel) },
    )

    /** Defter + kırpıntı + çıpa: geri yükleme ve 60 s'lik yazma. */
    internal val persister = BudgetPersister(
        journal = journal,
        ledger = ledger,
        meter = meter,
        anchorOf = { clock.anchor() },
        cycleOf = { profile, instant -> cycleOf(profile, instant) },
        profiles = { store.profileIds() },
    )

    /**
     * Süre muhasebesi: `elapsedRealtime()` — derin uykuda da ilerler. `:playback`'te,
     * çünkü orada Android'sız test edilebiliyor.
     */
    internal val accountant = SessionAccountant(
        elapsedNow = { SystemClock.elapsedRealtime() },
        sink = { watchedMillis, channel -> meter.recordMillis(watchedMillis, channel) },
    )

    /** Oynatma sürerken/uygulama açıkken verilen karar — tek eşleme noktası. */
    internal val enforcer = PlaybackEnforcer(
        decide = { channel -> engine().decideChannel(channel) },
        decideSession = { engine().decideSession() },
    )

    /** Uygulama önplanda mı — `ProcessLifecycleOwner` yazar, süpervizör okur. */
    @Volatile
    private var foreground = false

    /**
     * **Kilit** gerekçesi; `null` = serbest. `EytbRoot` bunu okur.
     *
     * Politika kararı süpervizör thread'inde verilir, buraya main thread'e post edilir:
     * Compose durumunu yazma işi arayüz thread'inde kalır.
     */
    var lockReason: DenyReason? by mutableStateOf(null)
        private set

    internal val supervisor = SessionSupervisor(
        accountant = accountant,
        persister = persister,
        enforcer = enforcer,
        clock = clock,
        onLockChanged = { reason -> mainHandler.post { lockReason = reason } },
        // Ebeveyn modu açıkken ve kilitliyken sayılmaz: ölçülen şey çocuğun süresidir.
        countsAsChildForeground = { foreground && !session.unlocked && lockReason == null },
    )

    /** **Ebeveyn modu**'nun açık/kapalı hâli — bellekte. */
    val session = ParentSession(store, clock)

    /**
     * Ayar sürümü. Arayüz bunu okur; yazan her metot artırır. `Snapshot` tabanlı
     * gözlemlenebilirlik için tek ihtiyaç duyulan şey bir `Int` — Flow/LiveData yok.
     */
    var revision: Int by mutableIntStateOf(0)
        private set

    /**
     * **Günlük güncelleme popup'ı** için bulunan yeni sürüm; `null` = popup yok. Günlük
     * denetim arka plan iş parçacığında bulur, buraya ana iş parçacığından yazar; `EytbRoot`
     * okur ve modal dialog gösterir. Kullanıcı "Daha sonra" derse [dismissUpdatePrompt] temizler.
     */
    internal var pendingUpdate: UpdateInfo? by mutableStateOf(null)
        private set

    /** Aynı anda tek günlük güncelleme denetimi. */
    private val updateCheckRunning = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Aynı anda tek anonim sayaç isteği (ADR-0041). */
    private val usagePingRunning = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * **Liste süzgeci makbuzları** (ticket 36): "allowlist dışı kanalın videosu listeden
     * düştü" iddiasının cihazdaki kanıtı. Yalnız son 24 kayıt, bellek içinde.
     */
    internal val playlistFilters = PlaylistFilterLog()

    /**
     * **Kapılı** içerik kaynağı. Ham `NewPipeContentSource` uygulamaya verilmez:
     * tek yol kuralı (ADR-0001). Motor her kararda yeniden kurulur (sınıf KDoc'u).
     *
     * Tavan parametresi (ticket 17) **kapının arkasında**: `streamHeightCap()` her oynatmada
     * okunuyor, `ContentSource` imzası değişmiyor ve tavan yalnız parça **seçimini**
     * daraltıyor — izin/ret kararı hâlâ `GatedContentSource`'ta (ADR-0001).
     */
    /**
     * Extractor'a dayanan kaynak — **iki yüzeyin ortak alt katmanı** (ticket 49).
     *
     * Tek örnek: içerik kapısı ([content]) ve yalnız künye veren [channelDirectory]
     * aynı kaynağı paylaşır, böylece "ikinci bir extractor" (ikinci bir `/c/`, `/user/`
     * çözme kuralı) doğmaz. Ayrı olan şey kaynak değil, **arayüz**: künye yolu videoya
     * ulaşan bir metot taşımaz (`:gate/ChannelDirectory.kt`).
     */
    /** WebPO (BotGuard) PO-token üretimi için oturumluk WebView değerlendiricisi. */
    private val webPoEvaluator = WebViewPoEvaluator(context)

    /** WebPO PO-token tedarikçisi: aynı `fetcher` (Offline/sayaç katları) + WebView JS. */
    val poTokenProvider = WebPoTokenProvider(
        fetch = { method, url, headers, body -> fetcher.execute(method, url, headers, body) },
        jsEval = webPoEvaluator::evaluate,
        closeJs = webPoEvaluator::close,
        // Sayfa challenge'ı WebView motorunun kendi UA'sıyla çalışır; ana sayfa GET'i ve
        // WAA POST'ları da aynı UA'yı taşımalı (Flow `PagePoToken`).
        browserUserAgent = webPoEvaluator.userAgent,
        onDebug = { android.util.Log.i("EytbPo", it) },
    )

    private val extractor =
        NewPipeContentSource(
            fetcher = fetcher,
            // `CodecCapability` **geçilmeli**: ürün kararı AV1 → VP9 → H.264 ve cihaz
            // `c2.qti.av1.decoder` bildiriyor. Geçilmezse varsayılan (VP9+H264) devreye
            // girer ve AV1 hiç teklif edilmez — sessiz bir geri dönüş.
            videoHeightCap = { streamHeightCap() },
            supportedVideoCodecs = CodecCapability.supportedVideoCodecs(),
            // web_embedded yedeğinin n-sig çözücüsü: yt-dlp-ejs scriptleri WebView'un V8
            // motorunda çalışır (JS motoru olmadan yedek akışların URL'i 403 dönüyor).
            jsEvaluator = WebViewJsEvaluator(context),
            // WebPO PO-token (SABR 60 s sonrası attestation): `web_embedded` visitorData'ya bağlı
            // streaming tokeni WebView BotGuard akışıyla üretir; sağlayıcı yokken akış 60 s'de durur.
            poTokenProvider = poTokenProvider,
            // `preprocessed_player` kalıcılığı (ADR-0027): süreç yeniden başlayınca ~2.9 MB
            // ön-işlenmiş player yeniden üretilmez (filesDir/yt-preprocessed, sha256 ad).
            preprocessedStore =
                dev.eytb.FilePreprocessedStore(java.io.File(context.filesDir, "yt-preprocessed")),
            // Player JS kalıcılığı (cross-launch): 2 MB base.js sonraki açılışlarda diskten
            // okunur (filesDir/yt-playerjs, sha256 ad, en fazla 2 dosya LRU).
            playerJsStore =
                dev.eytb.FilePlayerJsStore(java.io.File(context.filesDir, "yt-playerjs")),
        )

    /**
     * **Kanal dizini** (ticket 49) — allowlist yönetiminin künye yüzeyi.
     *
     * İçerik kapısından **ayrı** ve `GatedContentSource`'un **üstünden değil**, extractor'ın
     * üstünden: içe aktarma kendi kendini kilitliyordu (`content.resolveChannel` → kapı →
     * "kanal izinli değil"). Bu bir atlatma **değil**: buradan dönen tür yalnız
     * `ChannelLookup` (kimlik + ad), yani video/akış/indirme bu yoldan çıkamaz; içerik hâlâ
     * tek yoldan, [content] üzerinden geçer ve kapı orada karar verir (ADR-0001).
     * Çocuk modunda **kapalı**: [session] kilidi açık değilse dizin `null` döner.
     */
    val channelDirectory: dev.eytb.gate.ChannelDirectory =
        dev.eytb.gate.ParentModeChannelDirectory(
            delegate = dev.eytb.data.ExtractorChannelDirectory(extractor),
            isUnlocked = { session.unlocked },
        )

    val content: ContentSource =
        GatedContentSource(
            // **Hepsi adlandırılmış**: `supportedVideoCodecs` sondaki lambda'dan önce
            // geliyor; konumsal vermek `Set<String>`i lambda sanıp derlemeyi kırıyordu.
            //
            // **Ortak örnek**: [extractor] yukarıda bir kez kuruluyor; kapı onu sarar.
            delegate = extractor,
            engineProvider = { engine() },
            // **Denetim kaydı** (ticket 18): kapı reddi bildirir, karar değişmez. Profil ve
            // zaman **o anda** okunur: kayıt, denemenin yapıldığı profile yazılmalı.
            denial = dev.eytb.gate.DenialRecorder { attempt ->
                runCatching { denialLog.record(store.activeProfileId(), now(), attempt) }
                    .onFailure { android.util.Log.e("EytbApp", "denetim kaydı", it) }
            },
            // **Liste süzgeci makbuzu** (ticket 36, ADR-0007): süzgeç her liste açılışında
            // kaç öğenin geldiğini/kaldığını bildiriyor. Karar değişmiyor — makbuz bir yan
            // etki; yazıcı patlarsa süzgeç yine uygulanmış olur.
            playlistFilter = dev.eytb.gate.PlaylistFilterSink { receipt ->
                runCatching {
                    playlistFilters.record(receipt)
                    PlaylistFilterLog.log(receipt)
                }.onFailure { android.util.Log.e("EytbApp", "liste süzgeci kaydı", it) }
            },
        )

    /**
     * **RSS tazelik okuyucusu** (ticket 25 · 29) — kanal başına tek GET, extractor yok.
     *
     * Kanallar sekmesinin "son video ne zaman" probu (ve indeks tarayıcısının aynı yolu)
     * paylaşılan [fetcher] üzerinden gider: `Offline` bayrağı ve zaman sayacı aynen geçerli.
     * [ContentSource]'tan ayrıdır çünkü buradan `VideoSummary`/akış gibi **içerik çıkmaz** —
     * yalnız `publishedAt` tazelik sinyali okunur (ADR-0001; `:gate/ChannelFeedSource`
     * zaten bu ayrım için var ve `GatedContentSource`'un feed metodu yok). Çağıran
     * [ChannelsTab] yalnız allowlist'teki kanallar için sorar; yedek extractor yolu
     * ([content] üzerinden `latestUploads`) kapıdan geçmeye devam eder.
     */
    val channelFeedSource: ChannelFeedSource by lazy { RssChannelFeed(fetcher) }

    // ------------------------------------------------------------- arama indeksi (06 · 26)

    /**
     * İndeks bağlantısı — **tek örnek**. Arama, tarama, feed havuzu ve sıfırlama aynı
     * dosyayı paylaşıyor; ikinci bir `EytbIndexDatabase` ikinci bir göç yolu olurdu.
     * `by lazy` **delegate** olarak tutuluyor çünkü sıfırlama "açıldı mı" sorusunu sormalı
     * (açılmamışsa kapatılacak bir şey yok, dosya yine gider).
     */
    internal val indexDbDelegate = lazy { dev.eytb.index.room.EytbIndexDatabase.open(context) }

    internal val indexDb: dev.eytb.index.room.EytbIndexDatabase by indexDbDelegate

    val index: dev.eytb.index.room.RoomVideoSearchIndex by lazy {
        dev.eytb.index.room.RoomVideoSearchIndex(indexDb)
    }

    // ------------------------------------------------------------------ holder'lar (64)

    /**
     * Paylaşılan grafiğin üstündeki bölümler. Hepsi `by lazy` ve `AppContainer`'ı kurucu
     * argümanı olarak alıyor: **kendi bağlantılarını, saatlerini, extractor'larını
     * kurmuyorlar**. Sıralama önemli değil — hiçbiri diğerinin alanına dokunmuyor.
     */
    internal val downloads by lazy { DownloadHolder(this) }
    internal val indexer by lazy { IndexHolder(this) }
    internal val searchIndex by lazy { SearchHolder(this) }
    internal val lists by lazy { ListHolder(this) }
    internal val watchHistory by lazy { HistoryHolder(this) }
    internal val auditLog by lazy { AuditHolder(this) }
    internal val profileOps by lazy { ProfileHolder(this) }
    internal val channels by lazy { ChannelHolder(this) }
    internal val feed by lazy { FeedHolder(this) }
    internal val settings by lazy { SettingsHolder(this) }
    internal val appearance by lazy { AppearanceHolder(this) }
    internal val pin by lazy { PinHolder(this) }

    /** Saat dilimi + saat doğrulama vanası (ticket 78 · 79). */
    internal val clockOps by lazy { ClockHolder(this) }

    /** İlk açılış tanıtımının bayrağı (ticket 51) — `intro_seen`, cihaz düzeyinde. */
    internal val intro by lazy { IntroHolder(this) }
    internal val playback by lazy { PlaybackHolder(this) }
    internal val reset by lazy { ResetHolder(this) }

    init {
        // Geri yükleme: diske yazılmış dakikalar ve dakika kırpıntısı deftere geri oynatılır.
        if (restored.isNotEmpty()) persister.restore(restored)
        android.util.Log.i(
            "EytbApp",
            "geri yükleme: ${restored.size} profil satırı " +
                restored.joinToString("; ") {
                    "${it.profile}: döngü=${Instant.ofEpochMilli(it.cycleStartMs)} " +
                        "toplam=${it.totalMinutes}dk kanallar=${it.channelMinutes}"
                } +
                " çıpa=${restored.firstOrNull()?.anchor?.trustedMs?.let { Instant.ofEpochMilli(it) } ?: "-"} " +
                "boot=${restored.firstOrNull()?.anchor?.bootCount ?: -99}",
        )

        // Servisler `ContentSource`'u buradan okur. Aynı örnek olması şart.
        PlaybackRuntime.install(content)

        // **"Önce hızlı aç"** tercihi (ADR-0038): açılışta depodan servis köprüsüne senkronlanır
        // (ayarlardaki anahtar değişince `EytbPlayerScreen` aynı değişkeni günceller).
        PlaybackRuntime.fastStartEnabled = store.preferAutoQuality()

        // İzleme geçmişi: konum artık süreç ölümünde kaybolmaz. Saat **güvenilir** saat:
        // "en son yarıda kalan" sırası cihaz saatiyle oynanarak bozulmamalı.
        PlaybackRuntime.installWatch(watchJournal, nowMs = { now().toEpochMilli() })

        // Arıza sayacı (ticket 77): diskten geri yüklenir, saat **güvenilir** saat. Böylece
        // `op reset` sonrası sıfır, ve cihaz saati geri alınınca kova penceresi kaymaz.
        dev.eytb.playback.PlayerFailureCounts.install(failureCounts) { now() }

        // Açılışta **aktif** profil hidratlanır: feed'in ilk karesinde "tekrar izle"
        // satırları hazır olmalı. Disk okuması yalnız burada, profil değişiminde ve
        // servisin hazırlama anında yapılır — UI asla diske gitmez.
        watch.hydrate(store.activeProfileId())

        // Oynatma servisi **politika sorusu sormuyor** artık (muhasebe ve karar burada);
        // bu bağ yalnızca fail-closed koruma olarak duruyor: kurulmamışsa servis hiçbir
        // şey oynatmaz (`PlaybackService.resolveStreams`).
        PlaybackRuntime.installPolicy { engine() }

        // Kuyruk ön-hazırlama (ADR-0027): sıradaki öğenin akışı arka planda çözülür — kapıdan
        // geçer (`content.streams`), önbellekleri ısıtır. Veri tasarrufu açıkken ya da
        // çevrimdışıyken YAPILMAZ (embedded + player JS indirmesi birkaç MB).
        PlaybackRuntime.installPrewarm { id ->
            if (!store.dataSaver() && !Offline.enabled) {
                Thread({
                    runCatching { content.streams(VideoId(id)) }
                }, "eytb-prewarm").apply {
                    isDaemon = true
                    start()
                }
            }
        }

        // Oynatma kenarı: arka planda ses başladığında/bitince süpervizör uyanmalı —
        // yoksa uygulama arka plandayken çalan saat bütçeye hiç işlemezdi.
        PlaybackRuntime.addPlayingListener { supervisor.poke() }

        downloads.install()

        supervisor.start()
    }

    /** **Açılış taraması** (ticket 29) — [EytbApplication] kurulumdan sonra bir kez çağırır. */
    fun startIndexOnLaunch() {
        indexer.startOnLaunch()
    }

    // ------------------------------------------------------------------- indirme

    /** Aktif profilin (ya da verilen profilin) indirme kütüphanesi. Diske dokunur: **IO**'da. */
    fun downloadLibrary(profile: ProfileId = store.activeProfileId()): LocalLibrary =
        downloads.library(profile)

    /**
     * Bir indirmenin oynatılabilirlik kapısı — kütüphane başına, motor her kararda tazen
     * (`LocalPlaybackGate` KDoc'u). Arayüz bununla "kanal çıktı mı" sorusunu **karar**
     * olarak soruyor; listeyi süzen şey [downloadRows].
     */
    fun localGate(profile: ProfileId = store.activeProfileId()): LocalPlaybackGate =
        downloads.gate(profile)

    fun downloadStatus(videoId: VideoId): DownloadStatus = downloads.status(videoId)

    fun downloadPlan(videoId: VideoId, optionId: String? = null): DownloadSpec =
        downloads.plan(videoId, optionId)

    fun downloadOptions(videoId: VideoId): List<DownloadOption> = downloads.options(videoId)

    fun startDownload(videoId: VideoId, optionId: String? = null) = downloads.start(videoId, optionId)

    fun cancelDownload() = downloads.cancel()

    fun deleteDownload(videoId: VideoId): Boolean = downloads.delete(videoId)

    fun deleteAllDownloads(): Int = downloads.deleteAll()

    fun downloadCount(profile: ProfileId): Int = downloads.count(profile)

    internal fun downloadRows(): List<DownloadRow> = downloads.rows()

    fun hiddenDownloadCount(): Int = downloads.hiddenCount()

    // --------------------------------------------------------------- yaşam döngüsü

    /**
     * **Arka planda oynatma izni.** Bugün `false`: uygulamadan çıkılınca ses durur.
     * Tek bayrak, tek yer ([PlaybackHolder]).
     */
    var backgroundPlaybackAllowed: Boolean
        get() = playback.backgroundPlaybackAllowed
        set(value) {
            playback.backgroundPlaybackAllowed = value
        }

    /** Arka plana düşünce oynatmayı durdurur (izin yoksa). */
    fun stopPlaybackIfBackgroundDisallowed() = playback.stopIfBackgroundDisallowed()

    // ------------------------------------------------------------ veri sıfırlama (45)

    /** **Tüm veriyi sıfırla** (ticket 45) — gerekçe ve sıra [ResetHolder.resetAllData]. */
    fun resetAllData(): ResetReport = reset.resetAllData()

    /**
     * İndeks dosyasını kapatır ve siler. `by lazy` açılmamışsa kapatılacak bir şey yok,
     * dosya yine gider.
     */
    internal fun wipeIndexDatabase(): Boolean {
        if (indexDbDelegate.isInitialized()) runCatching { indexDbDelegate.value.close() }
        return context.deleteDatabase(dev.eytb.index.room.EytbIndexDatabase.NAME)
    }

    // ------------------------------------------------- yerel arama indeksi (06 · 26)

    /** Arama — yalnız yerel indeks (ADR-0003). Sorgu başına taze allowlist ([SearchHolder]). */
    val videoSearch: dev.eytb.index.room.VideoSearch get() = searchIndex.videoSearch

    fun search(text: String): dev.eytb.index.room.SearchPage = searchIndex.search(text)

    fun searchWithLimit(text: String, limit: Int): dev.eytb.index.room.SearchPage =
        searchIndex.searchWithLimit(text, limit)

    /** Tarama ilerlemesinin arayüz sürümü — ebeveyn ekranı bunu okur (`IndexHolder`). */
    val sweepRevision: Int get() = indexer.sweepRevision

    fun indexSweeps(): List<dev.eytb.index.room.ChannelSweep> = indexer.sweeps()

    fun indexStatus(): dev.eytb.index.room.IndexStatus = indexer.status()

    fun startIndexing(force: Boolean = false) = indexer.start(force)

    fun cancelIndexing() = indexer.cancel()

    fun resetIndex() = indexer.reset()

    fun sweepBlocking(force: Boolean) = indexer.sweepBlocking(force)

    fun onForegroundChanged(isForeground: Boolean) {
        foreground = isForeground
        supervisor.onVisibilityChanged(isForeground)
        if (!isForeground) supervisor.flushNow(reason = "arka plan")
    }

    /** Süreç ölmeden önce son yazma — `Application`/etkinlik kenarında çağrılır. */
    fun flushBudget(reason: String = "kenar") {
        supervisor.flushNow(reason)
    }

    /** Bugünün kullanımı: **aktif** profilin toplamı + **kanal başına kullanım**. Veli okur. */
    fun usageToday(): Usage = settings.usageToday()

    /**
     * Son **7 günün** oynatma arıza sayıları: tür → kaç kez (ticket 77).
     *
     * Boş harita "hiç arıza yok" demektir; tür adı ekran metni değil enum adıdır, yani
     * ebeveyn satırı (ticket 76) ile ölçüm arasında tek bir çeviri katmanı kalır.
     */
    fun failureSummary(): Map<dev.eytb.playback.FailureKind, Int> =
        dev.eytb.playback.PlayerFailureCounts.weekly()

    // ------------------------------------------------------------- tanılama (76 · 80)

    /** Dışa aktarma dizini — `res/xml/crash_paths.xml` ile aynı yol, tek sabitten. */
    private val diagnosticsExportDir by lazy {
        java.io.File(context.filesDir, dev.eytb.crash.Diagnostics.EXPORT_DIR)
    }

    /**
     * Veli kartının tek arka ucu: çökme kayıtları (`crash/`) + dışa aktarma dizini.
     * Kart kendi dosya yolunu **kurmuyor**; iki dizin de buradan geçiyor ki "veli ne
     * sildi" ile "program nereye yazdı" aynı yer olsun.
     */
    private val diagnostics by lazy {
        dev.eytb.crash.Diagnostics(
            store = CrashRecorder.store(context),
            exportDir = diagnosticsExportDir,
        )
    }

    /** Kartın satırı: kayıt sayısı, toplam görülme, en son ne zaman (ticket 76). */
    fun diagnosticsSummary(): dev.eytb.crash.CrashDigest = diagnostics.digest()

    /** Çıkış nedenleri özeti: `crash/` dosyalarındaki `ProcessExit:<SEBEP>` başlıklarından. */
    private fun exitReasonCounts(): Map<String, Int> {
        val counts = sortedMapOf<String, Int>()
        for (file in runCatching { diagnostics.files() }.getOrDefault(emptyList())) {
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: continue
            val header = text.substringBefore("---")
            var reason: String? = null
            var seen = 1
            for (line in header.lineSequence()) {
                when {
                    line.startsWith("exception: ProcessExit:") ->
                        reason = line.removePrefix("exception: ProcessExit:").trim().ifBlank { "OTHER" }
                    line.startsWith("count: ") ->
                        seen =
                            line.removePrefix("count: ").trim().removePrefix("×")
                                .toIntOrNull()?.coerceAtLeast(1) ?: 1
                }
            }
            reason?.let { counts.merge(it, seen, Int::plus) }
        }
        return counts
    }

    /**
     * Tek düz metin raporun girdisi (ticket 80 + 2026-12-17 ayrıntı). İzleme geçmişi, arama
     * terimi ve başarılı izlemelerin başlığı buraya hiç okunmaz; video başlığı **yalnız**
     * arıza günlüğünden (`recentFailures`) gelir. Çökme dosyaları redakte edilmiş tam
     * içerikleriyle eklenir.
     */
    internal fun diagnosticsReportInput(): ReportInput {
        val env = CrashRecorder.environment(context)
        val digest = diagnosticsSummary()
        val usage = usageToday()
        val window = window()
        val index = runCatching { indexStatus() }.getOrNull()
        val rows = runCatching { downloadRows() }.getOrDefault(emptyList())
        val failures =
            failureSummary()
                .filterValues { it > 0 }
                .mapKeys { DiagnosticsTexts.label(it.key) }
        val failureEvents =
            runCatching {
                dev.eytb.playback.PlayerFailureCounts.recentFailures().map { event ->
                    FailureEntry(
                        atMs = event.atMs,
                        kind = DiagnosticsTexts.label(event.kind),
                        videoId = event.videoId,
                        title = event.title,
                        sourcePath = event.sourcePath,
                        option = event.option,
                        positionMs = event.positionMs,
                        detail = event.detail,
                    )
                }
            }.getOrDefault(emptyList())
        val crashRecords = runCatching { diagnostics.records() }.getOrDefault(emptyList())
        return ReportInput(
            packageName = context.packageName,
            versionName = env.appVersionName,
            versionCode = env.appVersionCode,
            buildType = env.appBuildType,
            deviceModel = env.deviceModel,
            androidRelease = env.androidRelease,
            sdkInt = env.sdkInt,
            deviceMaker = env.deviceMaker,
            deviceAbi = env.deviceAbi,
            profileCount = store.profileIds().size,
            channels = allowlist().map { id -> ChannelEntry(name = channelLabel(id), id = id.value) },
            windowStart = window?.start?.toString(),
            windowEnd = window?.end?.toString(),
            dailyBudgetMinutes = budget()?.value,
            usedTodayMinutes = usage.total.value,
            remainingTodayMinutes = usage.remaining?.value,
            crashFileCount = digest.fileCount,
            crashTotalSeen = digest.totalSeen,
            crashLastSeenMs = digest.lastSeenMs,
            exitReasons = exitReasonCounts(),
            indexedChannels = index?.trackedChannels ?: 0,
            indexedVideos = index?.videoCount ?: 0,
            downloadsReady = rows.count { it.status == DownloadStatus.READY },
            downloadsFailed = rows.count { it.status == DownloadStatus.FAILED },
            downloadsActive = rows.count { it.status == DownloadStatus.ACTIVE },
            downloadsHidden = runCatching { hiddenDownloadCount() }.getOrDefault(0),
            failureCounts = failures,
            nowMs = System.currentTimeMillis(),
            crashRecords = crashRecords,
            failureEvents = failureEvents,
        )
    }

    /**
     * Tek dosya düz metin rapor (UTF-8) yazar; çökme kaydı olmasa da mümkün (ticket 80).
     * Önceki dışa aktarmaları siler; `FileProvider` yalnız bu dosyayı paylaşır.
     */
    fun exportDiagnostics(): java.io.File? {
        val report = buildDiagnosticsReport(diagnosticsReportInput())
        val exportDir = diagnosticsExportDir
        if (!exportDir.exists() && !exportDir.mkdirs()) return null
        exportDir.listFiles()?.forEach { it.delete() }
        val target = java.io.File(exportDir, dev.eytb.crash.Diagnostics.EXPORT_NAME)
        val tmp = java.io.File(exportDir, dev.eytb.crash.Diagnostics.EXPORT_NAME + ".tmp")
        return runCatching {
            tmp.writeText(report, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(report, Charsets.UTF_8)
                tmp.delete()
            }
            target
        }.getOrNull()
    }

    /** "Sil": çökme dosyaları + dışa aktarma kopyaları. Silinen dosya sayısı döner. */
    fun deleteDiagnostics(): Int = diagnostics.clear()

    /** Verilen profilin kullanımı — silme onayı ve "hangi çocuk ne kadar" için. */
    fun usageOf(profile: ProfileId): Usage = settings.usageOf(profile)

    // ------------------------------------------------------------ denetim kaydı (18)

    fun denials(limit: Int = SqliteDenialLog.SHOWN): List<DenialView> = auditLog.denials(limit)

    fun denialCount(): Int = auditLog.count()

    fun clearDenials(): Int = auditLog.clear()

    // -------------------------------------------------------------------- geçmiş

    /** **Geçmiş** kayıt sayısı — profil **silme onayı**'nın sayısı (ADR-0006). */
    fun historyCount(profile: ProfileId): Int = watchHistory.count(profile)

    /** **Liste** sayısı — profil silme onayı (ticket 21). Geçmişle aynı sözleşme. */
    fun playlistCount(profile: ProfileId): Int = lists.count(profile)

    fun continueWatching(limit: Int = CONTINUE_WATCHING_LIMIT): List<WatchRow> =
        watchHistory.continueWatching(limit)

    fun watchRows(): List<WatchRow> = watchHistory.watchRows()

    fun history(): HistorySections = watchHistory.history()

    fun deleteHistory(video: VideoId): WatchRow? = watchHistory.deleteHistory(video)

    fun clearHistory() = watchHistory.clearHistory()

    fun restoreHistory(row: WatchRow) = watchHistory.restoreHistory(row)

    // ------------------------------------------------------------------ listeler (21)

    fun playlists(): List<Playlist> = lists.playlists()

    fun playlist(id: PlaylistId): Playlist? = lists.playlist(id)

    fun playlistItems(id: PlaylistId): VisibleItems = lists.playlistItems(id)

    fun rawPlaylistItems(id: PlaylistId): List<PlaylistItem> = lists.rawPlaylistItems(id)

    fun createPlaylist(name: String): Playlist? = lists.createPlaylist(name)

    fun renamePlaylist(id: PlaylistId, name: String): Boolean = lists.renamePlaylist(id, name)

    fun deletePlaylist(id: PlaylistId): Boolean = lists.deletePlaylist(id)

    fun movePlaylist(id: PlaylistId, delta: Int): Boolean = lists.movePlaylist(id, delta)

    fun addToPlaylist(
        playlistId: PlaylistId,
        videoId: VideoId,
        channelId: ChannelId,
        title: String,
        durationSeconds: Long,
        thumbnailUrl: String?,
    ): AddOutcome = lists.addToPlaylist(playlistId, videoId, channelId, title, durationSeconds, thumbnailUrl)

    fun removeFromPlaylist(playlistId: PlaylistId, videoId: VideoId): PlaylistItem? =
        lists.removeFromPlaylist(playlistId, videoId)

    fun restorePlaylistItem(playlistId: PlaylistId, item: PlaylistItem) =
        lists.restorePlaylistItem(playlistId, item)

    fun movePlaylistItem(playlistId: PlaylistId, videoId: VideoId, delta: Int): Boolean =
        lists.movePlaylistItem(playlistId, videoId, delta)

    fun playlistsContaining(videoId: VideoId): Set<PlaylistId> = lists.playlistsContaining(videoId)

    // ------------------------------------- kanaldan kaydedilen listeler (ticket 36)

    fun savedChannelPlaylists(): List<SavedChannelPlaylist> = lists.savedChannelPlaylists()

    fun savedChannelPlaylist(playlistId: String): SavedChannelPlaylist? =
        lists.savedChannelPlaylist(playlistId)

    fun isChannelPlaylistSaved(playlistId: String): Boolean = lists.isChannelPlaylistSaved(playlistId)

    fun toggleSavedChannelPlaylist(
        channel: ChannelId,
        channelName: String,
        playlist: ChannelPlaylist,
    ): Boolean = lists.toggleSavedChannelPlaylist(channel, channelName, playlist)

    fun removeSavedChannelPlaylist(playlistId: String): Boolean =
        lists.removeSavedChannelPlaylist(playlistId)

    fun playlistQueue(playlistId: PlaylistId, fromVideoId: VideoId? = null): PlaylistQueuePlan =
        lists.playlistQueue(playlistId, fromVideoId)

    // ------------------------------------------------------------------- motor

    /**
     * Bir profil için taze motor. Ucuz; ağ yok. Profil her kararda **yeniden okunmaz**:
     * çağıran profili verir, motor o profilin ayarlarıyla kurulur (profil geçişi yeni bir
     * motor demektir, ama defter ve saat aynı kalır).
     */
    /** Bugünün (politika yereli) ek süresi — profil başına, yalnız o gün için (ADR-0030). */
    private fun bonusToday(profile: Profile): Minutes {
        val day = clock.policyLocalAt(now()).toLocalDate().toString()
        return Minutes(store.bonus(profile.id, day))
    }

    /**
     * **Bugün için ek süre** ver (ör. +15 dk). Yalnız bugünkü döngüye eklenir; gün değişince
     * kendiliğinden düşer. Bütçesi yapılandırılmamış profilde `false` (fail-closed: ek süre
     * bütçesiz profili açmaz) ve 1..240 dk dışı reddedilir.
     */
    fun grantBonus(minutes: Long): Boolean {
        if (minutes !in 1..240) return false
        val profile = store.activeProfile()
        if (profile.budget == null) return false
        val day = clock.policyLocalAt(now()).toLocalDate().toString()
        store.grantBonus(profile.id, day, minutes)
        runCatching { supervisor.poke() }
        return true
    }

    /**
     * **Kullanım karnesi** (#26): aktif profilin son [days] gününde kanal bazlı dakikalar.
     * Kaynak bütçe defteridir (`journal`) — gerçekten yazılan süre; feed'de gezinme/arka plan
     * sesi toplamda vardır ama kanala dağılımı yoktur (kanal kimliği bilinmez). IO'dadır;
     * çağıran `remember`/`Dispatchers.IO` içinden çağırır.
     */
    fun usageReport(days: Int = 7): List<ChannelUsage> {
        val profile = store.activeProfile()
        val local = clock.policyLocalAt(now())
        val since =
            local.toLocalDate().minusDays((days - 1).coerceAtLeast(0).toLong())
                .atStartOfDay(clock.zone).toInstant().toEpochMilli()
        val rows = runCatching { journal.usageSince(profile.id.value, since) }.getOrElse { emptyList() }
        // Boş kanal satırı (kanalsız süre) `buildUsageReport` içinde elenir; yine de bozuk
        // bir kimlik değeri kartı çökertmesin: `ChannelId` boşta `IllegalArgumentException` atar.
        return buildUsageReport(
            rows,
            // Ad bulunamazsa **boş ad**: "kanal" etiketini tek kural yazar (`buildUsageReport`),
            // ham `UC…` kimliği karta basılmaz (16 Aralık denetimi).
            nameOf = { id -> runCatching { channelLabel(ChannelId(id)) }.getOrElse { "" } },
        )
    }

    /**
     * **Günlük güncelleme denetimi** (2026-12-16): günde en fazla bir kez GitHub Releases
     * API'sine bakar ([updateCheckDue]); yeni sürüm varsa kullanıcıya popup gösterilmek üzere
     * [pendingUpdate] doldurulur. Arka plan iş parçacığında çalışır (ağ; main thread'e
     * dokunmaz), aynı anda tek denetim. `Offline` bayrağı açıkken ağa çıkılmaz ve gün
     * işaretlenmez (çevrimdışı testi ağı bozmaz). Arka plan bileşeni/zamanlanmış iş yoktur:
     * uygulama öne geldikçe çağrılır ve saklanan güne bakar.
     */
    fun startDailyUpdateCheck() {
        if (Offline.enabled) return
        if (!updateCheckRunning.compareAndSet(false, true)) return
        Thread({
            try {
                val today = clock.policyLocalAt(now()).toLocalDate().toString()
                if (!updateCheckDue(store.updateCheckDay(), today)) return@Thread
                val result = checkForUpdate(fetcher, currentVersionName(context))
                store.saveUpdateCheckDay(today)
                if (result is UpdateCheck.Available && updatePromptDue(store.updatePromptDay(), today)) {
                    store.saveUpdatePromptDay(today)
                    mainHandler.post { pendingUpdate = result.info }
                }
            } catch (_: Exception) {
                // Sessiz: güncelleme denetimi oynatmayı/uygulamayı etkilemez.
            } finally {
                updateCheckRunning.set(false)
            }
        }, "eytb-update-check").start()
    }

    /** Güncelleme popup'ı kapatıldı ("Daha sonra" ya da işlem sonu). */
    fun dismissUpdatePrompt() {
        pendingUpdate = null
    }

    /**
     * **Anonim kullanım sayacı** (ADR-0041): günde en fazla bir kez, yalnız anahtar açıksa,
     * uygulama önplandayken ve uç nokta tanımlıysa rastgele kimlik + sürüm + Android API
     * seviyesi gönderir. İçerik/kanal/geçmiş/profil/PIN/cihaz kimliği/reklam kimliği yok.
     * Arka plan bileşeni/zamanlayıcı yok; gün güncelleme denetimiyle aynı politika günüdür.
     */
    fun startUsagePing() {
        if (Offline.enabled) return
        if (!store.usageCounterEnabled()) return
        val endpoint = UsagePing.endpoint()
        if (!UsagePing.endpointUsable(endpoint)) return
        if (!usagePingRunning.compareAndSet(false, true)) return
        Thread({
            try {
                val today = clock.policyLocalAt(now()).toLocalDate().toString()
                if (!UsagePing.shouldSend(
                        enabled = store.usageCounterEnabled(),
                        offline = Offline.enabled,
                        endpoint = endpoint,
                        lastDay = store.usagePingDay(),
                        today = today,
                    )
                ) return@Thread
                val versionName = currentVersionName(context)
                val body = UsagePing.payloadJson(
                    installId = store.usageInstallId(),
                    versionName = versionName,
                    versionCode = currentVersionCode(context),
                    androidApi = Build.VERSION.SDK_INT,
                ).toByteArray(Charsets.UTF_8)
                val code = try {
                    fetcher.execute(
                        method = "POST",
                        url = endpoint,
                        headers = mapOf(
                            "Content-Type" to listOf("application/json"),
                            "User-Agent" to listOf("eytb/$versionName"),
                        ),
                        body = body,
                    ).code
                } catch (_: Exception) {
                    -1
                }
                // Denendiği gün yazılır: günde en fazla bir istek (başarısızda da tekrar yok).
                store.saveUsagePingDay(today)
                android.util.Log.d("EytbUsage", "anonim sayaç: http=$code gün=$today")
            } finally {
                usagePingRunning.set(false)
            }
        }, "eytb-usage-ping").start()
    }

    private fun currentVersionCode(context: Context): Long =
        runCatching {
            val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkg.longVersionCode
            } else {
                @Suppress("DEPRECATION") pkg.versionCode.toLong()
            }
        }.getOrDefault(0L)

    fun engineFor(profile: Profile): PolicyEngine {
        val bonus = bonusToday(profile)
        val effective = if (bonus.value > 0) profile.withBonus(bonus) else profile
        return PolicyEngine(profile = effective, ledger = ledger, clock = clock)
    }

    /** Aktif profilin motoru — ayarların **o anki** hâlinden. */
    fun engine(): PolicyEngine = engineFor(store.activeProfile())

    /**
     * Bir güvenilir an hangi **bütçe penceresi** döngüsüne ait? — yazmanın tek çapa hesabı,
     * **profil başına** (her profilin penceresi kendi çıpasını verir).
     *
     * Pencere yoksa `null`: o zaman yazacak satır da yok (T08 §2: boş bir satır uydurmak
     * "sıfır tüketim" gibi görünür ve bütçeyi affeder).
     */
    private fun cycleOf(profile: ProfileId, instant: Instant): Instant? {
        val schedule = store.profile(profile)?.schedule ?: return null
        // Ticket 79: döngü çıpası da politika yereliyle (son doğrulanmış gün sınırıyla)
        // hesaplanır; aksi halde çevrimdışı gün dönümünde defter yazımı başka anahtara
        // gider ve geri yükleme dakikaları geri verirdi.
        val local = clock.policyLocalAt(instant)
        return schedule.currentCycleStart(local)?.atZone(clock.zone)?.toInstant()
    }

    /**
     * Bir profil için verilen andaki **bütçe döngüsü anahtarı** (ticket 78 dilim taşıması).
     * Çağıran dilim değişiminden hemen önce/sonra çağırır; `zone` o anki sabit dilimdir.
     */
    internal fun cycleKeyFor(profile: Profile, instant: Instant, zone: ZoneId): BudgetKey? {
        val local = clock.policyLocalAt(instant)
        val cycleStart = profile.schedule.currentCycleStart(local) ?: return null
        return BudgetKey(profile.id, cycleStart.atZone(zone).toInstant())
    }

    /** Liste ekranının gerekçe gösterebilmesi için tek kanal kararı. */
    fun decisionFor(channel: ChannelId): PolicyDecision = engine().decideChannel(channel)

    /**
     * Sayaçtan gelen dakikayı **kaydedildiği andaki** profilin hanesine yazar.
     *
     * Profil o anda silinmişse örnek **düşürülür**: silinmiş bir profile yazmak, silinmiş
     * veriyi geri getirmek olurdu.
     */
    private fun record(profile: ProfileId, minutes: Minutes, channel: ChannelId?) {
        val policy = store.profile(profile)?.let { engineFor(it) } ?: return
        policy.recordWatch(minutes, channel)
        android.util.Log.i(
            "EytbApp",
            "deftere +${minutes.value}dk profil=${profile.value} kanal=${channel?.value ?: "-"}",
        )
    }

    // ------------------------------------------------------------------ profiller

    fun profiles(): List<Profile> = profileOps.profiles()

    fun profileDeletion(id: ProfileId): ProfileDeletion = profileOps.profileDeletion(id)

    fun activeProfile(): Profile = profileOps.activeProfile()

    fun switchProfile(id: ProfileId) = profileOps.switchProfile(id)

    fun addProfile(name: String): Profile = profileOps.addProfile(name)

    fun renameProfile(id: ProfileId, name: String) = profileOps.renameProfile(id, name)

    fun moveProfile(id: ProfileId, delta: Int) = profileOps.moveProfile(id, delta)

    fun deleteProfile(id: ProfileId): ProfileDeletion = profileOps.deleteProfile(id)

    fun feedVisitProfiles(): List<String> = profileOps.feedVisitProfiles()

    // ------------------------------------------------------------------ kurulum

    fun completeSetup(pin: String): PinSetupResult = this.pin.completeSetup(pin)

    // ------------------------------------------------------------ kanal allowlist

    fun allowlist(): List<ChannelId> = channels.allowlist()

    /** [profile] profilinin kanalları (ebeveyn ekranındaki **hedef profil** seçimi). */
    fun allowlist(profile: ProfileId): List<ChannelId> = channels.allowlist(profile)

    fun channelName(id: ChannelId): String? = channels.channelName(id)

    fun channelName(profile: ProfileId, id: ChannelId): String? = channels.channelName(profile, id)

    /**
     * Kanalın **ekranda yazılacak** adı (ticket 71): ad bilinmiyorsa [UNKNOWN_CHANNEL_NAME],
     * asla ham `UC…` kimliği.
     *
     * Yüzeyler `:? id.value` gibi kendi yedeğini üretmesin diye tek kapı burası ve
     * [channelDisplayName]. Depoda adı olmayan kanal "bilinmiyor"dur — son videonun
     * başlığından ad çıkarmak uydurma olurdu (spec: "tahmin etmeyiz").
     */
    fun channelLabel(id: ChannelId): String = channelDisplayName(channels.channelName(id), id.value)

    /** [profile] profilindeki [id] kanalının ekranda yazılacak adı. */
    fun channelLabel(profile: ProfileId, id: ChannelId): String =
        channelDisplayName(channels.channelName(profile, id), id.value)

    // ------------------------------------------------------- feed sıralaması (35)

    fun watchSignals(): List<dev.eytb.index.feed.WatchSignal> = feed.watchSignals()

    fun feedLanes(useCache: Boolean = true): dev.eytb.index.feed.FeedLanes = feed.feedLanes(useCache)

    /**
     * **Güvenilir** şimdi — "son video 2 gün önce" gibi metinlerin tek zaman kaynağı.
     *
     * `Instant.now()` arayüzde çağrılmıyor: saat ileri sarma hilesi bütçede yakalanıyor
     * (`TrustedClock`), arayüzün de aynı çıpaya bakması iki ayrı zaman çizgisi doğmasını
     * engelliyor. Ucuz: yalnızca okuma.
     */
    fun now(): Instant = clock.tick().instant

    // --------------------------------------- saat dilimi ve doğrulama (78 · 79)

    /** Cihaz düzeyi sabit saat dilimi — bütün profiller aynı dilimi paylaşır. */
    fun deviceZone(): ZoneId = clock.zone

    /** Dilimi değiştirir; PIN (ebeveyn oturumu) gerekir. Karar `:policy/DeviceTimeZones`'ta. */
    fun changeTimeZone(zoneId: String): ZoneChange = clockOps.changeZone(zoneId)

    /** Cihazın o anki Android dilimine dönüş kısayolu (PIN arkasında). */
    fun useDeviceTimeZone(): ZoneChange = clockOps.useDeviceZone()

    /** Zaman doğrulanmış mı? (Son doğrulanmış gün bugünü kapsıyor mu.) */
    fun isTimeValidated(): Boolean = clock.tick().validated

    /** Son doğrulanmış gün — sabit dilimde. */
    fun validatedDay(): LocalDate = clock.tick().validatedDay

    /** "Saati doğrulanmış say" vanası yalnız ebeveyn modunda ve doğrulanmamışken görünür. */
    fun clockValveVisible(): Boolean = clockOps.valveVisible()

    /** Vana eylemi: kabulde gün doğrulanır, denetim kaydına yazılır; tüketim iade edilmez. */
    fun markTimeValidated(): ValveOutcome = clockOps.markTimeValidated()

    /** Saat dilimi/doğrulama olayları — ebeveyn olay halkasından (denetim izi). */
    fun clockEvents(): List<String> = clockOps.events()

    // ------------------------------------------------------------ feed tazeliği

    fun lastFeedVisit(): Instant? = feed.lastFeedVisit()

    fun markFeedVisited(at: Instant = now()) = feed.markFeedVisited(at)

    fun setLastFeedVisit(at: Instant?) = feed.setLastFeedVisit(at)

    fun importChannels(
        text: String,
        profile: ProfileId = store.activeProfileId(),
    ): ImportReport = channels.importChannels(text, profile)

    fun addChannel(
        summary: ChannelSummary,
        profile: ProfileId = store.activeProfileId(),
    ): Boolean = channels.addChannel(summary, profile)

    fun removeChannel(
        id: ChannelId,
        profile: ProfileId = store.activeProfileId(),
    ) = channels.removeChannel(id, profile)

    // ---------------------------------------------------- kanal sınırları (ticket 24)

    fun channelCap(
        id: ChannelId,
        profile: ProfileId = store.activeProfileId(),
    ): Minutes? = channels.channelCap(id, profile)

    fun saveChannelCap(
        id: ChannelId,
        minutes: Minutes?,
        profile: ProfileId = store.activeProfileId(),
    ): Boolean = channels.saveChannelCap(id, minutes, profile)

    // -------------------------------------------------------- bütçe ve pencere

    fun budget(): Minutes? = settings.budget()

    fun saveBudget(minutes: Minutes) = settings.saveBudget(minutes)

    fun window(): Window? = settings.window()

    fun saveWindow(startHour: Int, startMinute: Int, endHour: Int, endMinute: Int): Boolean =
        settings.saveWindow(startHour, startMinute, endHour, endMinute)

    /**
     * **Hafta içi / hafta sonu, çoklu pencere** kaydı (ADR-0029). İkisi de boşsa reddedilir
     * (pencere yok = izin yok; sessizce "her gün" yazmak yanıltıcı olurdu).
     */
    fun windowsText(): Pair<String, String> = store.windowsText()

    fun saveWindows(weekday: List<Window>, weekend: List<Window>): Boolean {
        if (weekday.isEmpty() && weekend.isEmpty()) return false
        store.saveWindows(weekday, weekend)
        return true
    }

    fun schedule(): Schedule = settings.schedule()

    // ---------------------------------------------------------------------- görünüm

    fun dynamicColor(): Boolean = appearance.dynamicColor()

    fun saveDynamicColor(enabled: Boolean) = appearance.saveDynamicColor(enabled)

    // -------------------------------------------------------------------- görünüm (17)

    fun themeMode(): AppTheme = appearance.themeMode()

    fun saveThemeMode(mode: AppTheme) = appearance.saveThemeMode(mode)

    fun feedLayout(): FeedLayout = appearance.feedLayout()

    fun saveFeedLayout(layout: FeedLayout) = appearance.saveFeedLayout(layout)

    fun thumbnailQuality(): ThumbnailQuality = appearance.thumbnailQuality()

    fun saveThumbnailQuality(quality: ThumbnailQuality) = appearance.saveThumbnailQuality(quality)

    fun dataSaver(): Boolean = appearance.dataSaver()

    fun saveDataSaver(enabled: Boolean) = appearance.saveDataSaver(enabled)

    /**
     * Oynatma için video çözünürlük tavanı — `NewPipeContentSource`'a verilen tek değer.
     *
     * Sayı `:app`'te: `:app` extractor tiplerini görmez, `TrackSelector` de `:data-extractor`
     * içinde. İki sabit (`DataSaverMaxHeight`, `DefaultMaxHeight`) tek yerde (`Appearance.kt`)
     * duruyor ve eşleşmeleri `:app` testinde kilitli.
     */
    fun streamHeightCap(): Int = if (store.dataSaver()) DataSaverMaxHeight else DefaultMaxHeight

    fun subtitleDefaultOn(): Boolean = appearance.subtitleDefaultOn()

    fun saveSubtitleDefaultOn(enabled: Boolean) = appearance.saveSubtitleDefaultOn(enabled)

    // ---------------------------------------------- anonim kullanım sayacı (ADR-0041)

    fun usageCounterEnabled(): Boolean = store.usageCounterEnabled()

    fun saveUsageCounterEnabled(enabled: Boolean) = store.saveUsageCounterEnabled(enabled)

    fun pinState(): PinState = pin.pinState()

    /** **PIN değiştirme** (ticket 41) — kural ve olay kaydı [PinHolder.changePin]. */
    fun changePin(current: String, newPin: String, confirm: String): PinChangeResult =
        pin.changePin(current, newPin, confirm)

    /** Askıya alınan PIN değiştirme — PBKDF2 ana iş parçacığında değil; ekranlar bunu kullanır. */
    suspend fun changePinSuspend(current: String, newPin: String, confirm: String): PinChangeResult =
        pin.changePinSuspend(current, newPin, confirm)

    /** Son PIN olayları (en yeni sonda) — cihaz kanıtı (`dump`) ve testler buradan okur. */
    fun pinEvents(): List<String> = pin.pinEvents()

    // ------------------------------------------------ tanıtım (ilk açılış, ticket 51)

    /**
     * `intro_seen` — **cihaz düzeyinde** bayrak. İlk açılışta profil yok, bu yüzden profil
     * başına olamaz: ikinci çocuk tanıtımı yeniden okurdu (bkz. [ParentStore.introSeen]).
     */
    fun introSeen(): Boolean = intro.introSeen()

    /** Tanıtım bitti: bayrak yazılır ve `bump()` ile arayüz aynı karede yeniden çizilir. */
    fun markIntroSeen() = intro.markIntroSeen()

    /** Debug köprüsü: bayrağı iki yöne de yazar (`op intro --es seen false`). */
    fun setIntroSeen(value: Boolean) = intro.setIntroSeen(value)

    /**
     * Tanıtım **çizilsin mi** — tek karar yeri [showsIntro].
     *
     * `PinState.Ready` burada her zaman `false` döndürür (bayrak ne derse desin): kurulmuş
     * cihaza — özellikle bayrağı düşmüş kurulmuş cihaza — tanıtım geri gelmez.
     */
    fun introVisible(): Boolean = showsIntro(pinState(), introSeen())

    private fun bootCount(): Int = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT)
    }.getOrDefault(-1)

    /** Sürüm sayacı — arayüz bunu okuyarak yeniden çizilir (`revision`). Holder'lar çağırır. */
    internal fun bump() {
        revision++
    }
}
