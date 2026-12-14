package dev.eytb

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.eytb.auth.PinChangeResult
import dev.eytb.auth.PinHasher
import dev.eytb.auth.PinSetup
import dev.eytb.auth.PinSetupResult
import dev.eytb.data.NewPipeContentSource
import dev.eytb.download.AndroidDownloads
import dev.eytb.download.DownloadProgressBoard
import dev.eytb.download.DownloadRuntime
import dev.eytb.download.DownloadService
import dev.eytb.download.DownloadSpec
import dev.eytb.download.DownloadState
import dev.eytb.download.HttpUrlRangeHttp
import dev.eytb.download.LocalLibrary
import dev.eytb.download.LocalPlaybackDecision
import dev.eytb.download.LocalPlaybackGate
import dev.eytb.gate.ChannelPlaylist
import dev.eytb.gate.ChannelImport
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
import dev.eytb.lists.PlaylistRules
import dev.eytb.lists.PlaylistStore
import dev.eytb.lists.SavedChannelPlaylist
import dev.eytb.lists.VisibleItems
import dev.eytb.lists.playlistQueuePlan
import dev.eytb.lists.visibleItems
import dev.eytb.playback.BudgetJournal
import dev.eytb.playback.BudgetPersister
import dev.eytb.playback.BudgetSnapshot
import dev.eytb.playback.CONTINUE_WATCHING_LIMIT
import dev.eytb.playback.HistorySections
import dev.eytb.playback.PlaybackEnforcer
import dev.eytb.playback.PlaybackRuntime
import dev.eytb.playback.SessionAccountant
import dev.eytb.playback.UsageMeter
import dev.eytb.playback.WatchJournal
import dev.eytb.playback.WatchRow
import dev.eytb.policy.AllowList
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
import dev.eytb.policy.VideoId
import dev.eytb.policy.Window
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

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
 *    okunur; geçiş şifresizdir ([switchProfile]) ve geçiş anında etkilidir.
 *
 * ## Kalıcılık buradan başlar
 *
 * Defter ve saat **bellekte** yaşar ama doğuşları diskten gelir: açılışta
 * [BudgetJournal] bir kez okunur (profil başına), `TrustedClock` [TrustedClock.fromAnchor]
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
 */
class AppContainer(private val context: Context) {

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
    private val mainHandler = Handler(Looper.getMainLooper())

    init {
        // Sıfırlama (ticket 45) denetim kaydına yazılamaz — kayıt da siliniyor. İz
        // işaretten okunur; tek satır log burada düşer ve işaret silinir.
        ResetMarker.logIfReset(context)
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
     */
    private val timedFetcher = TimedFetcher(HttpsFetcher())

    private val fetcher: dev.eytb.data.HttpFetcher = Offline.fetcher(timedFetcher)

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

    /** Defter + çıpa deposu. Açılışta bir kez okunur — **profil başına** satır kümesi. */
    private val journal: SqliteBudgetJournal = SqliteBudgetJournal(context)

    /**
     * **İzleme geçmişi** deposu (ticket 12): devam konumu + "tekrar izle" satırları.
     *
     * Ayrı dosya (`eytb_watch.db`), ayrı yazma sıklığı (10 sn) ve ayrı ömür: bütçe
     * kaydıyla aynı tabloya girmek, birinin göçünü diğerine taşımak olurdu. Satır
     * `profile_id` taşıyor (ADR-0006): iki kardeş birbirinin geçmişini görmez.
     */
    private val watchJournal: SqliteWatchJournal = SqliteWatchJournal(context)

    /**
     * **Yerel oynatma listeleri** deposu (ticket 21) — ayrı dosya (`eytb_playlists.db`).
     *
     * Ayrı dosya çünkü `eytb-index.db` `fallbackToDestructiveMigration` ile silinebilir ve
     * bütçe de bu yüzden ayrı dosyada: kullanıcı verisi kaybolabilecek bir dosyaya konmaz.
     * Satır `profile_id` taşıyor (ADR-0006): iki kardeş birbirinin listelerini görmez.
     */
    private val playlistJournal: SqlitePlaylistStore = SqlitePlaylistStore(context)

    /**
     * **Denetim kaydı** deposu (ticket 18) — ayrı dosya (`eytb_audit.db`).
     *
     * Kapının reddettiği denemeleri yazan taraf burasıdır: `:gate` olayı bildirir
     * ([dev.eytb.gate.DenialRecorder]), saat ve profil buradan gelir. [content]'ten **önce**
     * kuruluyor çünkü kapı kurulurken yazıcı olarak bu alan geçiyor.
     */
    private val denialLog = SqliteDenialLog(context)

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
    private val ledger = BudgetLedger()

    /**
     * **Güvenilir saat** — tek örnek. İki örnek iki ayrı zaman çizgisi demek olurdu ve
     * saat ileri sarma hilesi tam bu yüzden geri gelirdi. `System.nanoTime()` **değil**:
     * derin uykuda ilerlemez (bkz. `:policy/TrustedClock`).
     *
     * Diskte çıpa varsa oradan, yoksa sıfırdan. Çıpadan doğmak, süreç öldüğünde zamanın
     * da geri sarmasını engeller — bütçenin sıfırlanmaması bunun ikinci yarısıdır.
     */
    val clock: TrustedClock = restored.firstOrNull()?.anchor?.toAnchor()?.let { anchor ->
        TrustedClock.fromAnchor(
            anchor = anchor,
            zone = ZoneId.systemDefault(),
            wallNow = { Instant.now() },
            elapsedNow = { Duration.ofMillis(SystemClock.elapsedRealtime()) },
            bootNow = { bootCount() },
        )
    } ?: TrustedClock.fresh(
        zone = ZoneId.systemDefault(),
        wallNow = { Instant.now() },
        elapsedNow = { Duration.ofMillis(SystemClock.elapsedRealtime()) },
        bootNow = { bootCount() },
    )

    /**
     * Milisaniye → dakika → **kaydedildiği andaki profilin** defter hanesi. Kanal bilgisi
     * buradan geçer; `null` = kanal bilinmeyen süre (feed'de gezinme).
     */
    private val meter = UsageMeter(
        profileOf = { store.activeProfileId() },
        record = { profile, minutes, channel -> record(profile, minutes, channel) },
    )

    /** Defter + kırpıntı + çıpa: geri yükleme ve 60 s'lik yazma. */
    private val persister = BudgetPersister(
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
    private val accountant = SessionAccountant(
        elapsedNow = { SystemClock.elapsedRealtime() },
        sink = { watchedMillis, channel -> meter.recordMillis(watchedMillis, channel) },
    )

    /** Oynatma sürerken/uygulama açıkken verilen karar — tek eşleme noktası. */
    private val enforcer = PlaybackEnforcer(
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

    private val supervisor = SessionSupervisor(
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
    private val extractor =
        NewPipeContentSource(
            fetcher = fetcher,
            // `CodecCapability` **geçilmeli**: ürün kararı AV1 → VP9 → H.264 ve cihaz
            // `c2.qti.av1.decoder` bildiriyor. Geçilmezse varsayılan (VP9+H264) devreye
            // girer ve AV1 hiç teklif edilmez — sessiz bir geri dönüş.
            videoHeightCap = { streamHeightCap() },
            supportedVideoCodecs = CodecCapability.supportedVideoCodecs(),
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
     * İndirme kütüphaneleri — **profil başına bir tane** (ADR-0006).
     *
     * Ayrı kök, ayrı defter (`.kitap.tsv`), ayrı `.part` dosyaları: "sil" ve "tümünü sil"
     * yalnız o çocuğun kopyalarına dokunur. Dosya adı video kimliği olduğu için paylaşılan
     * tek kök, iki profilin aynı videoyu indirmesinde tek dosyayı paylaştırırdı
     * (`:download/LibraryRoots` dosya başlığındaki gerekçe).
     *
     * Tembel: ilk erişim `installDownloads()` (init) ya da indirme durumunu soran arayüz.
     * Aynı profil için **tek** örnek: ikinci bir `LocalLibrary` iki ayrı defter demek olurdu.
     * Kesinti toparlaması ([LocalLibrary.recover]) ve yarım dosya süpürmesi
     * ([LocalLibrary.sweep]) kütüphane ilk açıldığında bir kez.
     */
    private val libraries = HashMap<ProfileId, LocalLibrary>()

    /** İndirme başına "bu indirme oynatılabilir mi" — kütüphane başına bir tane. */
    private val localGates = HashMap<ProfileId, LocalPlaybackGate>()

    /**
     * **Canlı** indirme ilerlemesi (ticket 27). Defter durumu tutar, ilerlemeyi tutmaz;
     * arayüzün `%42`yı okuyabildiği tek yer bu tahta (`:download/DownloadProgressBoard`).
     *
     * Tek örnek: `DownloadService` aynı anda tek iş çalıştırıyor, yani tek tahta yeter.
     * Profiller arasında paylaşılması bilinçli — satır zaten yalnız **aktif** profilin
     * defterinden geliyor, başka profilin ilerlemesi listeye girmiyor.
     */
    private val downloadProgress = DownloadProgressBoard()

    /** Aktif profilin (ya da verilen profilin) indirme kütüphanesi. Diske dokunur: **IO**'da. */
    fun downloadLibrary(profile: ProfileId = store.activeProfileId()): LocalLibrary =
        synchronized(libraries) {
            libraries.getOrPut(profile) {
                LocalLibrary(AndroidDownloads.profileRoot(context, profile)).also { library ->
                    library.ensure()
                    // **Açılış toparlaması** (parite planı P4): süreç ölümünden kalan
                    // `DOWNLOADING`/`MUXING` satırları `FAILED` + "kesintiye uğradı" olur;
                    // yarım dosya ya sürdürülür ya **hemen** süpürülür — asılı satır kalmaz.
                    val recovered = library.recover()
                    if (recovered.isNotEmpty()) {
                        android.util.Log.i(
                            "EytbApp",
                            "kesintiden kurtarılan indirme: ${recovered.map { "${it.videoId.value}=${it.state}" }}",
                        )
                    }
                    val swept = library.sweep()
                    if (swept.isNotEmpty()) {
                        android.util.Log.i("EytbApp", "süpürülen yarım indirme: ${swept.map { it.name }}")
                    }
                }
            }
        }

    /**
     * Bir indirmenin oynatılabilirlik kapısı — kütüphane başına, motor her kararda tazen
     * (`LocalPlaybackGate` KDoc'u). Arayüz bununla "kanal çıktı mı" sorusunu **karar**
     * olarak soruyor; listeyi süzen şey [downloadRows].
     */
    fun localGate(profile: ProfileId = store.activeProfileId()): LocalPlaybackGate =
        synchronized(localGates) {
            localGates.getOrPut(profile) {
                LocalPlaybackGate(
                    engine = { engine() },
                    library = downloadLibrary(profile),
                    log = { message -> android.util.Log.i("EytbApp", message) },
                )
            }
        }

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

        // İzleme geçmişi: konum artık süreç ölümünde kaybolmaz. Saat **güvenilir** saat:
        // "en son yarıda kalan" sırası cihaz saatiyle oynanarak bozulmamalı.
        PlaybackRuntime.installWatch(watchJournal, nowMs = { now().toEpochMilli() })

        // Açılışta **aktif** profil hidratlanır: feed'in ilk karesinde "tekrar izle"
        // satırları hazır olmalı. Disk okuması yalnız burada, profil değişiminde ve
        // servisin hazırlama anında yapılır — UI asla diske gitmez.
        watch.hydrate(store.activeProfileId())

        // Oynatma servisi **politika sorusu sormuyor** artık (muhasebe ve karar burada);
        // bu bağ yalnızca fail-closed koruma olarak duruyor: kurulmamışsa servis hiçbir
        // şey oynatmaz (`PlaybackService.resolveStreams`).
        PlaybackRuntime.installPolicy { engine() }

        // Oynatma kenarı: arka planda ses başladığında/bitince süpervizör uyanmalı —
        // yoksa uygulama arka plandayken çalan saat bütçeye hiç işlemezdi.
        PlaybackRuntime.addPlayingListener { supervisor.poke() }

        installDownloads()

        supervisor.start()
    }

    /**
     * **Açılış taraması** (ticket 29) — [EytbApplication] kurulumdan sonra bir kez çağırır.
     *
     * Neden `init` içinde değil: `sweeper` alanı `init`'ten **sonra** tanımlı ve `by lazy`;
     * `init` içinden çağırmak `Lazy.getValue()` üzerinde NPE veriyor (cihazda ölçüldü —
     * uygulama açılmadan çöküyordu). Kurulum bittikten sonra çağırmak bu sıralamayı
     * belirsizlikten çıkarıyor.
     */
    fun startIndexOnLaunch() {
        // Kanal allowlist'i boşsa hiçbir istek atılmaz (`IndexSweeper.sweepLocked` erken döner).
        startIndexing()
    }

    /**
     * İndirme hattının **ürün** bağı (ticket 31). `DownloadService`ı sistem kurduğu için
     * bağımlılıkları ona kurucu argümanla geçilemez; `DownloadRuntime` bu yüzden var.
     *
     * Kritik olan [DownloadRuntime.Deps.content]'in **kapılı** kaynak olması: indirme,
     * oynatmayla aynı allowlist kararından geçer (ADR-0001). Burada `content` alanı
     * veriliyor, yani `GatedContentSource`.
     *
     * Uygulamaya özel kök dizin: depolama izni istemez (`:download/AndroidDownloads`),
     * [LocalLibrary.recover]/[LocalLibrary.sweep] açılışta asılı satırları ve yarım dosyaları
     * toparlar.
     *
     * ## Neden profil değişiminde **yeniden** kuruluyor
     *
     * `Deps`, aktif profilin kütüphanesini ve kapısını taşıyor (ADR-0006: indirme bir
     * profile ait). Kurulum yapılmasaydı yeni profilin çocuğu bir indirme başlattığında
     * kayıt **eski** profilin defterine yazılırdı. Süren bir iş etkilenmez: `DownloadService`
     * kuyruğa alırken `Deps`i yakalıyor (`planWith`).
     */
    private fun installDownloads() {
        val library = downloadLibrary()
        DownloadRuntime.install(
            DownloadRuntime.Deps(
                content = content,
                library = library,
                gate = localGate(),
                // İndirme hattı da aynı bayrağın arkasında: çevrimdışı testte indirme
                // dakikalarca beklemesin, ilk aralık isteğinde anında düşsün.
                http = Offline.rangeHttp(HttpUrlRangeHttp()),
                freeBytes = { AndroidDownloads.freeBytes(library.root) },
                progress = downloadProgress,
            ),
        )
    }

    // ------------------------------------------------------------------- indirme

    /**
     * Diskteki durum. Dosya okur (`.kitap.tsv`), **IO**'da çağrılmalı.
     *
     * Aynı video iki kez indirilmez kuralı burada değil `DownloadService.enqueue`'da; burası
     * yalnızca arayüzün "İndirildi" diyebilmesi için durumu söylüyor.
     */
    fun downloadStatus(videoId: VideoId): DownloadStatus = DownloadStatus.of(downloadLibrary().get(videoId))

    /**
     * Bir videonun indirme planı — **kapıdan**: `DownloadRuntime.planWith` →
     * `GatedContentSource.streams`. Kanal allowlist'te değilse `ContentDenied` fırlar ve
     * indirme hiç başlamaz. Ağ + extraction; **IO**'da çağrılmalı (ölçüldü: 1.6–1.9 s).
     *
     * @param optionId popup'ta seçilen satırın kimliği (`video-137`, `audio-140`); kimlik
     *   burada **yeniden** çözülüyor, yani liste bir izin belgesi değil (ticket 33).
     */
    fun downloadPlan(videoId: VideoId, optionId: String? = null): DownloadSpec =
        DownloadRuntime.plan(videoId, optionId)

    /**
     * İndirme seçenekleri — **kapıdan** (`GatedContentSource.downloadOptions` → `streams`).
     *
     * **Ağ isteği var** (extraction), yani `Dispatchers.IO`. Ret durumunda liste boş döner:
     * popup satır çizmez ve indirme başlamaz.
     */
    fun downloadOptions(videoId: VideoId): List<DownloadOption> = content.downloadOptions(videoId)

    /**
     * İndirmeyi başlatır: ön plan servisi (`dataSync`) indirir, kaydeder.
     *
     * Çözümleme **servis içinde** yeniden ve yine kapıdan yapılır; buradaki plan yalnızca
     * arayüzün ne göstereceğini bilmesi için. Böylece arayüz ile hat arasında "kimin
     * çözdüğü" çelişkisi olamaz.
     *
     * @param optionId seçilen satırın **kimliği**; servis onu kapıdan yeniden çözer.
     */
    fun startDownload(videoId: VideoId, optionId: String? = null) {
        runCatching { DownloadService.start(context, videoId, optionId) }
            .onFailure { error ->
                // Arka plandan başlatma yasağı (API 31+) buraya düşer: kullanıcı dokunuşuyla
                // çağrıldığı için normalde olmaz, ama sessizce yutulmaz.
                android.util.Log.w("EytbApp", "indirme servisi başlatılamadı", error)
            }
    }

    /**
     * Süren indirmeyi iptal eder. `.part` dosyaları **korunur** ve satır `QUEUED`'a döner
     * (`:download/DownloadPipeline` `Stop.CANCEL`), yani "devam et" ile sürdürülebilir.
     */
    fun cancelDownload() {
        runCatching { DownloadService.cancel(context) }
            .onFailure { android.util.Log.w("EytbApp", "indirme iptal edilemedi", it) }
        downloadProgress.clearAll()
    }

    /**
     * Tek indirmeyi siler: dosya(lar) + defter satırı. **Yetki değil, yer politikası**
     * (ADR-0001: asıl güvence kapı). Süren bir indirmeyi silmek yarış üretir — arayüz bunu
     * `DownloadRow.canDelete` ile engelliyor.
     */
    fun deleteDownload(videoId: VideoId): Boolean {
        downloadProgress.clear(videoId)
        return downloadLibrary().delete(videoId)
    }

    /**
     * Aktif profilin **bütün** indirmelerini siler; silinen satır sayısını döndürür.
     *
     * **Süren** bir indirmenin altından dosya çekilmiyor — `DownloadRow.canDelete` ile aynı
     * kural: hat iki saniye sonra kaydı yeniden yazar, yani silinmiş satır geri gelirdi.
     * İptal ayrı bir eylem ([cancelDownload]); "tümünü sil" onu kendiliğinden yapmaz.
     */
    fun deleteAllDownloads(): Int {
        val library = downloadLibrary()
        val running =
            library.all().map { it.videoId }.filterTo(HashSet()) { videoId ->
                downloadProgress.get(videoId)?.state?.let { it != DownloadState.QUEUED } == true
            }
        val ids = library.all().map { it.videoId }.filterNot { it in running }
        downloadProgress.clearAll()
        return ids.count { library.delete(it) }
    }

    /** Profil silme onayındaki sayı (ADR-0006: "ne kaybedileceğini sayıyla söyler"). */
    fun downloadCount(profile: ProfileId): Int = downloadLibrary(profile).all().size

    /**
     * **İndirilenler** sayfasının satırları (ticket 27). Diske dokunur: **IO**'da çağrılmalı.
     *
     * ## İzin geri alındıysa satır **yok**
     *
     * Kanal allowlist'ten çıkarıldığında o kanalın indirmeleri listeden **düşer** — kayıt
     * silinmez, gösterilmez (ticket 10'un "görünürlük" maddesi; `LocalLibrary.delete`
     * silmiyor, karar türetiliyor). Karar [LocalPlaybackGate]'te: aynı `PolicyEngine`, aynı
     * allowlist. Kanal geri eklendiğinde satır **kendiliğinden** geri gelir, yeniden indirme
     * olmadan.
     *
     * ## Neden oynatılabilirlik bayrağı taşınmıyor
     *
     * Liste "izinli olduğunu" iddia etmiyor: yalnızca izinli olanları **gösteriyor**.
     * Oynatma kararı yine `Screen.Player` → kapı'da veriliyor (ADR-0001). Bu sayfa yeni bir
     * oynatma yolu açmıyor.
     */
    internal fun downloadRows(): List<DownloadRow> {
        val library = downloadLibrary()
        val gate = localGate()
        return library
            .all()
            .mapNotNull { record ->
                val decision = gate.decide(record.videoId)
                val revoked =
                    decision is LocalPlaybackDecision.Refused &&
                        decision.reason == DenyReason.CHANNEL_NOT_ALLOWED
                if (revoked) return@mapNotNull null

                downloadRowOf(
                    record = record,
                    channelName = channelName(record.channelId),
                    progress = downloadProgress.get(record.videoId),
                )
            }.sortedByDescending { it.dateMillis }
    }

    /**
     * **Silinmeyen ama gösterilmeyen** indirmeler — izni geri alınmış kanallar.
     *
     * Yalnızca teşhis için (debug köprüsü): "gizlendi, silinmedi" farkının sayısal kanıtı.
     * Arayüzde yüzeyi yok: çocuğun göreceği bir "erişim geri alındı" listesi, ADR-0001'in
     * görünürlük kuralının ikinci bir kopyasını yazmak olurdu.
     */
    fun hiddenDownloadCount(): Int {
        val library = downloadLibrary()
        val gate = localGate()
        return library.all().count { record ->
            val decision = gate.decide(record.videoId)
            decision is LocalPlaybackDecision.Refused && decision.reason == DenyReason.CHANNEL_NOT_ALLOWED
        }
    }

    // --------------------------------------------------------------- yaşam döngüsü

    /**
     * `ProcessLifecycleOwner` kenarları. Önplan süre sayılması için, arka plan ise son
     * yazma için gerekli.
     */
    /**
     * **Arka planda oynatma izni.** Bugün `false`: uygulamadan çıkılınca ses durur.
     *
     * İleride eklenecek "arka planda oynat" düğmesi bunu `true` yapar; o zaman
     * [stopPlaybackIfBackgroundDisallowed] hiçbir şey yapmaz. Tek bayrak, tek yer:
     * karar burada verilir, servis yalnızca niyeti uygular.
     */
    var backgroundPlaybackAllowed: Boolean = false

    /** Arka plana düşünce oynatmayı durdurur (izin yoksa). */
    fun stopPlaybackIfBackgroundDisallowed() {
        if (backgroundPlaybackAllowed) return
        runCatching {
            context.startService(
                android.content.Intent(context, dev.eytb.playback.PlaybackService::class.java)
                    .setAction(dev.eytb.playback.Playback.ACTION_STOP),
            )
        }
    }

    // ------------------------------------------------------------ veri sıfırlama (45)

    /**
     * **Tüm veriyi sıfırla** (ticket 45) — unutulan PIN'in tek çıkışı. Uygulama ilk
     * kuruluma döner; ağ gerekmez.
     *
     * Sıra bilinçli ve tek yerde:
     * 1. süren işler durur (oynatma, indirme, indeks, süre süpervizörü) — silinecek bir
     *    dosyaya sonradan yazan bir iş kalmamalı;
     * 2. [ResetStore] listesindeki **sekiz** depo silinir; silme `when` ile exhaustive,
     *    dokuzuncu depo plana yazılmazsa derleme kırılır (`ResetPlanTest` ayrıca
     *    `AppContainer` kaynağını planla karşılaştırır);
     * 3. indirilen dosyalar silinir (bütün profiller, iki kök: harici + dahili);
     * 4. bir sonraki açılışa tek satır log işareti bırakılır ([ResetMarker]).
     *
     * ## Çağıran süreci bitirmeli
     *
     * Defter, güvenilir saat çıpası, izleme önbelleği ve oynatma kütüphaneleri bellekte
     * **kopya** tutuyor. Süreç yaşarsa bir sonraki yazma silinmiş veriyi geri getirirdi —
     * yani sıfırlama "yarım" kalırdı. Bu yüzden sıfırlama sonrası süreç biter
     * (`exitAfterReset`): sıfırlama *uygulamayı ilk kuruluma döndürmek*tir.
     */
    fun resetAllData(): ResetReport {
        session.lock()
        runCatching { stopPlaybackForReset() }
        runCatching { cancelDownload() }
        runCatching { cancelIndexing() }
        runCatching { supervisor.shutdown() }

        val outcomes = ResetRunner.run { target -> wipeStore(target) }

        var files = 0
        for (root in downloadRootsToWipe()) files += deleteTree(root)

        val at = Instant.now()
        ResetMarker.write(context, at)
        revision++

        return ResetReport(
            stores = outcomes.count { it.wiped },
            files = files,
            failed = outcomes.filterNot { it.wiped }.map { it.store },
            at = at,
        )
    }

    /**
     * **Exhaustive**: [ResetStore]'a bir satır eklenirse bu `when` derlenmez. Eksik depo =
     * "sıfırlandı" diyen bir kurulumda hayatta kalan veri, yani gizlilik hatası.
     */
    private fun wipeStore(target: ResetStore): Boolean = when (target) {
        ResetStore.PARENT -> store.wipeForGood()
        ResetStore.BUDGET -> journal.wipeForGood()
        ResetStore.WATCH -> watchJournal.wipeForGood()
        ResetStore.PLAYLISTS -> playlistJournal.wipeForGood()
        ResetStore.AUDIT -> denialLog.wipeForGood()
        ResetStore.INDEX -> wipeIndex()
        ResetStore.SNAPSHOTS -> channelSnapshots.wipeForGood()
        ResetStore.FEED_VISITS -> feedVisits.wipeForGood()
    }

    /** İndeks `by lazy`: açılmamışsa kapatılacak bir şey yok, dosya yine gider. */
    private fun wipeIndex(): Boolean {
        if (indexDbDelegate.isInitialized()) runCatching { indexDbDelegate.value.close() }
        return context.deleteDatabase(dev.eytb.index.room.EytbIndexDatabase.NAME)
    }

    /** İki yol da silinir: harici kök (`getExternalFilesDir`) ve dahili yedek (`filesDir`). */
    private fun downloadRootsToWipe(): List<java.io.File> =
        listOf(
            AndroidDownloads.root(context, AndroidDownloads.Mode.EXTERNAL),
            AndroidDownloads.internalRoot(context),
        ).distinctBy { it.absolutePath }

    private fun deleteTree(root: java.io.File): Int {
        if (!root.exists()) return 0
        var removed = 0
        root.walkBottomUp().forEach { file -> if (file.delete()) removed++ }
        return removed
    }

    /** Arka plan izninden **bağımsız** durdurma: sıfırlamada ses kalmamalı. */
    private fun stopPlaybackForReset() {
        context.startService(
            android.content.Intent(context, dev.eytb.playback.PlaybackService::class.java)
                .setAction(dev.eytb.playback.Playback.ACTION_STOP),
        )
    }

    // ------------------------------------------------------- yerel arama indeksi (06 · 26)

    private val indexDbDelegate = lazy { dev.eytb.index.room.EytbIndexDatabase.open(context) }
    private val indexDb: dev.eytb.index.room.EytbIndexDatabase by indexDbDelegate

    val index: dev.eytb.index.room.RoomVideoSearchIndex by lazy {
        dev.eytb.index.room.RoomVideoSearchIndex(indexDb)
    }

    /**
     * Arama — **yalnız yerel indeks** (ADR-0003). `allowList`/`status` tedarikçi olarak
     * geçiyor: her sorguda taze okunur, yoksa "kanal çıkarılınca sonuç anında düşer"
     * maddesi bir sonraki açılışa sarkardı.
     */
    val videoSearch: dev.eytb.index.room.VideoSearch by lazy {
        dev.eytb.index.room.VideoSearch(
            store = dev.eytb.index.room.RoomSearchStore(indexDb.indexDao()),
            allowList = { store.allowlistIds() },
            status = { index.status() },
        )
    }

    fun search(text: String): dev.eytb.index.room.SearchPage = videoSearch.search(text)

    /**
     * Sınırı **verilebilen** arama — yalnız debug köprüsü kullanıyor.
     *
     * Neden var: kesmenin (`LIMIT+1`) ve "ilk N sonuç gösteriliyor" satırının cihazda
     * kanıtı, sınırı küçültüp sonucun gerçekten kesildiğini görmeyi gerektiriyor; ürün
     * yolunun sınırı ([dev.eytb.index.room.VideoSearch.DEFAULT_LIMIT]) sabit. Yetki
     * açmıyor: aynı SQL, aynı allowlist süzgeci, yalnız `LIMIT` farklı.
     */
    fun searchWithLimit(text: String, limit: Int): dev.eytb.index.room.SearchPage =
        dev.eytb.index.room.VideoSearch(
            store = dev.eytb.index.room.RoomSearchStore(indexDb.indexDao()),
            allowList = { store.allowlistIds() },
            status = { index.status() },
            limit = limit,
        ).search(text)

    /**
     * **Tam indeks taraması** (ticket 29) — açılışta ve kanal değişiminde çalışan sürücü.
     *
     * `content` alanı veriliyor, yani `GatedContentSource`: tarama da tek kapıdan geçer
     * (ADR-0001). Yeni bir içerik yolu **yok**.
     */
    private val sweeper: IndexSweeper by lazy {
        IndexSweeper(
            index = index,
            content = content,
            // RSS tazelik yolu: tek istek, extractor yok. Aynı `HttpFetcher` (HttpsFetcher).
            feed = dev.eytb.data.RssChannelFeed(fetcher),
            // **Bütün** profillerin birleşimi: indeks cihaz başına tek önbellek, arama
            // aktif profilin allowlist'iyle süzülüyor (ADR-0006).
            allowListed = { allProfileChannels() },
            nameOf = { id -> channelNameAnyProfile(id) },
            // Compose durumu ana thread'de yazılır; `revision` gibi bu da bir sürüm sayacı.
            onChanged = { mainHandler.post { sweepRevision++ } },
            // #60: ilk sayfanın aşamaları. `Process.getStartUptimeMillis()` süreç
            // başlangıcı (dex/class-init dahil), `uptimeMillis()` aynı saat tabanı.
            tally = dev.eytb.index.FirstPageTally(
                processStartMs = android.os.Process.getStartUptimeMillis(),
                clock = { android.os.SystemClock.uptimeMillis() },
                networkMs = { timedFetcher.elapsedMs },
            ),
        )
    }

    /** Tarama ilerlemesinin arayüz sürümü — ebeveyn ekranı bunu okur. */
    var sweepRevision: Int by mutableIntStateOf(0)
        private set

    /** Bütün profillerin allowlist birleşimi — tarama kapsamı. */
    private fun allProfileChannels(): Set<ChannelId> =
        store.profileIds().flatMapTo(HashSet()) { store.allowlistIds(it) }

    private fun channelNameAnyProfile(id: ChannelId): String? =
        store.channelName(id) ?: store.profileIds().firstNotNullOfOrNull { store.channelName(it, id) }

    /**
     * Ebeveyn ekranının tarama satırları — **aktif profilin** kanalları.
     *
     * Başka profilin kanalı indekste olabilir (indeks cihaz başına ortak), ama bu ekranda
     * görünmez: veli "benim çocuğumun kanalları" listesine bakar (ADR-0006).
     */
    fun indexSweeps(): List<dev.eytb.index.room.ChannelSweep> {
        val active = store.allowlistIds()
        return sweeper.sweeps().filter { it.channel in active }
    }

    /** İndeks sayaçları (arama ekranının alan altı satırı da bunu okur). */
    fun indexStatus(): dev.eytb.index.room.IndexStatus = index.status()

    /** Taramayı başlat; `force` = RSS/tazelik bütçesini yok say (ebeveyn "Yenile"). */
    fun startIndexing(force: Boolean = false) = sweeper.request(force)

    /** Veli "Durdur": sayfa sınırında durur, indeksteki satırlar ve imleç korunur. */
    fun cancelIndexing() = sweeper.cancel()

    /**
     * **İndeksi sıfırla** — yalnız türetilmiş veri (kanal satırları + videolar).
     *
     * Allowlist, bütçe, geçmiş, listeler **etkilenmez**: onlar başka dosyalarda ve
     * türetilmiş değil. Ürün yüzeyi yok; debug köprüsü "0'dan N'e" kanıtını tekrar
     * edilebilir kılmak için çağırıyor (`index-reset`).
     */
    fun resetIndex() {
        index.forgetAll()
        bump()
        startIndexing()
    }

    /** **Debug köprüsü** için: taramayı çağıran thread'de koşar (sayısal kanıt beklemek için). */
    fun sweepBlocking(force: Boolean) = sweeper.sweepBlocking(force)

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
    fun usageToday(): Usage = engine().usage()

    /** Verilen profilin kullanımı — silme onayı ve "hangi çocuk ne kadar" için. */
    fun usageOf(profile: ProfileId): Usage = store.profile(profile)?.let { engineFor(it).usage() }
        ?: Usage(cycleStart = null, total = Minutes.ZERO, perChannel = emptyMap(), budget = null)

    // ------------------------------------------------------------ denetim kaydı (18)

    /**
     * **Reddedilen denemeler** — veli özetinin ikinci yarısı (ticket 18).
     *
     * Yalnız **aktif** profilin satırları, en yeni önce. Başlık **geçmişten** çözülüyor:
     * ret anında `VideoStreams` doğmadığı için başlık kapıdan gelmiyor; geçmişte yoksa
     * `null` kalır ve ekran yalnız kimliği yazar. Uydurma başlık yazılmaz (aynı kural:
     * `VideoSummary.uploadedAt` "uydurma tarih yazılmaz").
     *
     * Bu okuma **PIN arkasındadır**: yüzeyi yalnız [ParentScreen]. Çocuk modunda çağıran
     * yok, dolayısıyla denetim kaydı çocuğa hiçbir yoldan görünmez.
     */
    fun denials(limit: Int = SqliteDenialLog.SHOWN): List<DenialView> {
        val profile = store.activeProfileId()
        return denialLog.rows(profile, limit).map { row ->
            DenialView(
                at = row.at,
                video = row.video,
                channel = row.channel,
                channelName = store.channelName(row.channel),
                title = watch.row(profile, row.video)?.title,
                reason = row.reason,
            )
        }
    }

    /** Depoda tutulan deneme sayısı (ekranda gösterilenden fazla olabilir). */
    fun denialCount(): Int = denialLog.count(store.activeProfileId())

    /**
     * **Denetim kaydını temizle** — tek düğme, yalnız aktif profil.
     *
     * Üç şeye **dokunmaz**, çünkü üçü başka dosyada: izleme geçmişi (`eytb_watch.db`),
     * bütçe (`eytb_budget.db`), listeler (`eytb_playlists.db`). Silinen satır sayısını
     * döndürür ki ekran "n kayıt silindi" diyebilsin — sessiz silme, velinin "sildim mi"
     * sorusunu cevapsız bırakırdı.
     */
    fun clearDenials(): Int {
        val removed = denialLog.clear(store.activeProfileId())
        bump()
        return removed
    }

    /**
     * **Geçmiş** kayıt sayısı — profil **silme onayı**'nın sayısı (ADR-0006).
     *
     * Diskteki satır sayısı; profil aktif olmak zorunda değil (başka bir çocuğun geçmişi de
     * sayılır). Okunamazsa `0` — sayı uydurmak, silme onayını yanlış bilgiyle vermek olurdu.
     */
    fun historyCount(profile: ProfileId): Int = watch.count(profile)

    /** **Liste** sayısı — profil silme onayı (ticket 21). Geçmişle aynı sözleşme. */
    fun playlistCount(profile: ProfileId): Int = playlistJournal.count(profile)

    /**
     * **"Tekrar izle"** şeridi (ticket 12): aktif profilin yarıda kalan videoları, en yeni önce.
     *
     * Allowlist **her çağrıda tazeden** okunur: kanal çıkarılınca şerit aynı karede boşalır
     * (`removeChannel` → `bump()` → feed yeniden çizilir). Satırlar silinmez, gizlenir —
     * kanal geri eklenirse geçmiş anında geri gelir. Süzme **tek** yerde:
     * [dev.eytb.playback.continueWatching]. Buradan `rows.take(n)` diye ikinci bir yol
     * yazan kod bir bug olur (ADR-0001).
     */
    fun continueWatching(limit: Int = CONTINUE_WATCHING_LIMIT): List<WatchRow> =
        dev.eytb.playback.continueWatching(
            rows = watch.rows(),
            allowList = AllowList(store.allowlistIds()),
            limit = limit,
        )

    /** Aktif profilin bütün geçmiş satırları — Geçmiş sekmesi (ticket 20) bunu okuyacak. */
    fun watchRows(): List<WatchRow> = watch.rows()

    // -------------------------------------------------------------------- geçmiş

    /**
     * **Geçmiş sekmesi**nin iki bölümü (ticket 20): "Devam et" + geri kalan.
     *
     * Allowlist **her çağrıda tazeden** okunur ve süzme tek yerde
     * ([dev.eytb.playback.historySections]) — kanal çıkarılınca satır aynı karede görünmez
     * olur (`removeChannel` → `bump()` → sekme yeniden çizilir). Satırlar **silinmez**,
     * gizlenir: kanal geri eklenirse geçmiş anında geri gelir.
     *
     * `decisionFor`/`engine()` **kullanılmıyor**: o yol bütçe/pencere retti döndürürdü ve
     * "bugünlük süren doldu" anında liste "Henüz bir şey izlemedin" derdi — çocuğun kendi
     * verisi hakkında yanlış bir cümle. Kilit zaten bütün çocuk ekranlarını kapatıyor.
     */
    fun history(): HistorySections =
        dev.eytb.playback.historySections(
            rows = watch.rows(),
            allowList = AllowList(store.allowlistIds()),
        )

    /**
     * **Tek satır sil** — silinen satırı döndürür (geri al şeridi onu geri yazacak).
     *
     * `revision` artırılıyor: liste aynı karede güncellenmeli, "sildim ama duruyor"
     * görüntüsü olmasın. Bütçeye dokunulmaz — bu bir kayıt, süre değil.
     */
    fun deleteHistory(video: dev.eytb.policy.VideoId): WatchRow? {
        val removed = watch.row(video) ?: return null
        watch.delete(video)
        bump()
        return removed
    }

    /**
     * **Geçmişi temizle** — yalnız aktif profilin satırları.
     *
     * Üç şey bilinçli olarak **yapılmıyor**:
     * 1. **bütçe sıfırlanmıyor** (`flushBudget` çağrılmıyor, deftere hiç dokunulmuyor) —
     *    "kaydı silerek süreyi geri almak" ADR-0001'in yasakladığı sınıftır; bu yüzden
     *    geçmiş ayrı dosyada duruyor ([SqliteWatchJournal]);
     * 2. kardeş profilin geçmişi silinmiyor (ADR-0006);
     * 3. oynatma durdurulmuyor: geçmiş bir kayıt, kapı değil — karar `PolicyEngine`'de.
     *
     * **Devam konumu da silinir** (ticket 20 / D5): `WatchStore.clear` belleği de boşaltıyor,
     * yani video bir sonraki açılışta baştan başlar — "sildim ama 12. dakikada başlıyor" yok.
     */
    fun clearHistory() {
        watch.clear()
        bump()
    }

    /** Geri al: satır **eski zamanıyla** geri yazılır (yeniden izleme değil, geri alma). */
    fun restoreHistory(row: WatchRow) {
        watch.restore(row)
        bump()
    }

    // ------------------------------------------------------------------ listeler (21)

    /*
     * ## Politika sınırı (ADR-0001)
     *
     * Bu blok **yeni bir içerik yolu açmıyor**. Yazma tarafı yalnız satır yazar (kimlik +
     * künye, **adres yok**); okuma tarafı yalnız satır listeler. Oynatma yine tek yol:
     * `Screen.Player` → `EytbPlayerScreen` → `Playback` → servis → `GatedContentSource.
     * streams()`. Liste "önceden onaylanmış" sayılmaz.
     *
     * ## Neden `decisionFor` değil, allowlist üyeliği
     *
     * Görünürlük ve ekleme yalnız **üyeliğe** bakar ([AllowList]). `PolicyEngine.
     * decideChannel` bütçeyi ve pencereyi de sorar: bugünkü süre dolduğunda liste boşalır
     * ve "kanal çıkarılınca görünmez, geri eklenince geri gelir" kuralı iki farklı "boş"u
     * aynı gösterirdi (aynı gerekçe: [history]).
     */

    /** Aktif profilin listeleri, elle sıraya göre. */
    fun playlists(): List<Playlist> = playlistJournal.playlists(store.activeProfileId())

    fun playlist(id: PlaylistId): Playlist? = playlistJournal.playlist(store.activeProfileId(), id)

    /**
     * Ekranın gördüğü öğeler: allowlist'te olanlar + **gizlenen sayısı**.
     *
     * Öğeler silinmez, gizlenir; kanal geri eklendiğinde aynı pozisyonda döner.
     */
    fun playlistItems(id: PlaylistId): VisibleItems =
        visibleItems(
            items = playlistJournal.items(store.activeProfileId(), id),
            allowList = AllowList(store.allowlistIds()),
        )

    /** Ham satırlar (gizlenenler dahil) — "Tümünü oynat" planı ve öğe sayısı için. */
    fun rawPlaylistItems(id: PlaylistId): List<PlaylistItem> =
        playlistJournal.items(store.activeProfileId(), id)

    /**
     * Yeni liste; boş ad yazılmaz (`null`). Pozisyon listenin sonuna (`MAX+1`).
     *
     * Kimlik UUID: yeniden kullanılmaz ve profil kimliğiyle karışmaz.
     */
    fun createPlaylist(name: String): Playlist? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val profile = store.activeProfileId()
        val playlist = Playlist(
            id = PlaylistId(UUID.randomUUID().toString()),
            profileId = profile,
            name = trimmed,
            position = PlaylistRules.appendPosition(emptyList()),
            createdAtMs = now().toEpochMilli(),
        )
        val positioned = playlist.copy(
            position = (playlistJournal.playlists(profile).maxOfOrNull { it.position } ?: -1) + 1,
        )
        playlistJournal.create(positioned)
        bump()
        return positioned
    }

    /** `false` = yazılmadı (boş ad ya da liste yok). */
    fun renamePlaylist(id: PlaylistId, name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        val profile = store.activeProfileId()
        if (playlistJournal.playlist(profile, id) == null) return false
        playlistJournal.rename(profile, id, trimmed)
        bump()
        return true
    }

    /** Liste **ve öğeleri** silinir; sıra boşluğu kapatılır (tek işlemde). */
    fun deletePlaylist(id: PlaylistId): Boolean {
        val profile = store.activeProfileId()
        if (playlistJournal.playlist(profile, id) == null) return false
        playlistJournal.delete(profile, id)
        playlistJournal.reorder(profile, playlistJournal.playlists(profile))
        bump()
        return true
    }

    /** Listeyi bir adım yukarı (`-1`) / aşağı (`+1`); uçta no-op. */
    fun movePlaylist(id: PlaylistId, delta: Int): Boolean {
        val profile = store.activeProfileId()
        val before = playlistJournal.playlists(profile)
        val after = PlaylistRules.move(before, id, delta)
        if (after.map { it.id } == before.map { it.id }) return false
        playlistJournal.reorder(profile, after)
        bump()
        return true
    }

    /**
     * Videoyu listeye ekler. Sonuç üç durumdan biri: eklendi / zaten listede / izin yok.
     *
     * Kanal bilgisi **zorunlu**, tahmin edilmiyor: görünürlük ve kuyruk ona bakıyor.
     * `NotAllowed` durumunda hiçbir satır yazılmaz (izin verilmeyen içeriğe yeni yol yok).
     */
    fun addToPlaylist(
        playlistId: PlaylistId,
        videoId: dev.eytb.policy.VideoId,
        channelId: ChannelId,
        title: String,
        durationSeconds: Long,
        thumbnailUrl: String?,
    ): AddOutcome {
        val profile = store.activeProfileId()
        if (playlistJournal.playlist(profile, playlistId) == null) {
            // Liste yoksa (silinmiş olabilir) yazma yolu kapalı; "izin yok" değil, sessiz
            // bir ret: çağıran yüzey listeyi yeniden okur.
            return AddOutcome.NotAllowed(channelId)
        }
        val candidate = PlaylistItem(
            playlistId = playlistId,
            profileId = profile,
            videoId = videoId,
            channelId = channelId,
            title = title,
            durationSeconds = durationSeconds,
            thumbnailUrl = thumbnailUrl,
            position = PlaylistRules.appendPosition(emptyList()),
            addedAtMs = now().toEpochMilli(),
        )
        val outcome = PlaylistRules.add(
            existing = playlistJournal.items(profile, playlistId),
            candidate = candidate,
            allowList = AllowList(store.allowlistIds()),
        )
        if (outcome is AddOutcome.Added) {
            // SQL pozisyonu kendi transaction'ı içinde yeniden hesaplıyor: kural tek yerde.
            val written = playlistJournal.insert(candidate)
            bump()
            if (!written) return AddOutcome.AlreadyPresent(videoId)
        }
        return outcome
    }

    /**
     * **Listeden çıkar** — çıkarılan satırı **döndürür** (geri al onu eski yerine koyacak).
     *
     * Kaynak: Flow (GPL-3.0) `PlaylistDao.kt:140-157` `takePlaylistVideos` — *"Removes
     * [videoIds] as one change **and returns their entries, so the removal can be undone**"*.
     * Satır geri dönmezse geri alma yolu yoktur: geri yazılacak pozisyon ve künye kaybolur.
     *
     * **Kapı (ADR-0001):** dönen satır yalnız kimlik + künye taşır, adres taşımaz; geri
     * almak onu "onaylanmış" yapmaz. Oynatma yine `Screen.Player` → `GatedContentSource`.
     */
    fun removeFromPlaylist(playlistId: PlaylistId, videoId: dev.eytb.policy.VideoId): PlaylistItem? {
        val profile = store.activeProfileId()
        val before = PlaylistRules.ordered(playlistJournal.items(profile, playlistId))
        val removed = before.firstOrNull { it.videoId == videoId } ?: return null
        playlistJournal.remove(profile, playlistId, videoId)
        playlistJournal.rewritePositions(
            profile,
            playlistId,
            PlaylistRules.closeGap(before.filterNot { it.videoId == videoId }),
        )
        bump()
        return removed
    }

    /**
     * **Geri al** — çıkarılan satırı **eski yerine** koyar (upstream `restorePlaylistVideos`).
     *
     * Sondan ekleme **değil**: pozisyon satırın kendi `position`'ından geliyor, kural
     * `PlaylistRules.insertAt`'te (saf, testli). Profil değiştiyse yazılmaz — geri alma
     * başka bir çocuğun listesine satır sokmamalı (ADR-0006).
     */
    fun restorePlaylistItem(playlistId: PlaylistId, item: PlaylistItem) {
        val profile = store.activeProfileId()
        if (item.profileId != profile || item.playlistId != playlistId) return
        val ordered = PlaylistRules.ordered(playlistJournal.items(profile, playlistId))
        playlistJournal.restore(item, PlaylistRules.insertAt(ordered, item, item.position))
        bump()
    }

    /** Öğeyi listede bir adım yukarı/aşağı taşır; uçta no-op (`false`). */
    fun movePlaylistItem(playlistId: PlaylistId, videoId: dev.eytb.policy.VideoId, delta: Int): Boolean {
        val profile = store.activeProfileId()
        val before = PlaylistRules.ordered(playlistJournal.items(profile, playlistId))
        val after = PlaylistRules.move(before, videoId, delta)
        if (after.map { it.videoId } == before.map { it.videoId }) return false
        playlistJournal.rewritePositions(profile, playlistId, after)
        bump()
        return true
    }

    /** "Listeye ekle" yüzeyi: bu video hangi listelerde var? (işaret için) */
    fun playlistsContaining(videoId: dev.eytb.policy.VideoId): Set<PlaylistId> =
        playlistJournal.playlistIdsContaining(store.activeProfileId(), videoId)

    // ------------------------------------- kanaldan kaydedilen listeler (ticket 36)

    /**
     * **Kanal listeleri kitaplığı** — kaydedilen listeler, en yeni kayıt önce.
     *
     * Yerel [playlists] listesinden ayrı okunuyor: ikisi ayrı şey (biri düzenlenebilir,
     * öteki kaynaktan bir görünüm). `Listeler` sekmesi ikisini **ayrı bölüm** olarak
     * çiziyor, böylece hangisinin ne olduğu karışmıyor.
     */
    fun savedChannelPlaylists(): List<SavedChannelPlaylist> =
        playlistJournal.savedChannelPlaylists(store.activeProfileId())

    fun savedChannelPlaylist(playlistId: String): SavedChannelPlaylist? =
        playlistJournal.savedChannelPlaylist(store.activeProfileId(), playlistId)

    /** Kanal sayfasındaki yer imi ikonunun durumu. */
    fun isChannelPlaylistSaved(playlistId: String): Boolean =
        playlistJournal.isChannelPlaylistSaved(store.activeProfileId(), playlistId)

    /**
     * Yer imini aç/kapat — çocuk yapabilir, **PIN yok** (ADR-0007 Q2 = b).
     *
     * Kaydetmek **izin vermez**: yazılan şey bir *kayıt defteri* satırıdır (kimlik + ad);
     * liste açıldığında her video yine `content.playlistItems` ile kanal allowlist'ine göre
     * süzülür. Kanal allowlist'ten çıkarsa satır **silinmez** (kullanıcı verisi), liste boş
     * görünür — [dev.eytb.lists.savedPlaylistEmptiness] o durumu `AllFiltered` diye ayırıyor.
     *
     * @return yeni durum: `true` = artık kayıtlı.
     */
    fun toggleSavedChannelPlaylist(
        channel: ChannelId,
        channelName: String,
        playlist: ChannelPlaylist,
    ): Boolean {
        val profile = store.activeProfileId()
        val saved = playlistJournal.isChannelPlaylistSaved(profile, playlist.id)
        if (saved) {
            playlistJournal.removeChannelPlaylist(profile, playlist.id)
        } else {
            playlistJournal.saveChannelPlaylist(
                SavedChannelPlaylist(
                    playlistId = playlist.id,
                    profileId = profile,
                    channelId = channel,
                    channelName = channelName,
                    name = playlist.name,
                    videoCount = playlist.videoCount,
                    savedAtMs = now().toEpochMilli(),
                ),
            )
        }
        bump()
        return !saved
    }

    /** Kaydı kaldırır; `false` = zaten kayıtlı değildi. */
    fun removeSavedChannelPlaylist(playlistId: String): Boolean {
        val removed = playlistJournal.removeChannelPlaylist(store.activeProfileId(), playlistId)
        if (removed) bump()
        return removed
    }

    /**
     * **Kuyruk planı** — yalnız kimlik taşır, izin taşımaz (bkz. `PlaylistQueuePlan`).
     *
     * Servise giden şey sıralı kimlik listesidir; her kimlik sırası geldiğinde kapıdan
     * yeniden geçer. Bu yüzden plan "önceden onaylanmış" değildir.
     */
    fun playlistQueue(playlistId: PlaylistId, fromVideoId: dev.eytb.policy.VideoId? = null): PlaylistQueuePlan =
        playlistQueuePlan(
            items = playlistJournal.items(store.activeProfileId(), playlistId),
            allowList = AllowList(store.allowlistIds()),
            fromVideoId = fromVideoId,
        )

    // ------------------------------------------------------------------- motor

    /**
     * Bir profil için taze motor. Ucuz; ağ yok. Profil her kararda **yeniden okunmaz**:
     * çağıran profili verir, motor o profilin ayarlarıyla kurulur (profil geçişi yeni bir
     * motor demektir, ama defter ve saat aynı kalır).
     */
    fun engineFor(profile: Profile): PolicyEngine =
        PolicyEngine(profile = profile, ledger = ledger, clock = clock)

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
        val local = instant.atZone(clock.zone).toLocalDateTime()
        return schedule.currentCycleStart(local)?.atZone(clock.zone)?.toInstant()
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

    /** Bütün profiller, sıralı. Açılış seçimi ve ebeveyn ekranı okur. */
    fun profiles(): List<Profile> = store.profiles()

    /** Silme **kararı** (yazmadan): düğme durumu ve gerekçe tek kuraldan gelir (ticket 44). */
    fun profileDeletion(id: ProfileId): ProfileDeletion = store.profileDeletion(id)

    fun activeProfile(): Profile = store.activeProfile()

    /**
     * Profil değiştir — **şifre yok** (ADR-0006). Geçiş anında etkilidir: motor, kapı ve
     * süpervizör bir sonraki kararda yeni profili okur.
     *
     * Önce yazma: eski profilin son dakikaları bellekte kalmasın (flush zaten bütün
     * profilleri yazar, ama kenarı açıkça işaretlemek kayıp penceresini kapatır).
     */
    fun switchProfile(id: ProfileId) {
        if (store.profile(id) == null) return
        flushBudget("profil değişimi")
        store.setActiveProfile(id)
        // Geçmiş de profille birlikte değişir: yeni profilin satırları diskten gelir, eskisi
        // bellekten bırakılır. Bu yapılmazsa şerit bir çocuğun videolarını diğerine
        // gösterirdi (ADR-0006).
        watch.hydrate(id)
        // **İndirmeler de profille değişir** (ticket 27): kütüphane, defter ve kapı yeni
        // profilin. Kurulum yapılmasaydı yeni profilin çocuğunun başlattığı indirme eski
        // profilin defterine yazılırdı. Süren bir iş etkilenmez: `DownloadService` kuyruğa
        // alırken `Deps`i yakalıyor.
        installDownloads()
        bump()
        // Kilit bu profile bağlı: süpervizör hemen yeniden karar versin.
        supervisor.poke()
    }

    /** Yeni profil; adı ebeveynden gelir. */
    fun addProfile(name: String): Profile {
        val profile = store.addProfile(name)
        bump()
        return profile
    }

    fun renameProfile(id: ProfileId, name: String) {
        store.renameProfile(id, name)
        bump()
    }

    /** Bir adım yukarı (`-1`) / aşağı (`+1`). Uçta hiçbir şey olmaz. */
    fun moveProfile(id: ProfileId, delta: Int) {
        if (store.moveProfile(id, delta)) bump()
    }

    /**
     * Profili **ve** verisini siler: ayarlar, kullanım dakikaları, dakika kırpıntısı.
     * Onay ekranı ne kaybedileceğini sayıyla söyler (ADR-0006).
     *
     * Desteklenmeyen silme **istisna değil**, dönüş değeri: son profil
     * ([ProfileDeletion.RefusedLastProfile]) ya da olmayan kimlik
     * ([ProfileDeletion.NotFound]) hiçbir depoya dokunmadan geri döner. Karar `:policy`'de
     * ([dev.eytb.policy.ProfileDeletion.decide]) — bu metot yalnız uygular, yani ikinci bir
     * giriş yolu (debug köprüsü) kuralı atlayamaz.
     */
    fun deleteProfile(id: ProfileId): ProfileDeletion {
        // **Karar önce ve yazmadan**: reddedilen silme (son profil / olmayan kimlik)
        // hiçbir depoya dokunmaz. Karar `:policy`'de; bu metot yalnız uygular.
        val decision = store.profileDeletion(id)
        if (decision !is ProfileDeletion.Allowed) return decision

        // **Veri önce, ayar sonra** — sıra [ProfileDeleteRunner]'da, listesi [ProfileStore]'da.
        // Yarıda kesilirse geriye sahipsiz veri kalır (zararsız); tersi sıra var olmayan bir
        // profile işaret eden ayar bırakırdı (sessiz sınır kaybı).
        ProfileDeleteRunner.run { target -> forgetProfileStore(target, id) }

        // Silinen profil aktifse bellek ondan kurtulmalı: yeni aktif profil diskten gelir.
        if (watch.activeProfile() == id) watch.hydrate(store.activeProfileId())
        // Bağımlılıklar yeni aktif profile göre yeniden kurulur (kütüphane + kapı).
        installDownloads()
        bump()
        supervisor.poke()
        return decision
    }

    /**
     * Bir deponun profil satırlarını siler. Tek yer: `ProfileStore`'a eklenen depo burada
     * dal açmazsa `ProfileDeletePlanTest` kaynağı okuyup **kırmızı** olur (eksik depo =
     * "profil silindi" diyen bir ekranda hayatta kalan veri).
     */
    private fun forgetProfileStore(target: ProfileStore, id: ProfileId) {
        when (target) {
            ProfileStore.LEDGER -> ledger.clear(id)
            ProfileStore.METER -> meter.forget(id)
            ProfileStore.BUDGET -> journal.delete(id)
            ProfileStore.WATCH -> watch.deleteProfile(id)
            // Listeler (ticket 21): atlanırsa "profil silindi, listeleri duruyor" olur — ve
            // kimlik yeniden kullanılmadığı için o satırlar hiç silinmez (ADR-0006).
            ProfileStore.PLAYLISTS -> playlistJournal.deleteProfile(id)
            ProfileStore.AUDIT -> denialLog.deleteProfile(id)
            // **Ziyaret damgası** (parite #13): `forget` vardı, çağrılmıyordu; damga kalırsa
            // silinen profilin "gördüm" anı sahipsiz durur ve hiç temizlenmez.
            ProfileStore.FEED_VISITS -> feedVisits.forget(id)
            // İndirmeler (ticket 27): profil başına dizin; atlanırsa megabaytlar diskte kalır.
            ProfileStore.DOWNLOADS -> forgetDownloads(id)
            // **Ayarlar en son** ([ProfileDeleteRunner] sırası). `removeProfile` kararı
            // yeniden okur; arada bir şey değişmediyse (tek yol) sonuç zaten izinlidir.
            ProfileStore.PARENT -> store.removeProfile(id)
        }
    }

    /**
     * **Teşhis** (parite #13): ziyaret damgası duran profil kimlikleri. Salt okuma;
     * `dump`/`visit-keys` için. Silinen profilin damgası kalmış mı, tek bakışta okunur.
     */
    fun feedVisitProfiles(): List<String> = feedVisits.stampedProfiles()

    /** İndirme dizini + bellekteki kütüphane/kapı/ilerleme kayıtları (ticket 27). */
    private fun forgetDownloads(id: ProfileId) {
        val downloadRoot = downloadLibrary(id).root
        synchronized(libraries) { libraries.remove(id) }
        synchronized(localGates) { localGates.remove(id) }
        downloadProgress.clearAll()
        if (downloadRoot.exists() && !downloadRoot.deleteRecursively()) {
            android.util.Log.w("EytbApp", "profil indirmeleri silinemedi: $downloadRoot")
        }
    }

    // ------------------------------------------------------------------ kurulum

    /**
     * İlk çalıştırma: PIN kaydını yaz **ve** anlamlı varsayılanları kur.
     *
     * Varsayılanlar neden burada: `PolicyEngine` bütçe yapılandırılmamışsa ya da
     * **program penceresi** yoksa hiçbir şeye izin vermez (`NO_BUDGET_CONFIGURED` /
     * `NO_SCHEDULE_CONFIGURED`). Kurulumdan sonra ebeveyni ilk açtığında "hiçbir şey
     * oynamıyor" ile karşılaşmak, ayarı olmayan bir uygulama izlenimi verirdi. 120 dk ve
     * 07:00–22:00 ebeveyn modundan değiştirilebilir; gizli bir varsayılan değil, ekranda
     * yazıyor. Varsayılanlar **aktif profile** yazılır (tek profilde: `default`).
     */
    fun completeSetup(pin: String): PinSetupResult {
        val chars = pin.toCharArray()
        val result = try {
            PinSetup.create(chars)
        } finally {
            chars.fill('\u0000')
        }
        // **Zayıf PIN kaydı yazılmaz** (ticket 41): kural `:auth`'ta (`PinRules`) ve PIN
        // değiştirme yolu da aynı kuralı kullanıyor. Sessiz bir "olmadı" yok: sonuç
        // [PinSetupResult.Weak] olarak dönüyor ki ekran hangi kurala takıldığını söylesin.
        if (result !is PinSetupResult.Saved) return result

        store.savePin(result.record)
        if (store.budget() == null) store.saveBudget(DEFAULT_BUDGET)
        if (store.window() == null) store.saveWindow(DEFAULT_WINDOW)
        bump()
        return result
    }

    // ------------------------------------------------------------ kanal allowlist
    fun allowlist(): List<ChannelId> =
        store.allowlistIds().sortedBy { store.channelName(it) ?: it.value }

    fun channelName(id: ChannelId): String? = store.channelName(id)

    // ------------------------------------------------------- feed sıralaması (35)

    /*
     * ## Akış artık **yerel**: ağ yok (ADR-0008)
     *
     * Ticket 35'ten önce feed, kanal başına `latestUploads` ağ okumasıyla kuruluyordu.
     * Şimdi kaynak **yerel indeks** (`IndexDao.feedPool`): aynı allowlist, aynı video
     * kümesi, ama çevrimdışı çalışıyor ve sıralamanın girdisi olacak geçmiş/künye
     * verisi yerelde. Kaçınılmaz sonucu da kabul ediyoruz: indekste olmayan video
     * akışta yok — indeks kanal başına [dev.eytb.index.backfill.BackfillRules.DEFAULT_DEPTH]
     * derinliğinde ve taranması arka planda (`IndexSweeper`), "Yenile" onu tetikliyor.
     */

    /** Akış havuzu — yalnız **izinli** kanalların indekslenmiş videoları. */
    private val feedPool: dev.eytb.index.room.RoomFeedPool by lazy {
        dev.eytb.index.room.RoomFeedPool(indexDb.indexDao())
    }

    /** Sıralayıcı — durumsuz, ayarları varsayılan (`RankConfig`). */
    private val ranker = dev.eytb.index.feed.OfflineRanker()

    /**
     * **İzleme sinyalleri** — sıralayıcının geçmişten gördüğü tek şey.
     *
     * Sınıflandırma burada **yapılmıyor**: `%3–%90 yarıda kalan` ve `bitirilmiş`
     * tanımı `:playback`'te ([dev.eytb.playback.ContinueWatchingRule]) tek yerde duruyor;
     * burada yalnız satırdan sinyala eşleme var ([watchSignalOf]). İkinci bir yüzde
     * eşiği yazmak, şerit ile sıralayıcının aynı videoya farklı karar vermesi demekti.
     *
     * Satırlar **aktif profilin**: indeks cihaz başına ortak, geçmiş değil (ADR-0006).
     */
    fun watchSignals(): List<dev.eytb.index.feed.WatchSignal> =
        watch.rows().mapNotNull(::watchSignalOf)

    /**
     * **Akış bölmeleri** — boru hattı (Flow'un `buildHomeFeedLanes`'i) + bizim sıralayıcı.
     *
     * Tek kurulum noktası: arayüz de debug köprüsü de buradan okuyor, yoksa "ekranda
     * gördüğüm sıra ile raporladığım sıra aynı mı" sorusunun iki cevabı olurdu.
     *
     * Önbellek anahtarı allowlist + profil + geçmiş parmak izi + indeks satır sayısı
     * ([dev.eytb.index.feed.FeedCache.keyOf]); kanal çıkarıldığı an anahtar değişir, yani
     * "anında düşer" maddesi bir `filter` satırına değil **anahtarın kendisine** dayanıyor.
     *
     * **Ana thread'den çağırma:** içinde iki Room okuması var (havuz + indeks sayacı).
     * Çağıranlar bunu `Dispatchers.IO` içinde yapıyor ([dev.eytb.EytbRoot] `ChildFeed`,
     * debug köprüsünün `feed` op'unda ayrı thread).
     */
    fun feedLanes(useCache: Boolean = true): dev.eytb.index.feed.FeedLanes {
        val at = now()
        val channels = store.allowlistIds()
        val history = watchSignals()
        val key = dev.eytb.index.feed.FeedCache.keyOf(
            profile = store.activeProfileId().value,
            allowList = channels,
            history = history,
            indexVideoCount = indexStatus().videoCount,
        )
        if (useCache) dev.eytb.index.feed.FeedCache.get(key, at)?.let { return it }

        val lanes = dev.eytb.index.feed.buildHomeFeedLanes(
            pool = feedPool.pool(channels),
            history = history,
            allowList = channels,
            now = at,
            // Sıralayıcı **parametre**: boru hattı motorsuz test edilebilsin (Flow'un kararı).
            rank = ranker::rank,
            nameOf = { id -> store.channelName(id) },
        )
        if (useCache) dev.eytb.index.feed.FeedCache.put(key, lanes, at)
        return lanes
    }

    /**
     * **Güvenilir** şimdi — "son video 2 gün önce" gibi metinlerin tek zaman kaynağı.
     *
     * `Instant.now()` arayüzde çağrılmıyor: saat ileri sarma hilesi bütçede yakalanıyor
     * (`TrustedClock`), arayüzün de aynı çıpaya bakması iki ayrı zaman çizgisi doğmasını
     * engelliyor. Ucuz: yalnızca okuma.
     */
    fun now(): Instant = clock.tick().instant

    // ------------------------------------------------------------ feed tazeliği

    /**
     * **Son feed ziyareti** — aktif profilin (ticket 13). `null` = ilk ziyaret.
     *
     * Okuma ve yazma ayrı anlardır: arayüz bu değeri **oturum başında bir kez** okur
     * (bölümleme ondan türer) ve liste göründüğünde [markFeedVisited] ile yenisini yazar.
     * Tek bir alanı hem okuyup hem yazmak, "yeni" bölümünü yazıldığı anda yok ederdi.
     */
    fun lastFeedVisit(): Instant? = feedVisits.lastVisit(store.activeProfileId())

    /** Feed görüldü damgası. Arayüz yazar; diske giden yol çağıranda (IO) kalır. */
    fun markFeedVisited(at: Instant = now()) {
        feedVisits.markVisited(store.activeProfileId(), at)
    }

    /**
     * Damgayı **doğrudan** yazar / siler ([at] `null` = ilk ziyaret).
     *
     * Yalnız debug köprüsü kullanıyor: "çocuk dün bakmıştı" durumunu yeniden üretmek
     * için gün beklemek yerine damga geriye alınıyor. Üründe çağıran yok — arayüz yolu
     * [markFeedVisited] ("şimdi").
     */
    fun setLastFeedVisit(at: Instant?) {
        val profile = store.activeProfileId()
        if (at == null) feedVisits.forget(profile) else feedVisits.markVisited(profile, at)
    }

    /**
     * **Kanal listesi içe aktarma** (ticket 15): tek çağrı, üç sayaç.
     *
     * Yazma **yeni bir yol değil**: her çözülen kanal [addChannel]'dan geçer, yani içe
     * aktarılan kanal da aynı allowlist'e ve aynı indeks tazelemesine girer (ADR-0001).
     *
     * **Çözmeleme [channelDirectory]'den** (ticket 49): kapılı `ContentSource`'tan
     * çözümek, eklenmemiş kanal için kapının haklı reddini (`CHANNEL_NOT_ALLOWED`) veriyordu —
     * içe aktarma kendi kendini kilitliyordu. Dizin yalnız künye döndürür ve ebeveyn
     * modunda açıktır; içerik kararı bu değişiklikten etkilenmez.
     *
     * Çözülemeyen satır **raporlanır**, atılmaz: [ImportReport.unresolved] satırın kendisini
     * taşır. Yarım kimlik buradan geçemez — süzgeç [ChannelImport.run] içinde.
     */
    fun importChannels(text: String): ImportReport {
        val report =
            ChannelImport.run(text, existing = store.allowlistIds()) { line ->
                // Dar tür → mevcut yazma sözleşmesi (`ChannelSummary`): avatar taşınmaz,
                // çünkü dizin onu bilmez (`addChannel` zaten yalnız kimlik + ad yazar).
                channelDirectory.lookupChannel(line)?.let { lookup ->
                    ChannelSummary(channelId = lookup.id, name = lookup.name, avatarUrl = null)
                }
            }
        for (summary in report.added) addChannel(summary)
        return report
    }

    /** `false` = kanal zaten listede (ad güncellenmiş olabilir). */
    fun addChannel(summary: ChannelSummary): Boolean {
        val added = store.addChannel(summary.channelId, summary.name)
        bump()
        // Yeni kanal: indeks taraması hemen istensin (ticket 29). İstenmezse arama ekranı
        // "kanallar hazırlanıyor"da kalır ve o cümlenin doğru olması bir işin **başlamasına** bağlıdır.
        startIndexing()
        return added
    }

    fun removeChannel(id: ChannelId) {
        store.removeChannel(id)
        // İzin gitti, künye de gitsin: allowlist'te olmayan bir kanalın "son video" kaydı
        // kalırsa geri eklendiğinde bayat bir tarih doğru görünür.
        channelSnapshots.forget(id)
        bump()
        // Satırlar ancak kanal **hiçbir profilde** kalmadıysa silinir; kararı sürücü veriyor
        // (`IndexSweeper.sweepLocked`), burada ikinci bir kural yazmıyoruz (ADR-0006).
        startIndexing()
        supervisor.poke()
    }

    // ---------------------------------------------------- kanal sınırları (ticket 24)

    /**
     * Bir kanalın **günlük tavanı**; `null` = tavan yok (`0` değil — `0` kanalı kapatır).
     *
     * Ebeveyn ekranı okur. Karar tarafında ikinci bir okuma yok: motor her kararda
     * [store]'dan aktif profili kuruyor, yani tavan değişimi bir sonraki kararda geçerli.
     */
    fun channelCap(id: ChannelId): Minutes? = store.cap(id)

    /**
     * Tavanı yazar; `null` **kaldırır**. Kaldırma **aynı gün** etkilidir (ticket 24):
     * motor tavanı her seferinde profilden okuyor, süreç yeniden başlamıyor.
     *
     * `false` = yazılmadı (kanal allowlist'te değil, ya da profil yok).
     */
    fun saveChannelCap(id: ChannelId, minutes: Minutes?): Boolean {
        val written = store.saveCap(id, minutes)
        bump()
        // Karar bir sonraki turda verilsin: kilit/oynatma bu ayara bağlı.
        supervisor.poke()
        return written
    }

    // -------------------------------------------------------- bütçe ve pencere

    fun budget(): Minutes? = store.budget()

    fun saveBudget(minutes: Minutes) {
        store.saveBudget(minutes)
        bump()
        // Kilit bu ayara bağlı: süpervizör hemen yeniden karar versin, yoksa ebeveyn
        // "kaydettim ama ekran hâlâ kilitli" diye bir saniye bekler.
        supervisor.poke()
    }

    fun window(): Window? = store.window()

    /** Geçersiz pencere (başlangıç ≥ bitiş) yazılmaz; arayüz `false` görüp uyarır. */
    fun saveWindow(startHour: Int, startMinute: Int, endHour: Int, endMinute: Int): Boolean {
        val window = runCatching {
            Window(
                dev.eytb.policy.TimeOfDay(startHour, startMinute),
                dev.eytb.policy.TimeOfDay(endHour, endMinute),
            )
        }.getOrNull() ?: return false
        store.saveWindow(window)
        bump()
        supervisor.poke()
        return true
    }

    fun schedule(): Schedule = store.activeProfile().schedule

    // ---------------------------------------------------------------------- görünüm

    /** Dinamik renk opt-in; varsayılan kapalı (sıcak Cream Paper paleti). */
    fun dynamicColor(): Boolean = store.dynamicColor()

    fun saveDynamicColor(enabled: Boolean) {
        store.saveDynamicColor(enabled)
        bump()
    }

    // -------------------------------------------------------------------- görünüm (17)

    /**
     * **Karanlık mod** (ticket 17, D11): `SYSTEM` / `LIGHT` / `DARK`, cihaz başına.
     * `revision` artırılıyor: `MainActivity` onu okuduğu için tema aynı karede yeniden kurulur
     * (yeniden başlatma istemez).
     */
    fun themeMode(): AppTheme = store.themeMode()

    fun saveThemeMode(mode: AppTheme) {
        store.saveThemeMode(mode)
        bump()
    }

    /** **Feed düzeni**: liste (varsayılan) veya ızgara. */
    fun feedLayout(): FeedLayout = store.feedLayout()

    fun saveFeedLayout(layout: FeedLayout) {
        store.saveFeedLayout(layout)
        bump()
    }

    /**
     * **Thumbnail kalitesi**. Yazma `bump()` çağırıyor ama feed'i **yeniden çekmiyor**:
     * `ChildFeed` artık `revision`'a değil allowlist değerine bağlı (risk R1), yalnız
     * kartlar yeniden çizilir — yani ağ turu yok, uçak modunda liste silinmez.
     */
    fun thumbnailQuality(): ThumbnailQuality = store.thumbnailQuality()

    fun saveThumbnailQuality(quality: ThumbnailQuality) {
        store.saveThumbnailQuality(quality)
        bump()
    }

    /** **Veri tasarrufu** (D12): açıkken oynatma tavanı 480p. Thumbnail'i ezmez. */
    fun dataSaver(): Boolean = store.dataSaver()

    fun saveDataSaver(enabled: Boolean) {
        store.saveDataSaver(enabled)
        bump()
    }

    /**
     * Oynatma için video çözünürlük tavanı — `NewPipeContentSource`'a verilen tek değer.
     *
     * Sayı `:app`'te: `:app` extractor tiplerini görmez, `TrackSelector` de `:data-extractor`
     * içinde. İki sabit (`DataSaverMaxHeight`, `DefaultMaxHeight`) tek yerde (`Appearance.kt`)
     * duruyor ve eşleşmeleri `:app` testinde kilitli.
     */
    fun streamHeightCap(): Int = if (store.dataSaver()) DataSaverMaxHeight else DefaultMaxHeight

    /**
     * Altyazı **varsayılan açık** tercihi (ticket 16). Global anahtar (D9): dil tercihi
     * profilin kısıtı değil. Oynatıcı her yeni videoda bunu okur.
     */
    fun subtitleDefaultOn(): Boolean = store.subtitleDefaultOn()

    fun saveSubtitleDefaultOn(enabled: Boolean) {
        store.saveSubtitleDefaultOn(enabled)
        bump()
    }

    fun pinState(): PinState = store.pinState()

    /**
     * **PIN değiştirme** (ticket 41) — tek giriş noktası: ebeveyn ekranı da debug köprüsü de
     * buradan geçer, yani kural (kilit, mevcut PIN doğrulaması, merdiven, zayıf PIN) iki yerde
     * yaşamaz. Kurallar `:auth/PinChange`'te; burada iki şey yapılıyor:
     *
     * 1. Başarılı değişim **olay** olarak yazılıyor ([ParentStore.EVENT_PIN_CHANGED]): değer
     *    değil olay — kayıt PIN'i geri çözemez.
     * 2. Sürüm artıyor: ekran "değişti" hâlini görsün.
     *
     * Ebeveyn oturumunun kapanması [ParentSession.changePin] içinde: kural, oturumun sahibinin
     * yanında duruyor.
     */
    fun changePin(current: String, newPin: String, confirm: String): PinChangeResult {
        val result = session.changePin(current, newPin, confirm)
        if (result is PinChangeResult.Changed) {
            store.recordPinEvent(clock.tick().instant, ParentStore.EVENT_PIN_CHANGED)
            bump()
        }
        return result
    }

    /** Son PIN olayları (en yeni sonda) — cihaz kanıtı (`dump`) ve testler buradan okur. */
    fun pinEvents(): List<String> = store.pinEvents()

    private fun bootCount(): Int = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT)
    }.getOrDefault(-1)

    private fun bump() {
        revision++
    }

    private companion object {
        /** Ebeveyn değiştirebilir; gizli değil, ekranda görünüyor. */
        val DEFAULT_BUDGET = Minutes(120)
        val DEFAULT_WINDOW = Window(
            dev.eytb.policy.TimeOfDay(7, 0),
            dev.eytb.policy.TimeOfDay(22, 0),
        )
    }
}
