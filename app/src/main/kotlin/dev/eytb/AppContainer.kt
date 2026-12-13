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
import dev.eytb.auth.PinHasher
import dev.eytb.data.NewPipeContentSource
import dev.eytb.gate.ChannelSummary
import dev.eytb.gate.ContentSource
import dev.eytb.gate.GatedContentSource
import dev.eytb.playback.BudgetJournal
import dev.eytb.playback.BudgetPersister
import dev.eytb.playback.PlaybackEnforcer
import dev.eytb.playback.PlaybackRuntime
import dev.eytb.playback.SessionAccountant
import dev.eytb.playback.UsageMeter
import dev.eytb.policy.AllowList
import dev.eytb.policy.BudgetLedger
import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import dev.eytb.policy.Minutes
import dev.eytb.policy.PolicyDecision
import dev.eytb.policy.PolicyEngine
import dev.eytb.policy.Schedule
import dev.eytb.policy.TrustedClock
import dev.eytb.policy.Usage
import dev.eytb.policy.Window
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * Uygulama ömürlü tek nesne grafiği — elle DI, çerçeve yok.
 *
 * Üç değişmez:
 *
 * 1. **Tek `ContentSource`.** Feed de oynatma da indirme de aynı örneği kullanır
 *    ([PlaybackRuntime]); iki ayrı örnek iki ayrı kapı demek olurdu (ADR-0001).
 * 2. **Tek `BudgetLedger` ve tek `TrustedClock`.** Motor her ayar değişikliğinde yeniden
 *    kuruluyor, ama defter ve saat *paylaşılan*: yeni bir defter bütçeyi sıfırlar, yeni
 *    bir saat "zaman ilerlemedi" varsayımıyla saat hilesini geri getirir.
 * 3. **Tek yazar.** **Kanal allowlist**, bütçe ve pencere yalnızca buradan yazılır;
 *    yazan her yol [revision]'ı artırır, arayüz onu okuyarak yeniden çizilir.
 *
 * ## Kalıcılık buradan başlar
 *
 * Defter ve saat **bellekte** yaşar ama doğuşları diskten gelir: açılışta
 * [BudgetJournal] bir kez okunur, `TrustedClock` [TrustedClock.fromAnchor] ile o çıpadan
 * kurulur, defter yazılan dakikalarla geri oynatılır ([BudgetPersister.restore]).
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
 * motor **tedarikçisi** veriliyor; her karar güncel ayarı okur.
 */
class AppContainer(private val context: Context) {

    /** `:app` extractor'a değil, yalnızca `HttpFetcher` arayüzüne bağlı. */
    private val fetcher = HttpsFetcher()

    /** Ebeveynin yazdığı her şey; süreç ölürse buradan devam edilir. */
    val store = ParentStore(context)

    /** Defter + çıpa deposu. Açılışta bir kez okunur. */
    private val journal: BudgetJournal = SqliteBudgetJournal(context)

    private val restored = runCatching { journal.read() }
        .onFailure { android.util.Log.e("EytbApp", "bütçe kaydı okunamadı", it) }
        .getOrNull()

    /** Bütçe defteri: tek örnek, her motor onu paylaşır. */
    private val ledger = BudgetLedger()

    /**
     * **Güvenilir saat** — tek örnek. İki örnek iki ayrı zaman çizgisi demek olurdu ve
     * saat ileri sarma hilesi tam bu yüzden geri gelirdi. `System.nanoTime()` **değil**:
     * derin uykuda ilerlemez (bkz. `:policy/TrustedClock`).
     *
     * Diskte çıpa varsa oradan, yoksa sıfırdan. Çıpadan doğmak, süreç öldüğünde zamanın
     * da geri sarmasını engeller — bütçenin sıfırlanmaması bunun ikinci yarısıdır.
     */
    val clock: TrustedClock = restored?.anchor?.toAnchor()?.let { anchor ->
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
     * Milisaniye → dakika → tek defter. Kanal bilgisi buradan geçer; `null` = kanal
     * bilinmiyen süre (feed'de gezinme).
     */
    private val meter = UsageMeter { minutes, channel ->
        engine().recordWatch(minutes, channel)
        android.util.Log.i(
            "EytbApp",
            "deftere +${minutes.value}dk kanal=${channel?.value ?: "-"}",
        )
    }

    /** Defter + kırpıntı + çıpa: geri yükleme ve 60 s'lik yazma. */
    private val persister = BudgetPersister(
        journal = journal,
        ledger = ledger,
        meter = meter,
        anchorOf = { clock.anchor() },
        cycleOf = { instant -> cycleOf(instant) },
    )

    /**
     * Süre muhasebesi: `elapsedRealtime()` — derin uykuda da ilerler. `:playback`'te,
     * çünkü orada Android'siz test edilebiliyor.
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

    private val mainHandler = Handler(Looper.getMainLooper())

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
     * **Kapılı** içerik kaynağı. Ham `NewPipeContentSource` uygulamaya verilmez:
     * tek yol kuralı (ADR-0001). Motor her kararda yeniden kurulur (sınıf KDoc'u).
     */
    val content: ContentSource =
        GatedContentSource(NewPipeContentSource(fetcher)) { engine() }

    init {
        // Geri yükleme: diske yazılmış dakikalar ve dakika kırpıntısı deftere geri oynatılır.
        restored?.let { persister.restore(it) }
        android.util.Log.i(
            "EytbApp",
            "geri yükleme: döngü=${restored?.cycleStartMs?.let { Instant.ofEpochMilli(it) } ?: "-"} " +
                "toplam=${restored?.totalMinutes ?: 0}dk " +
                "kanallar=${restored?.channelMinutes ?: emptyMap<String, Long>()} " +
                "kırpıntı=${restored?.carryMillis ?: emptyMap<String, Long>()} " +
                "çıpa=${restored?.anchor?.trustedMs?.let { Instant.ofEpochMilli(it) } ?: "-"} " +
                "boot=${restored?.anchor?.bootCount ?: -99}",
        )

        // Servisler `ContentSource`'u buradan okur. Aynı örnek olması şart.
        PlaybackRuntime.install(content)

        // Oynatma servisi **politika sorusu sormuyor** artık (muhasebe ve karar burada);
        // bu bağ yalnızca fail-closed koruma olarak duruyor: kurulmamışsa servis hiçbir
        // şey oynatmaz (`PlaybackService.resolveStreams`).
        PlaybackRuntime.installPolicy { engine() }

        // Oynatma kenarı: arka planda ses başladığında/bitince süpervizör uyanmalı —
        // yoksa uygulama arka plandayken çalan saat bütçeye hiç işlemezdi.
        PlaybackRuntime.addPlayingListener { supervisor.poke() }

        supervisor.start()
    }

    // --------------------------------------------------------------- yaşam döngüsü

    /**
     * `ProcessLifecycleOwner` kenarları. Önplan süre sayılması için, arka plan ise son
     * yazma için gerekli.
     */
    fun onForegroundChanged(isForeground: Boolean) {
        foreground = isForeground
        supervisor.onVisibilityChanged(isForeground)
        if (!isForeground) supervisor.flushNow(reason = "arka plan")
    }

    /** Süreç ölmeden önce son yazma — `Application`/etkinlik kenarında çağrılır. */
    fun flushBudget(reason: String = "kenar") {
        supervisor.flushNow(reason)
    }

    /** Bugünün kullanımı: toplam + **kanal başına kullanım**. Veli ekranı okur. */
    fun usageToday(): Usage = engine().usage()

    // ------------------------------------------------------------------- motor

    /** Ayarların **o anki** hâlinden taze motor. Ucuz; ağ yok. */
    fun engine(): PolicyEngine = PolicyEngine(
        allowList = AllowList(store.allowlistIds()),
        schedule = store.schedule(),
        budget = store.budget(),
        ledger = ledger,
        clock = clock,
    )

    /**
     * Bir güvenilir an hangi **bütçe penceresi** döngüsüne ait? — yazmanın tek çapa hesabı.
     *
     * Pencere yoksa `null`: o zaman yazacak satır da yok (T08 §2: boş bir satır uydurmak
     * "sıfır tüketim" gibi görünür ve bütçeyi affeder).
     */
    private fun cycleOf(instant: Instant): Instant? {
        val local = instant.atZone(clock.zone).toLocalDateTime()
        return store.schedule().currentCycleStart(local)?.atZone(clock.zone)?.toInstant()
    }

    /** Liste ekranının gerekçe gösterebilmesi için tek kanal kararı. */
    fun decisionFor(channel: ChannelId): PolicyDecision = engine().decideChannel(channel)

    // ------------------------------------------------------------------ kurulum

    /**
     * İlk çalıştırma: PIN kaydını yaz **ve** anlamlı varsayılanları kur.
     *
     * Varsayılanlar neden burada: `PolicyEngine` bütçe yapılandırılmamışsa ya da
     * **program penceresi** yoksa hiçbir şeye izin vermez (`NO_BUDGET_CONFIGURED` /
     * `NO_SCHEDULE_CONFIGURED`). Kurulumdan sonra ebeveyni ilk açtığında "hiçbir şey
     * oynamıyor" ile karşılaşmak, ayarı olmayan bir uygulama izlenimi verirdi. 120 dk ve
     * 07:00–22:00 ebeveyn modundan değiştirilebilir; gizli bir varsayılan değil, ekranda
     * yazıyor.
     */
    fun completeSetup(pin: String) {
        val chars = pin.toCharArray()
        try {
            store.savePin(PinHasher.create(chars))
        } finally {
            chars.fill('\u0000')
        }
        if (store.budget() == null) store.saveBudget(DEFAULT_BUDGET)
        if (store.window() == null) store.saveWindow(DEFAULT_WINDOW)
        bump()
    }

    // ------------------------------------------------------------ kanal allowlist

    fun allowlist(): List<ChannelId> =
        store.allowlistIds().sortedBy { store.channelName(it) ?: it.value }

    fun channelName(id: ChannelId): String? = store.channelName(id)

    /** `false` = kanal zaten listede (ad güncellenmiş olabilir). */
    fun addChannel(summary: ChannelSummary): Boolean {
        val added = store.addChannel(summary.channelId, summary.name)
        bump()
        return added
    }

    fun removeChannel(id: ChannelId) {
        store.removeChannel(id)
        bump()
        supervisor.poke()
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

    fun schedule(): Schedule = store.schedule()

    // ---------------------------------------------------------------------- görünüm

    /** Dinamik renk opt-in; varsayılan kapalı (sıcak Cream Paper paleti). */
    fun dynamicColor(): Boolean = store.dynamicColor()

    fun saveDynamicColor(enabled: Boolean) {
        store.saveDynamicColor(enabled)
        bump()
    }

    fun pinState(): PinState = store.pinState()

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
