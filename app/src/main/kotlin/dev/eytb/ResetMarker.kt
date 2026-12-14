package dev.eytb

import android.content.Context
import android.util.Log
import java.io.File
import java.time.Instant

/**
 * Sıfırlamanın geriye bıraktığı **tek iz** (ticket 45).
 *
 * Denetim kaydı (`eytb_audit.db`) de silindiği için "sıfırlandı" olayı oraya yazılamaz —
 * silinen bir depoya yazmak, silme işini boşa çıkarırdı. Bu yüzden yalnızca bir **işaret**
 * bırakılır ve bir sonraki açılışta tek satır log düşülür, işaret silinir.
 *
 * Dosya `filesDir` kökünde: indirme köklerinin (`downloads/`) dışında, yani sıfırlamanın
 * sildiği ağaç onu yutamaz. İçinde yalnız bir zaman damgası var; kullanıcıya ait hiçbir şey.
 */
internal object ResetMarker {

    private const val TAG = "EytbApp"

    private fun file(context: Context): File = File(context.filesDir, ResetPlan.MARKER_FILE)

    fun write(context: Context, at: Instant): Boolean =
        runCatching {
            context.filesDir.mkdirs()
            file(context).writeText(at.toEpochMilli().toString())
            true
        }.getOrDefault(false)

    /** Okur **ve** siler: aynı satır ikinci açılışta tekrar düşmesin. */
    fun consume(context: Context): Instant? {
        val marker = file(context)
        if (!marker.exists()) return null
        val millis = runCatching { marker.readText().trim().toLong() }.getOrNull()
        runCatching { marker.delete() }
        return millis?.let { runCatching { Instant.ofEpochMilli(it) }.getOrNull() }
    }

    /** Açılışta bir kez: sıfırlama olduysa log'a `veri sıfırlandı`. */
    fun logIfReset(context: Context) {
        consume(context)?.let { at -> Log.i(TAG, ResetPlan.LOG_LINE + " ($at)") }
    }
}
