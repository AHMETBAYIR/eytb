package dev.eytb.index.backfill

import dev.eytb.gate.UploadsCursor
import java.util.Base64

/**
 * [UploadsCursor]'ı tek bir `TEXT` sütununa sığdıran kodlayıcı (`channel.index_cursor`).
 *
 * Neden üç alan: kaynak sayfalama `Page(url, ids, body)` üçlüsüyle yeniden kuruluyor
 * (`NewPipeContentSource.channelUploads` → `Page(cursor.url, null, cursor.ids, null, cursor.token)`).
 * Yalnız token saklamak sürdürmeyi imkânsız kılardı.
 *
 * Biçim: `1:<b64url(url)>:<b64url(ids, \u0000 ile)>:<b64url(token)>`.
 * `java.util.Base64` API 26'da var (minSdk 26) ve JVM testinde de aynı sınıf.
 *
 * Bozuk/eski biçim **istisna fırlatmaz**, `null` döner: çağıran "imleç yok" varsayıp
 * ilk sayfadan yürür. Bu, güvenli yön — imleç bir hız iyileştirmesi, doğruluk şartı değil.
 */
object CursorCodec {

    private const val VERSION = "1"
    private const val SEP = ':'

    fun encode(cursor: UploadsCursor): String {
        val url = b64(cursor.url.toByteArray(Charsets.UTF_8))
        val ids = b64(cursor.ids.joinToString("\u0000").toByteArray(Charsets.UTF_8))
        val token = b64(cursor.token)
        return listOf(VERSION, url, ids, token).joinToString(SEP.toString())
    }

    fun decode(stored: String?): UploadsCursor? {
        if (stored.isNullOrEmpty()) return null
        val parts = stored.split(SEP)
        if (parts.size != 4 || parts[0] != VERSION) return null

        return try {
            val url = String(unb64(parts[1]), Charsets.UTF_8)
            val idsText = String(unb64(parts[2]), Charsets.UTF_8)
            val ids = if (idsText.isEmpty()) emptyList() else idsText.split("\u0000")
            UploadsCursor(url = url, ids = ids, token = unb64(parts[3]))
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun b64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private fun unb64(text: String): ByteArray = Base64.getUrlDecoder().decode(text)
}
