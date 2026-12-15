package dev.eytb.policy

import java.security.MessageDigest

/**
 * Log ve hata metinlerinde kimlik/adres yerine geçen kısa, deterministik etiket.
 *
 * Logcat satırları saha raporlarına gidiyor; video/kanal kimliği ve imzalı adres hiçbir
 * satırda ham görünmez. Ama aynı kimliğin iki satırı (ör. "hazırlama başladı" ile
 * "indirme bitti") **eşleştirilebilmeli**: bu yüzden kimlik tek yönlü özete indirgenir
 * (`v:<SHA-256 ilk 8 hex>`). Deterministik (aynı kimlik → aynı etiket), geri döndürülemez
 * (özetten kimlik çıkmaz).
 */
object LogRef {

    /** `id` için kısa etiket: `v:` + SHA-256(UTF-8) ilk 4 baytının 8 hex karakteri. */
    fun of(id: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(id.toByteArray(Charsets.UTF_8))
        val hex = buildString(8) {
            for (i in 0 until 4) {
                val b = digest[i].toInt() and 0xff
                append(HEX[b ushr 4])
                append(HEX[b and 0x0f])
            }
        }
        return "v:$hex"
    }

    /**
     * Serbest metindeki adresleri, imzalı sorgu parametrelerini ve YouTube video kimliği
     * biçimindeki (11 karakter) parçaları gizler: adres → `<adres>`, imza → `<imza>`,
     * kimlik → [of] etiketi (eşleştirme yine korunur).
     */
    fun redact(text: String): String {
        var out = ADDRESS.replace(text, "<adres>")
        out = SIGNED_PARAM.replace(out, "<imza>")
        out = CHANNEL_ID.replace(out) { of(it.value) }
        out = VIDEO_ID.replace(out) { of(it.value) }
        return out
    }

    private const val HEX = "0123456789abcdef"

    private val ADDRESS = Regex("""(https?://|videoplayback\?)[^\s""'<>]*""", RegexOption.IGNORE_CASE)

    /** Şemasız `?sig=`/`&expire=` de kalmasın: değeri değil, parametrenin tamamı gizlenir. */
    private val SIGNED_PARAM = Regex(
        """(?i)(?<![A-Za-z0-9_])(?:sig|lsig|expire|signature)=[^\s&""'<>]*""",
    )

    /** Kanal kimlikleri `UC` + 22 karakter (`[A-Za-z0-9_-]`); kelime sınırları dışında eşleşir. */
    private val CHANNEL_ID = Regex("""(?<![A-Za-z0-9_-])UC[A-Za-z0-9_-]{22}(?![A-Za-z0-9_-])""")

    /** YouTube video kimlikleri 11 karakter (`[A-Za-z0-9_-]`); kelime sınırları dışında eşleşir. */
    private val VIDEO_ID = Regex("""(?<![A-Za-z0-9_-])[A-Za-z0-9_-]{11}(?![A-Za-z0-9_-])""")
}
