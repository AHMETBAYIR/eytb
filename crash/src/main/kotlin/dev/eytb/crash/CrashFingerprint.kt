/*
 * eytb — GPL-3.0. Parmak izi: docs/research/crash-reporting-privacy.md §8.1 (`crashId`).
 */

package dev.eytb.crash

import java.security.MessageDigest

/**
 * `sha256(exceptionClass + ilk uygulama karesi)` ilk 8 hex hanesi.
 *
 * Neden bu ve neden kimlik değil:
 * - Aynı çökme iki farklı cihazda **aynı** değeri üretir → "bu sürümde herkes çöküyor"
 *   bilgisi kimseyi işaretlemeden gelir (§8.1).
 * - Cihaza bağlı hiçbir girdi yok (model, hesap, kurulum). Yalnız sınıf adı + kare.
 * - Tekrar tespiti için yeterli: dedupe ve `×N` sayacı buna dayanır.
 */
object CrashFingerprint {
    private const val HEX_CHARS = 8

    fun of(
        exceptionClass: String,
        frames: List<String>,
    ): String {
        val appFrame = frames.firstOrNull(::isAppFrame) ?: frames.firstOrNull().orEmpty()
        val material = exceptionClass + "|" + normalize(appFrame)
        val digest =
            MessageDigest
                .getInstance("SHA-256")
                .digest(material.toByteArray(Charsets.UTF_8))
        val hex = StringBuilder(HEX_CHARS)
        for (i in 0 until (HEX_CHARS + 1) / 2) {
            val b = digest[i].toInt() and 0xff
            if (hex.length < HEX_CHARS) hex.append("0123456789abcdef"[b shr 4])
            if (hex.length < HEX_CHARS) hex.append("0123456789abcdef"[b and 0x0f])
        }
        return hex.toString()
    }

    /** Uygulama karesi: `at dev.eytb.…`. Redakte edilmiş metin üzerinde çalışır. */
    private fun isAppFrame(frame: String): Boolean =
        frame.contains(" dev.eytb.") || frame.startsWith("at dev.eytb.")

    /**
     * Kareden **satır/kolon numarasını** atar: `(Foo.kt:123)` → `(Foo.kt)`.
     *
     * Neden: yığın kareleri satır numarası taşır ve satır numarası her kod değişikliğinde
     * kayar. Numara hash'e girerse **aynı** çökme her sürümde yeni bir `crashId` alır;
     * "bu çökme hâlâ var mı / ×N sayacı" bilgisi kaybolur. Dosya adı + sınıf adı ayırt etmeye
     * yeter. (`isAppFrame` seçiminden **sonra** uygulanır; kare seçimi değişmez.)
     */
    private val SOURCE_POSITION = Regex("""\.(kt|java):\d+\)""")

    private fun normalize(frame: String): String =
        SOURCE_POSITION.replace(frame) { m -> "." + m.groupValues[1] + ")" }
}
