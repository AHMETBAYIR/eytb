package dev.eytb

import dev.eytb.data.HttpFetcher
import dev.eytb.data.HttpResult
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * HTTP `Date` başlığını RFC 1123 (HTTP-date) olarak ayrıştırır — ticket 79.
 *
 * Sunucu zamanı için **yeni istek yok**: zaten yapılan HTTPS yanıtının başlığı okunur.
 * Başlık adı büyük/küçük harf duyarsızdır; birden çok değer varsa ilk boş olmayan alınır.
 * Biçim bozuksa `null` döner ve saat **hiç** güncellenmez (uydurma zaman yazılmaz).
 */
internal fun parseServerDate(headers: Map<String, List<String>>): Instant? {
    val raw = headers.entries
        .firstOrNull { it.key.equals("Date", ignoreCase = true) }
        ?.value
        ?.firstOrNull { it.isNotBlank() }
        ?.trim()
        ?: return null
    return runCatching {
        ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
    }.getOrNull()
}

/**
 * Mevcut `HttpFetcher`'ı saran **gözlemci** (ticket 79): yanıt `Date` taşıyorsa saati
 * besler, yanıtı değiştirmez ve ek istek atmaz.
 *
 * Kural (ticket 79 açık sorusu): HTTP yanıtı olan her durum kodu (2xx–5xx) ve geçerli bir
 * `Date` başlığı sayılır — hata yanıtı da sunucunun gerçek saatini taşır; yönlendirmeleri
 * taşıyıcı zaten izler, son yanıtın başlığı gelir. Ağ istisnası ya da `Date` yokluğu
 * hiçbir şey beslemez. Saat kaydı hata fırlatsa bile yanıt çağırana **aynen** döner.
 */
internal class ServerTimeFetcher(
    private val delegate: HttpFetcher,
    private val onServerTime: (Instant) -> Unit,
) : HttpFetcher {

    override fun execute(
        method: String,
        url: String,
        headers: Map<String, List<String>>,
        body: ByteArray?,
    ): HttpResult {
        val result = delegate.execute(method, url, headers, body)
        if (result.code in 200..599) {
            parseServerDate(result.headers)?.let { server ->
                try {
                    onServerTime(server)
                } catch (_: Exception) {
                    // Saat kaydı bir yan etki; ağ yanıtını asla bozmaz.
                }
            }
        }
        return result
    }
}
