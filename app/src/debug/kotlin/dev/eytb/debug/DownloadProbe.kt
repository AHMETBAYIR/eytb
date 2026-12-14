package dev.eytb.debug

// DEBUG ONLY — not in release. Bu dosya `app/src/debug/` altında yaşadığı için release
// varyantında hiç derlenmez ve `:download` modülü release APK'sına hiç girmez
// (`app/build.gradle.kts`: `debugImplementation(project(":download"))`).

import android.content.Context
import android.util.Log
import dev.eytb.EytbApplication
import java.io.File
import dev.eytb.download.DownloadRuntime
import dev.eytb.download.DownloadState
import dev.eytb.download.LocalLibrary
import dev.eytb.download.LocalPlaybackDecision
import dev.eytb.download.LocalPlaybackGate
import dev.eytb.policy.VideoId

/**
 * **GEÇİCİ — YALNIZCA DEBUG.** İndirme hattının cihazdaki kanıt noktası.
 *
 * Neden var: ticket 09'un kullanıcı arayüzü (indirme düğmesi, ilerleme ekranı) henüz
 * yazılı değil. Hat (Range/segment indirici → iz başına atomik commit → kapı) yazılı ve
 * test edildi; cihazda **gerçekten** çalıştığını göstermek için tek bir giriş noktası
 * gerekiyordu. Bu dosya o nokta; bir ürün yüzeyi değil.
 *
 * ## Üretimin kendisi: aynı kütüphane, aynı kapı (ticket 43)
 *
 * Ekran artık **kendi** defterini/kütüphanesini kurmuyor: `AppContainer.downloadLibrary()`
 * ve `AppContainer.localGate()` kullanılıyor. Sebep ölçüldü: probe kendi kökünü ve kendi
 * (yalnızca tohum kanalı içeren) allowlist'ini kullandığı için gerçek bir indirmeyi
 * "izin geri alındı" diye reddediyordu — yani ekranda görülen yeşil çizgi ürünün değil,
 * probe'un kendi politika kopyasının kanıtıydı. Aynı kütüphane ve aynı motorla probe'un
 * söylediği şey ürünün söylediği şey oluyor (ADR-0001: tek karar noktası).
 *
 * `revoke()`/`allow()` artık **kopya** politika kuramaz; iptal kanıtı üretim köprüsünden
 * geçer (`--es op unallow` / `--es op allow`).
 */
internal object DownloadProbe {

    private const val TAG = "EytbProbe"

    private var installed = false

    lateinit var library: LocalLibrary
        private set

    lateinit var gate: LocalPlaybackGate
        private set

    @Synchronized
    fun wire(context: Context): DownloadRuntime.Deps {
        val app = context.applicationContext as EytbApplication
        if (!installed) {
            // Üretimin kendisi: aktif profilin kökü (`AndroidDownloads.profileRoot`) ve
            // `AppContainer`'ın kurduğu `DownloadRuntime` bağları. Probe hiçbir şey kurmuyor.
            val container = app.container ?: error("açılış geri yüklemesi bitmedi (DownloadProbe)")
            library = container.downloadLibrary()
            gate = container.localGate()
            Log.i(TAG, "indirme kökü (üretim): ${library.root}")
            installed = true
        }
        return DownloadRuntime.depsOrNull()
            ?: error("DownloadRuntime kurulmadı — AppContainer.installDownloads çalışmadı")
    }

    /**
     * Kanalı **kanal allowlist**'ten çıkarmanın iptal kanıtı artık üretim köprüsünden
     * geçiyor. Burada yalnız hatırlatma var: probe kendi politika kopyasını kurmuyor
     * (yukarıdaki "tek karar noktası" notu), yoksa "iptal" iki farklı yerde farklı
     * cevap verirdi.
     */
    fun revoke() {
        Log.i(TAG, "iptal kanıtı üretim köprüsünden: --es op unallow")
    }

    fun allow() {
        Log.i(TAG, "izin kanıtı üretim köprüsünden: --es op allow")
    }

    /** `adb logcat` için tek satırlık durum: kayıt, dosya, karar. */
    fun status(videoId: VideoId) {
        val record = library.get(videoId)
        Log.i(TAG, "durum: ${library.all().size} kayıt, ${library.usedBytes()} B disk")
        library.all().forEach { r ->
            Log.i(
                TAG,
                "  ${r.videoId.value} ${r.state} ${r.bytes}B izler=" +
                    r.tracks.joinToString(",") { "${it.role}/${it.container}/${it.bytes}B" } +
                    " kanal=${r.channelId.value} dosya=${library.files(r).map { f -> "${f.name}:${f.length()}" }} " +
                    "seçenek=${r.optionId} hata=${r.error}",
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
            appendLine("durum: ${record.state} / ${if (record.needsMerge) "demet(${record.tracks.size})" else "tek iz"}")
            appendLine("boyut: ${record.bytes} B")
            appendLine("kanal: ${record.channelId.value}")
            appendLine("dosyalar: $files")
            appendLine("izler: ${record.tracks.joinToString(", ") { "${it.role.name.lowercase()}/${it.container.suffix} ${it.bytes}B" }}")
            appendLine("birlesme: ${if (record.needsMerge) "MergingMediaSource" else "tek dosya"}")
            appendLine("seçenek: ${record.optionId}")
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
