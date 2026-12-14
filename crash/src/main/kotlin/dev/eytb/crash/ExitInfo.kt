/*
 * eytb — GPL-3.0. `ApplicationExitInfo` köprüsü (ticket 75), kaynak:
 * docs/research/crash-reporting-privacy.md §8.3 (`getHistoricalProcessExitReasons()`).
 *
 * Neden gerekli: kendi `UncaughtExceptionHandler`'ımız **native çökmeyi, ANR'yi ve OOM'u
 * göremez** — süreç öldürülür, handler sırası gelmez. `ApplicationExitInfo` bunları **izin
 * istemeden** okur (API 30+). Yani §8.3'ün "yalnız `ApplicationExitInfo` sebep kodları
 * kalır (trace yok, mesaj yok)" satırı burada değil, [ExitInfoImporter] seçiminde yaşıyor.
 *
 * **Android tipi yok**: `ApplicationExitInfo`, `ActivityManager`, `Build` bu modülde
 * geçmez. `:app` ([dev.eytb.ExitInfoReader]) platformdan düz değerleri [ExitInfoRecord]'a
 * çevirir; seçim, redaksiyon ve alan eşlemesi burada, emülatörsüz test edilir.
 */

package dev.eytb.crash

import java.io.File

/**
 * Platformdan gelen **tek** çıkış kaydı — düz değerler, ham alanlar.
 *
 * `trace` **hamdır** ve bu tipten başka hiçbir yere ham gitmez: [ExitInfoImporter.toReport]
 * onu `CrashRedactor`'dan geçirip [CrashReport.stack]'e koyar (spec §8.4 #5 "ApplicationExitInfo
 * trace'i de aynı redaktörden ve 16 KB kesme sınırından geçer").
 */
data class ExitInfoRecord(
    /** `ApplicationExitInfo.getTimestamp()` — kaydın **gerçekleştiği** an. */
    val timestampMs: Long,
    /** Sebep adı: `ANR`, `CRASH`, `CRASH_NATIVE`, `LOW_MEMORY`, `SIGNALED`, `OTHER`… */
    val reason: String,
    /** Platformun serbest metni (ör. "Input dispatching timed out") — ham. */
    val description: String?,
    val importance: Int,
    val status: Int,
    /** Ham trace metni, en çok [ExitInfoImporter.MAX_TRACE_BYTES] okunmuş hâli. */
    val trace: String?,
)

/**
 * **Kapı** (spec §8.3 fail-closed): API < 30'da yol *yoktur*, "boş liste" bile uydurulmaz —
 * okuyucu **hiç çağrılmaz**. Test: `<30 api'de yol kapali`.
 *
 * Neden okuyucu da çağrılmıyor: var olmayan bir kaynaktan "0 kayıt" raporlamak, veliye
 * "hiç çökme yok" demek olurdu; doğru cevap "bu sürümde bu yol yok". Kapı bu yüzden
 * `if`in **içini** değil, çağrının **kendisini** sarmalıyor.
 */
object ExitInfoPath {
    const val MIN_SDK = 30

    inline fun <T> read(
        sdkInt: Int,
        reader: () -> List<T>,
    ): List<T> = if (sdkInt < MIN_SDK) emptyList() else reader()
}

/**
 * Çıkış kayıtlarını **aynı kapalı alan listesine** (ticket 73'ün [CrashReport]'u) yazar.
 *
 * Kurallar:
 * - Pencere [WINDOW_DAYS] gün, tavan [MAX_RECORDS] kayıt; **daha eskisi okunmaz**.
 * - Bir kez içe aktarılan kayıt **yeniden sayılmaz**: damga dosyası ([marker]) son
 *   aktarılan zamanı tutar. Bu, veli "Sil"e bastıktan sonra eski `ApplicationExitInfo`
 *   kayıtlarının **dirilmemesinin** de tek yoludur — damga `crash/` dizininin *dışında*
 *   durur, [CrashStore.clear] onu silmez.
 * - Alanlar: `exceptionClass` = `ProcessExit:<SEBEP>` (gerçek bir Java istisnası **değildir**,
 *   adı bunu söyler), `threadName` = `process` (çıkışta thread yok), mesaj = kapalı teknik
 *   künye + platform açıklaması (redakte), `stack` = redakte edilmiş trace, `oom` = yalnız
 *   `LOW_MEMORY`. Yeni alan **eklenmez**: [CrashReport] neyse o.
 */
class ExitInfoImporter(
    private val store: CrashStore,
    private val marker: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    data class Outcome(
        /** Diske işlenen kayıt sayısı. */
        val imported: Int,
        /** Seçim kurallarına takılmayan (pencere/tavan/damga) kayıt sayısı. */
        val skipped: Int,
        /** İşlem sonunda `crash/` dizinindeki dosya sayısı. */
        val files: Int,
        val lastImportedMs: Long,
    )

    private data class Selected(
        val record: ExitInfoRecord,
        val timestampMs: Long,
    )

    /** Diske işler; hiçbir istisna fırlatmaz (handler ve açılış yolu bunu bekliyor). */
    fun import(
        records: List<ExitInfoRecord>,
        env: CrashEnvironment,
    ): Outcome =
        runCatching { importUnguarded(records, env) }
            .getOrElse { Outcome(0, records.size, runCatching { store.files().size }.getOrDefault(0), 0L) }

    private fun importUnguarded(
        records: List<ExitInfoRecord>,
        env: CrashEnvironment,
    ): Outcome {
        val now = clock()
        val since = readMarker()
        val oldest = now - WINDOW_DAYS * DAY_MS

        val selected =
            records
                .asSequence()
                .filter { it.timestampMs in (oldest..now) }
                .sortedByDescending { it.timestampMs }
                .take(MAX_RECORDS)
                .filter { it.timestampMs > since }
                .map { it.timestampMs }
                .toList()

        val byStamp = records.associateBy { it.timestampMs }
        var written = 0
        var newest = since
        for (stamp in selected) {
            val record = byStamp[stamp] ?: continue
            val outcome = store.write(toReport(record, env))
            written++
            if (stamp > newest) newest = stamp
            if (outcome.bytes <= 0L) break
        }
        if (newest > since) writeMarker(newest)

        return Outcome(
            imported = written,
            skipped = records.size - written,
            files = store.files().size,
            lastImportedMs = newest,
        )
    }

    private fun readMarker(): Long =
        runCatching { marker.readText().trim().toLong() }.getOrDefault(0L)

    private fun writeMarker(ms: Long) {
        runCatching {
            marker.parentFile?.mkdirs()
            marker.writeText(ms.toString())
        }
    }

    companion object {
        /** §8.3: "son 7 gün". */
        const val WINDOW_DAYS = 7

        /** §8.3: "en çok 5 kayıt". */
        const val MAX_RECORDS = 5

        /** §8.4 #5: trace **16 KB** kesme sınırından geçer (ANR dökümü megabaytlar olabilir). */
        const val MAX_TRACE_BYTES = 16 * 1024

        /** Çıkış kaydının sınıf adı — Java istisnası **değil**, adı bunu söylüyor. */
        const val EXCEPTION_PREFIX = "ProcessExit:"

        /** Çıkışta thread yok; alan kapalı kalsın diye sabit bir ad. */
        const val THREAD_NAME = "process"

        const val REASON_LOW_MEMORY = "LOW_MEMORY"

        private const val DAY_MS = 24L * 60 * 60 * 1000

        /**
         * Bir kaydı [CrashReport]'a çevirir. Redaksiyon **burada**: dönen nesne ham metin
         * taşımaz, dolayısıyla yazıcı ve dışa aktarma sızdıramaz (§8.4 #1–#5).
         */
        fun toReport(
            record: ExitInfoRecord,
            env: CrashEnvironment,
        ): CrashReport {
            val exceptionClass = EXCEPTION_PREFIX + record.reason
            val stack = traceLines(record.trace)
            // Kapalı teknik künye — `PlayerFailure.detail` ile aynı üslup ("errorCode=NAME(int)").
            // Platform açıklaması (`description`) buraya girer ve **tek** geçişte redakte edilir.
            val raw =
                buildString {
                    append("reason=").append(record.reason)
                    append(" importance=").append(record.importance)
                    append(" status=").append(record.status)
                    record.description?.takeIf { it.isNotBlank() }?.let { append(' ').append(it) }
                }
            return CrashReport(
                crashId = CrashFingerprint.of(exceptionClass, stack),
                count = 1,
                firstSeenMs = record.timestampMs,
                lastSeenMs = record.timestampMs,
                appVersionName = env.appVersionName,
                appVersionCode = env.appVersionCode,
                appBuildType = env.appBuildType,
                sdkInt = env.sdkInt,
                androidRelease = env.androidRelease,
                deviceModel = env.deviceModel,
                deviceMaker = env.deviceMaker,
                deviceAbi = env.deviceAbi,
                threadName = THREAD_NAME,
                exceptionClass = exceptionClass,
                exceptionMessage = CrashRedactor.message(exceptionClass, raw),
                stack = stack,
                causes = emptyList(),
                oom = record.reason == REASON_LOW_MEMORY,
                heapUsedMb = env.heapUsedMb,
                heapMaxMb = env.heapMaxMb,
            )
        }

        /**
         * Trace → redakte edilmiş kare listesi.
         *
         * İki tavan birden: bayt ([MAX_TRACE_BYTES], satır sınırında kesilir — UTF-8 ortadan
         * bölünmez) ve kare ([CrashReport.MAX_FRAMES], yani `stack` alanının sözleşmesi).
         * Sıra **önemli**: kesme ham metinde, redaksiyon sonra — böylece kesme yüzünden
         * yarım kalan bir URL maskeden kaçamaz.
         */
        fun traceLines(raw: String?): List<String> {
            if (raw.isNullOrBlank()) return emptyList()
            val truncated = truncateUtf8(raw, MAX_TRACE_BYTES)
            val lines = truncated.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            val kept = lines.take(CrashReport.MAX_FRAMES)
            val redacted = CrashRedactor.redactLines(kept)
            return if (lines.size > kept.size) redacted + "… ${lines.size - kept.size} more" else redacted
        }

        /** Bayt tavanı, satır sınırında: çok baytlı karakteri ortadan kesmez. */
        private fun truncateUtf8(
            text: String,
            limitBytes: Int,
        ): String {
            if (text.toByteArray(Charsets.UTF_8).size <= limitBytes) return text
            val builder = StringBuilder()
            var bytes = 0
            for (line in text.lineSequence()) {
                val cost = line.toByteArray(Charsets.UTF_8).size + 1
                if (bytes + cost > limitBytes) break
                builder.append(line).append('\n')
                bytes += cost
            }
            return builder.toString()
        }
    }
}
