/*
 * eytb — GPL-3.0. Kapalı alan listesi, `docs/research/crash-reporting-privacy.md` §8.1.
 *
 * Kaynak: Flow (GPL-3.0), app/src/main/java/io/github/aedev/flow/utils/
 *         FlowCrashReportFormatter.kt (`FlowCrashReportSnapshot` alanlarının seçimi,
 *         `topStackFrames` fikri) ve FlowCrashHandler.kt:213-247 (`buildDeviceInfo`
 *         hangi cihaz alanlarının raporlandığı). Ayrıntı: docs/ATTRIBUTION.md.
 *
 * Kopyalanmayanlar (bilinçli): Flow'un serbest metin breadcrumb'ı (`recordPhase(phase, detail)`
 * bir `String` alıyor — bir çağıran video başlığı yazarsa hiçbir şey engellemez; §8.4 #4),
 * `Log.e` ile logcat'e tam mesaj yazımı (§8.2 "logcat tamponu"), ve GitHub issue URL'i
 * (`&logs=` çökme metnini bir URL'in içine koyar; §8.4 #7).
 */

package dev.eytb.crash

/** Rapordaki **kapalı** alan kümesi. Yeni alan eklemek bilinçli bir karardır, kaza değil. */
data class CrashReport(
    /** 8 hane hex: sha256(exceptionClass + ilk uygulama karesi). Kimlik **değil**, tekrar tespiti. */
    val crashId: String,
    /** Aynı parmak izi kaç kez görüldü (`×N` başlığının kaynağı). */
    val count: Int,
    val firstSeenMs: Long,
    val lastSeenMs: Long,
    val appVersionName: String,
    val appVersionCode: Long,
    /** `release` | `debug`. */
    val appBuildType: String,
    val sdkInt: Int,
    val androidRelease: String,
    val deviceModel: String,
    val deviceMaker: String,
    /** İlk desteklenen ABI — kodek hatalarını ayırt etmek için. */
    val deviceAbi: String,
    /** Çöken thread, 48 karakterde kesik. Thread adları sabittir (`eytb-io` gibi); yine de **redaktörden geçer** — ad `Thread.name`'den gelir, kapalı alan listesi içeriği kısıtlamaz. */
    val threadName: String,
    val exceptionClass: String,
    /**
     * **Redakte edilmiş** mesaj, 200 karakterde kesik — ya da extractor istisnasıysa
     * `<message withheld: extractor>`. Ham mesaj bu tipe hiç girmez: [CrashReportText] ve
     * [CrashStore] yalnız bu alanı görür.
     */
    val exceptionMessage: String?,
    /** Yalnız çöken thread, en fazla 40 kare + `… N more`. Satır numaraları korunur. */
    val stack: List<String>,
    /** En fazla 8 derinlik: {sınıf, redakte edilmiş mesaj}. */
    val causes: List<CauseLine>,
    val oom: Boolean,
    val heapUsedMb: Long,
    val heapMaxMb: Long,
    /**
     * Çökme anında oynatılan video bağlamı (2026-12-17, ürün sahibi: "hangi videonun nasıl
     * çöktüğü"). Serbest biçimli ama **kapalı** bir künye: `videoId`, `title`, `yol`, `kalite`.
     * Yalnız `:app` doldurur; başarılı izleme kaydı değildir, o an oynatılan videodur.
     */
    val playbackContext: String? = null,
) {
    data class CauseLine(val exceptionClass: String, val message: String?)

    companion object {
        /**
         * Sınırlar **modelde**: raporu üreten taraf ("keşke kırpsam") karar vermez, burada kırpılır.
         * Böylece `:app` yanlışlıkla 400 kare gönderemez ve dosya tavanı delinemez.
         */
        const val MAX_FRAMES = 40
        const val MAX_CAUSES = 8
        const val MAX_MESSAGE_CHARS = 200
        const val MAX_THREAD_CHARS = 48

        /**
         * Bir throwable'ı rapora çevirir. Redaksiyon **burada** uygulanır: dönen nesne
         * ham metin taşımaz, dolayısıyla yazıcı ve biçimlendirici sızdıramaz.
         */
        fun capture(
            throwable: Throwable,
            threadName: String,
            env: CrashEnvironment,
            nowMs: Long,
            playbackContext: String? = null,
        ): CrashReport {
            val exceptionClass = throwable.javaClass.name
            val message = CrashRedactor.message(exceptionClass, throwable.message)
            val frames = CrashRedactor.frames(throwable, MAX_FRAMES)
            val causes =
                generateSequence(throwable.cause) { it.cause }
                    .take(MAX_CAUSES)
                    .map { CrashReport.CauseLine(it.javaClass.name, CrashRedactor.message(it.javaClass.name, it.message)) }
                    .toList()
            return CrashReport(
                crashId = CrashFingerprint.of(exceptionClass, frames),
                count = 1,
                firstSeenMs = nowMs,
                lastSeenMs = nowMs,
                appVersionName = env.appVersionName,
                appVersionCode = env.appVersionCode,
                appBuildType = env.appBuildType,
                sdkInt = env.sdkInt,
                androidRelease = env.androidRelease,
                deviceModel = env.deviceModel,
                deviceMaker = env.deviceMaker,
                deviceAbi = env.deviceAbi,
                // Serbest metin: thread adı çağırandan gelir (`Thread.name`); kapalı alan
                // listesi adı kısıtlamaz, redaktör kısıtlar. Kesme **redaksiyondan sonra**.
                threadName = (CrashRedactor.redactText(threadName) ?: threadName).take(MAX_THREAD_CHARS),
                exceptionClass = exceptionClass,
                exceptionMessage = message,
                stack = frames,
                causes = causes,
                oom = generateSequence(throwable) { it.cause }.take(MAX_CAUSES + 1).any { it is OutOfMemoryError },
                heapUsedMb = env.heapUsedMb,
                heapMaxMb = env.heapMaxMb,
                playbackContext =
                    playbackContext?.replace('\n', ' ')?.replace('\r', ' ')?.trim()?.take(240)?.takeIf { it.isNotEmpty() },
            )
        }

        /** `×N` sayacını artırır; gövdeye dokunmaz (dedupe'un kalbi). */
        fun CrashReport.seenAgain(atMs: Long): CrashReport =
            copy(count = count + 1, lastSeenMs = atMs, firstSeenMs = if (firstSeenMs <= 0L) atMs else firstSeenMs)
    }
}

/**
 * Cihaz/sürüm künyesi — **kullanıcıya ait hiçbir alan yok**.
 *
 * `:app` bu nesneyi `Build.*` ve `BuildConfig.*`'ten doldurur. `installId`, `sessionId`,
 * cihaz kimliği, reklam kimliği, hesap: alan **yok**, dolayısıyla yanlışlıkla dolduramazsın.
 */
data class CrashEnvironment(
    val appVersionName: String,
    val appVersionCode: Long,
    val appBuildType: String,
    val sdkInt: Int,
    val androidRelease: String,
    val deviceModel: String,
    val deviceMaker: String,
    val deviceAbi: String,
    val heapUsedMb: Long,
    val heapMaxMb: Long,
)
