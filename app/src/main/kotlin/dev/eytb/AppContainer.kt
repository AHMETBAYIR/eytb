package dev.eytb

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dev.eytb.auth.PinHasher
import dev.eytb.data.NewPipeContentSource
import dev.eytb.gate.ChannelSummary
import dev.eytb.gate.ContentSource
import dev.eytb.gate.GatedContentSource
import dev.eytb.playback.PlaybackRuntime
import dev.eytb.policy.AllowList
import dev.eytb.policy.BudgetLedger
import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import dev.eytb.policy.PolicyDecision
import dev.eytb.policy.PolicyEngine
import dev.eytb.policy.Schedule
import dev.eytb.policy.TrustedClock
import dev.eytb.policy.Window
import java.time.Duration
import java.time.Instant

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

    /** Bütçe defteri: tek örnek, her motor onu paylaşır. */
    private val ledger = BudgetLedger()

    /**
     * **Güvenilir saat** — tek örnek. İki örnek iki ayrı zaman çizgisi demek olurdu ve
     * saat ileri sarma hilesi tam bu yüzden geri gelirdi. `System.nanoTime()` **değil**:
     * derin uykuda ilerlemez (bkz. `:policy/TrustedClock`).
     */
    val clock: TrustedClock = TrustedClock.fresh(
        zone = java.time.ZoneId.systemDefault(),
        wallNow = { Instant.now() },
        elapsedNow = { Duration.ofMillis(SystemClock.elapsedRealtime()) },
        bootNow = {
            runCatching {
                Settings.Global.getInt(
                    context.contentResolver,
                    Settings.Global.BOOT_COUNT,
                )
            }.getOrDefault(-1)
        },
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
        // Servisler `ContentSource`'u buradan okur. Aynı örnek olması şart.
        PlaybackRuntime.install(content)

        // Oynatma servisi bütçe muhasebesini ve **oynatma sürerken** verilen kararı bu
        // tedarikçi üzerinden yapar. Tek örnek değil tedarikçi: `engine()` her çağrıda
        // o anki allowlist/bütçe/pencereyi okur, yoksa ebeveynin kaldırdığı kanal
        // oynatma sürerken görülmezdi (bkz. sınıf KDoc'u, 2. tuzak).
        PlaybackRuntime.installPolicy { engine() }
    }

    // ------------------------------------------------------------------- motor

    /** Ayarların **o anki** hâlinden taze motor. Ucuz; ağ yok. */
    fun engine(): PolicyEngine = PolicyEngine(
        allowList = AllowList(store.allowlistIds()),
        schedule = store.schedule(),
        budget = store.budget(),
        ledger = ledger,
        clock = clock,
    )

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
    }

    // -------------------------------------------------------- bütçe ve pencere

    fun budget(): Minutes? = store.budget()

    fun saveBudget(minutes: Minutes) {
        store.saveBudget(minutes)
        bump()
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
        return true
    }

    fun schedule(): Schedule = store.schedule()

    fun pinState(): PinState = store.pinState()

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
