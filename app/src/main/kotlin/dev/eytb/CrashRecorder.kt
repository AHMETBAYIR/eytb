/*
 * eytb — GPL-3.0. Çökme kaydının **Android uyarlaması** (ticket 73 · 74).
 *
 * Kaynak: Flow (GPL-3.0), app/src/main/java/io/github/aedev/flow/utils/FlowCrashHandler.kt —
 * `install()` deseni (varsayılan handler'ı sakla, sonunda ona devret), `uncaughtException`
 * içindeki `try { … } catch { … } finally { defaultHandler?.uncaughtException(...) }` sırası
 * (:128-158) ve `buildDeviceInfo`'nun `Build.*` alan seçimi (:213-231). Ayrıntı:
 * docs/ATTRIBUTION.md.
 *
 * Kopyalanmayanlar: SharedPreferences'a ikinci bir kopya (`commit()` ile "last_crash") —
 * dosya zaten senkron yazılıyor, ikinci kopya ikinci bir sızıntı yüzeyi olurdu;
 * `FlowCrashHandler.getCrashLogs/clearCrashLogs` (veli ekranı ticket 76'da kendi yüzeyini
 * açacak); ve **logcat'e tam mesaj** yazımı (`Log.e(TAG, "Exception: …: ${message}")`) —
 * §8.2 logcat tamponunu açıkça yasaklıyor.
 *
 * Bu sınıf **yalnızca künyeyi toplar**: `Build.*` + `BuildConfig.*`. Ondan sonra her şey
 * `:crash` içinde, Android'siz olarak ve emülatörsüz test edilmiş kodda olur.
 */

package dev.eytb

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.util.Log
import dev.eytb.crash.CrashEnvironment
import dev.eytb.crash.CrashReport
import dev.eytb.crash.CrashStore
import java.io.File

/**
 * Yakalanmamış istisnaları **yerel** dosyaya yazar. Ağ yok, yükleme yok: `:crash` modülünde
 * `INTERNET` izni, OkHttp, WorkManager ve coroutine dispatcher bulunmuyor (§8.5).
 */
object CrashRecorder {
    private const val TAG = "eytb-crash"
    private const val DIR = "crash"

    @Volatile
    private var store: CrashStore? = null

    @Volatile
    private var installed = false

    /** Veli ekranı ve debug köprüsü aynı yazıcıyı görsün: tek dizin, tek tavan. */
    fun store(context: Context): CrashStore =
        store ?: synchronized(this) {
            store ?: CrashStore(File(context.applicationContext.filesDir, DIR)).also { store = it }
        }

    fun install(context: Context) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler(Handler(context.applicationContext, previous))
            installed = true
        }
    }

    /**
     * Handler içindeki **her** istisna yutulur: handler fırlatırsa sonsuz döngü olur (§8.5).
     * `finally` her hâlükârda varsayılan handler'a devreder — sistemin "uygulama durdu"
     * davranışı değişmez, biz yalnız yanına bir dosya bırakırız.
     */
    private class Handler(
        private val context: Context,
        private val previous: Thread.UncaughtExceptionHandler?,
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(
            thread: Thread,
            throwable: Throwable,
        ) {
            try {
                val report =
                    CrashReport.capture(
                        throwable,
                        thread.name,
                        environment(context),
                        System.currentTimeMillis(),
                        playbackContext = playbackContext(),
                    )
                val result = CrashRecorder.store(context).write(report)
                // Log'a yalnız **sayı**: parmak izi, sayaç, bayt. Mesaj yok, yığın yok.
                Log.i(TAG, "çökme yazıldı: id=${result.crashId} ×${result.count} ${result.bytes}B ${result.outcome}")
            } catch (t: Throwable) {
                Log.w(TAG, "çökme yazılamadı: ${t.javaClass.simpleName}")
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    /**
     * Kapalı künye: `PackageManager` + `Build` dışında hiçbir kaynak okunmaz.
     *
     * `BuildConfig` bu sınıfta **kullanılmıyor**: sürüm adı/kodu zaten `PackageManager`'da —
     * yani kullanıcının gördüğü değerin ta kendisi (BuildConfig yalnız ADR-0041 sayaç uç noktası
     * için üretiliyor).
     * `buildType` ise `debuggable` bayrağından okunur: iki varyantımız var, ikisi de doğru çıkar.
     */
    /**
     * Çökme anında oynatılan video (2026-12-17): rapor "hangi videonun nasıl çöktüğünü"
     * göstersin. Yalnız **etkin oturum** varken dolar (`preparedQuality != null` ve
     * `nowPlaying` aynı video); oynatma yoksa `null`. Adres/imza taşımaz.
     */
    private fun playbackContext(): String? =
        runCatching {
            val quality = dev.eytb.playback.PlaybackRuntime.preparedQuality ?: return null
            val playing =
                dev.eytb.playback.PlaybackRuntime.nowPlaying
                    ?.takeIf { it.videoId == quality.videoId } ?: return null
            buildString {
                append("video=").append(playing.videoId)
                append(" · title=\"").append(playing.title.replace('"', ' ').take(140)).append('"')
                quality.sourcePath?.let { append(" · yol=").append(it.name) }
                quality.selectedOption?.let { append(" · kalite=").append(it) }
                if (playing.isLive) append(" · canlı")
            }
        }.getOrNull()

    internal fun environment(context: Context): CrashEnvironment {
        val runtime = Runtime.getRuntime()
        val info =
            runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        val versionCode =
            info?.let { pkg ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkg.longVersionCode else @Suppress("DEPRECATION") pkg.versionCode.toLong()
            } ?: 0L
        val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return CrashEnvironment(
            appVersionName = info?.versionName ?: "?",
            appVersionCode = versionCode,
            appBuildType = if (debuggable) "debug" else "release",
            sdkInt = Build.VERSION.SDK_INT,
            androidRelease = Build.VERSION.RELEASE ?: "?",
            deviceModel = Build.MODEL ?: "?",
            deviceMaker = Build.MANUFACTURER ?: "?",
            deviceAbi = Build.SUPPORTED_ABIS?.firstOrNull() ?: "?",
            heapUsedMb = (runtime.totalMemory() - runtime.freeMemory()) / 1024 / 1024,
            heapMaxMb = runtime.maxMemory() / 1024 / 1024,
        )
    }
}
