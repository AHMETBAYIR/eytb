/*
 * eytb — GPL-3.0. `ApplicationExitInfo` okuması (ticket 75), kaynak:
 * docs/research/crash-reporting-privacy.md §8.3.
 *
 * Bu dosya **platformu** okuyor, karar vermiyor: seçim (7 gün / 5 kayıt / damga),
 * redaksiyon ve alan eşlemesi `:crash` içinde (`ExitInfoImporter`) ve emülatörsüz test
 * ediliyor. Burada yalnız `ActivityManager` → [ExitInfoRecord] çevirisi var.
 *
 * **Ağ yok.** `getHistoricalProcessExitReasons()` izin istemez ve yereldir; hiçbir bayt
 * cihazdan çıkmaz (§8.5).
 */

package dev.eytb

import android.annotation.TargetApi
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import dev.eytb.crash.ExitInfoImporter
import dev.eytb.crash.ExitInfoPath
import dev.eytb.crash.ExitInfoRecord
import java.io.File

internal object ExitInfoReader {
    /** İçe aktarma damgası — `crash/` dizininin **dışında**: "Sil" bunu silmiyor. */
    const val MARKER = "crash-exit-imported.txt"

    /**
     * API 30+ ise okur, altında **boş** döner ve platforma hiç dokunmaz (fail-closed).
     * Tek "sürüm kapısı" [ExitInfoPath]: başka yerde `SDK_INT >= 30` kontrolü yok.
     */
    fun read(context: Context): List<ExitInfoRecord> =
        ExitInfoPath.read(android.os.Build.VERSION.SDK_INT) { readPlatform(context) }

    /**
     * Açılışta **bir kez**, `eytb-startup` thread'inde. Dönüş değeri loglanacak tek satır:
     * cihaz kanıtı sayı ister ("kaç okundu, kaç yazıldı").
     */
    fun importOnStartup(context: Context): String {
        val app = context.applicationContext
        val records =
            runCatching { read(app) }.getOrElse { error ->
                return "exit info: okunamadı (${error.javaClass.simpleName})"
            }
        val outcome =
            runCatching {
                ExitInfoImporter(
                    store = CrashRecorder.store(app),
                    marker = File(app.filesDir, MARKER),
                ).import(records, CrashRecorder.environment(app))
            }.getOrElse { error -> return "exit info: yazılamadı (${error.javaClass.simpleName})" }
        return "exit info: ${records.size} okundu, ${outcome.imported} yazıldı, " +
            "${outcome.skipped} atlandı, ${outcome.files} dosya"
    }

    @TargetApi(30)
    private fun readPlatform(context: Context): List<ExitInfoRecord> {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return emptyList()
        // Paket filtresi **platformda**: başka uygulamanın kaydı bize hiç gelmiyor.
        val reasons =
            manager.getHistoricalProcessExitReasons(context.packageName, 0, ExitInfoImporter.MAX_RECORDS)
                ?: return emptyList()
        return reasons
            .filter { it.processName == null || it.processName == context.packageName }
            .map { info ->
                ExitInfoRecord(
                    timestampMs = info.timestamp,
                    reason = reasonName(info.reason),
                    description = info.description,
                    importance = info.importance,
                    status = info.status,
                    trace = traceOf(info),
                )
            }
    }

    /** Trace **ham** okunur, 16 KB'de durur; redaksiyon `:crash` içinde, tek geçişte. */
    @TargetApi(30)
    private fun traceOf(info: ApplicationExitInfo): String? =
        runCatching {
            info.traceInputStream?.use { input ->
                val buffer = ByteArray(ExitInfoImporter.MAX_TRACE_BYTES)
                var read = 0
                while (read < buffer.size) {
                    val n = input.read(buffer, read, buffer.size - read)
                    if (n <= 0) break
                    read += n
                }
                if (read <= 0) null else String(buffer, 0, read, Charsets.UTF_8)
            }
        }.getOrNull()

    /**
     * Sebep kodu → **kapalı** ad. Sayılar değil platform sabitleri eşleşiyor, yani
     * `REASON_*` değerleri kodda hiç yazılmıyor; bilinmeyen kod `OTHER` olur.
     */
    @TargetApi(30)
    private fun reasonName(reason: Int): String =
        when (reason) {
            ApplicationExitInfo.REASON_ANR -> "ANR"
            ApplicationExitInfo.REASON_CRASH -> "CRASH"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
            ApplicationExitInfo.REASON_LOW_MEMORY -> ExitInfoImporter.REASON_LOW_MEMORY
            ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
            ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
            ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
            ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
            ApplicationExitInfo.REASON_OTHER -> "OTHER"
            else -> "OTHER"
        }
}
