package dev.eytb.debug

// DEBUG ONLY — not in release. Bu dosya `app/src/debug/` altında yaşadığı için release
// varyantında hiç derlenmez ve `:download` modülü release APK'sına hiç girmez
// (`app/build.gradle.kts`: `debugImplementation(project(":download"))`).

import android.content.Context
import android.os.SystemClock
import android.util.Log
import dev.eytb.EytbApplication
import dev.eytb.ParentSeed
import dev.eytb.download.AndroidDownloads
import dev.eytb.download.DownloadRuntime
import dev.eytb.download.DownloadState
import dev.eytb.download.HttpUrlRangeHttp
import dev.eytb.download.LocalLibrary
import dev.eytb.download.LocalPlaybackDecision
import dev.eytb.download.LocalPlaybackGate
import dev.eytb.download.TransformerTrackMuxer
import dev.eytb.policy.AllowList
import dev.eytb.policy.BudgetLedger
import dev.eytb.policy.PolicyEngine
import dev.eytb.policy.Profile
import dev.eytb.policy.ProfileId
import dev.eytb.policy.TrustedClock
import dev.eytb.policy.VideoId
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

/**
 * **GEÇİCİ — YALNIZCA DEBUG.** İndirme hattının cihazdaki kanıt noktası.
 *
 * Neden var: ticket 09'un kullanıcı arayüzü (indirme düğmesi, ilerleme ekranı) henüz
 * yazılı değil. Hat (Range indirici → Transformer mux → atomik commit → kapı) yazılı ve
 * test edildi; cihazda **gerçekten** çalıştığını göstermek için tek bir giriş noktası
 * gerekiyordu. Bu dosya o nokta; bir ürün yüzeyi değil.
 *
 * ## Tek `PolicyEngine`, tek defter
 *
 * Kapı ([LocalPlaybackGate]) motoru **her kararda** tedarikçiden okur: politika değişince
 * (kanal kaldırılınca) yeni bir motor kurulup buraya verilir ve iptal **anında** etkili olur.
 * `AppContainer.policyEngine`'in defteri `private` olduğu için bu probe kendi defterini
 * kuruyor: aynı probe içindeki bütün motorlar **aynı** `BudgetLedger`'ı paylaşır, yani
 * "motor yeniden kurulunca bütçe geri gelir" hatası burada yok. Üretimde defter
 * `AppContainer`'dan tek örnek olarak geçecek (ticket 08'in kuralı).
 */
internal object DownloadProbe {

    private const val TAG = "EytbProbe"

    /** Probe'un kendi defteri: motor yeniden kurulsa da tüketim korunur. */
    private val ledger = BudgetLedger()

    private val engine = AtomicReference<PolicyEngine>()

    private var installed = false

    lateinit var library: LocalLibrary
        private set

    lateinit var gate: LocalPlaybackGate
        private set

    /** Debug allowlist'i — `revoke()`/`allow()` arasında değişir. */
    private var allowList: AllowList = ParentSeed.allowList()

    @Synchronized
    fun wire(context: Context): DownloadRuntime.Deps {
        val app = context.applicationContext as EytbApplication
        if (!installed) {
            val root = AndroidDownloads.root(context)
            Log.i(TAG, "indirme kökü: $root")

            library = LocalLibrary(root)
            library.ensure()
            val swept = library.sweep()
            if (swept.isNotEmpty()) Log.i(TAG, "süpürülen artık dosya: ${swept.map { it.name }}")

            rebuildEngine()
            gate = LocalPlaybackGate(
                engine = { engine.get() },
                library = library,
                log = { Log.i(TAG, it) },
            )

            DownloadRuntime.install(
                DownloadRuntime.Deps(
                    content = app.container.content,
                    library = library,
                    gate = gate,
                    http = HttpUrlRangeHttp(),
                    muxer = TransformerTrackMuxer(context),
                    freeBytes = { AndroidDownloads.freeBytes(root) },
                ),
            )
            installed = true
        }
        return DownloadRuntime.depsOrNull()!!
    }

    /**
     * Kanalı **kanal allowlist**'ten çıkarır. Dosya silinmez — iptal bir yetki sorunudur,
     * silme bir yer politikası (ADR-0001). Aynı kapı örneği, bir sonraki kararda reddeder.
     */
    fun revoke() {
        allowList = AllowList.EMPTY
        rebuildEngine()
        Log.i(TAG, "kanal allowlist BOŞALTILDI (iptal)")
    }

    fun allow() {
        allowList = ParentSeed.allowList()
        rebuildEngine()
        Log.i(TAG, "kanal allowlist geri yüklendi")
    }

    private fun rebuildEngine() {
        engine.set(
            PolicyEngine(
                profile = Profile(
                    id = ProfileId.DEFAULT,
                    name = "Probe",
                    position = 0,
                    allowList = allowList,
                    budget = ParentSeed.budget(),
                    window = ParentSeed.window(),
                ),
                ledger = ledger,
                // `bootNow` verilmiyor: bu probe yalnızca debug. Üretimde (AppContainer)
                // `Settings.Global.BOOT_COUNT` geçiliyor; güvenilir saat aynı.
                clock = TrustedClock.fresh(
                    zone = java.time.ZoneId.systemDefault(),
                    wallNow = { Instant.now() },
                    elapsedNow = { Duration.ofMillis(SystemClock.elapsedRealtime()) },
                ),
            ),
        )
    }

    /** `adb logcat` için tek satırlık durum: kayıt, dosya, karar. */
    fun status(videoId: VideoId) {
        val record = library.get(videoId)
        Log.i(TAG, "durum: ${library.all().size} kayıt, ${library.usedBytes()} B disk")
        library.all().forEach { r ->
            Log.i(
                TAG,
                "  ${r.videoId.value} ${r.state} ${r.bytes}B ${r.muxPath} " +
                    "kanal=${r.channelId.value} dosya=${library.files(r).map { f -> "${f.name}:${f.length()}" }} " +
                    "conv=${r.conversion} hata=${r.error}",
            )
        }
        when (val decision = gate.decide(videoId)) {
            is LocalPlaybackDecision.Playable ->
                Log.i(TAG, "KAPI: oynatılabilir, kalan=${decision.remaining} dosyalar=${decision.files.map(File::getName)}")

            is LocalPlaybackDecision.Refused ->
                Log.i(TAG, "KAPI: REDDEDİLDİ reason=${decision.reason} kanal=${decision.channelId?.value}")

            is LocalPlaybackDecision.NotDownloaded ->
                Log.i(TAG, "KAPI: indirilmemiş")
        }
    }

    /** Ekranda/logda görünen durum metni. */
    fun describe(videoId: VideoId): String {
        val record = library.get(videoId) ?: return "indirme kaydı yok"
        val files = library.files(record).joinToString(", ") { "${it.name} ${it.length()}B" }
        val decision = gate.decide(videoId)
        return buildString {
            appendLine("video: ${record.videoId.value}")
            appendLine("durum: ${record.state} / ${record.muxPath}")
            appendLine("boyut: ${record.bytes} B")
            appendLine("kanal: ${record.channelId.value}")
            appendLine("dosyalar: $files")
            appendLine("dönüşüm: ${record.conversion}")
            appendLine("hata: ${record.error}")
            when (decision) {
                is LocalPlaybackDecision.Playable -> append("KAPI: OYNATILABİLİR · kalan ${decision.remaining}")
                is LocalPlaybackDecision.Refused -> append("KAPI: RED · ${decision.reason}")
                is LocalPlaybackDecision.NotDownloaded -> append("KAPI: yerel kopya yok")
            }
        }
    }

    /** `DownloadState` adlarını tek yerde tut: probe metinleri sabit kalabilsin. */
    fun stateName(state: DownloadState): String = state.name
}
