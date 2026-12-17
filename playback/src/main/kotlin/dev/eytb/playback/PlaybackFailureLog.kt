/*
 * eytb — GPL-3.0. Ayrıntılı oynatma hatası kaydı (2026-12-17, ürün sahibi isteği:
 * tanılama raporu "hangi videonun nasıl çöktüğünü" içersin).
 *
 * Önceki [FailureKindCounter] yalnız **tür** sayıyordu ("bu hafta 13 kez akış hatası");
 * hangi video olduğu ve hata ayrıntısı raporda yoktu. Bu dosya son [MAX_EVENTS] hatayı
 * **sınırlı** bir halka tamponunda tutar: zaman, tür, video kimliği, başlık, kaynak yolu,
 * seçilen kalite, konum ve teknik ayrıntı. Başarılı izlemeler kaydedilmez; bu bir izleme
 * geçmişi değil, **arıza günlüğü**dür. Adres/imza serbest metinden temizlenir, boyut
 * sabittir, 7 günden eski kayıtlar okunmaz.
 *
 * Saf JVM: Android tipi, ağ ve dosya yok. Kalıcılık `FailureCountStore` üzerinden `:app`'in
 * SharedPreferences'ına yazılır (`PrefsFailureCountStore`).
 */

package dev.eytb.playback

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Tek oynatma arızasının raporlanabilir ayrıntısı — adres/imza taşımaz. */
data class PlaybackFailureEvent(
    val atMs: Long,
    val kind: FailureKind,
    val videoId: String?,
    val title: String?,
    val sourcePath: String?,
    val option: String?,
    val positionMs: Long?,
    val detail: String,
)

/**
 * Son [limit] arızayı tutan sınırlı günlük. Kayıtlar **en yeni önce** okunur; [windowDays]
 * günden eski kayıtlar atılır. Kodlama satır başına bir kayıt, `\t` ayraçlı; alanlardaki
 * ters bölü/sekme/yeni satır kaçışlanır (bozuk satır okunurken atlanır, fail-quiet).
 */
class PlaybackFailureLog(
    private val limit: Int = MAX_EVENTS,
    private val windowDays: Int = WINDOW_DAYS,
) {
    private val events = ArrayDeque<PlaybackFailureEvent>()

    /** Yeni olay ekler; eski kayıtları pencere/limit dışında bırakır. */
    fun add(event: PlaybackFailureEvent) {
        val clean = sanitize(event)
        if (clean.atMs <= 0L) return
        events.addLast(clean)
        while (events.size > limit) events.removeFirst()
        prune(clean.atMs)
    }

    /** [nowMs] anına göre son [windowDays] günün kayıtları, **en yeni önce**. */
    fun recent(nowMs: Long): List<PlaybackFailureEvent> {
        prune(nowMs)
        return events.asSequence().filter { it.atMs <= nowMs + CLOCK_SKEW_MS }.sortedByDescending { it.atMs }.toList()
    }

    /** Diske yazılabilir metin — satır başına bir olay. */
    fun encode(): String =
        events.joinToString("\n") { e ->
            listOf(
                e.atMs.toString(),
                e.kind.name,
                escape(e.videoId.orEmpty()),
                escape(e.title.orEmpty()),
                escape(e.sourcePath.orEmpty()),
                escape(e.option.orEmpty()),
                e.positionMs?.toString().orEmpty(),
                escape(e.detail),
            ).joinToString("\t")
        }

    /** [encode]'un tersi; bozuk satırlar atlanır, bilinmeyen tür uydurulmaz. */
    fun load(encoded: String?) {
        events.clear()
        if (encoded.isNullOrBlank()) return
        for (line in encoded.lineSequence()) {
            if (line.isBlank()) continue
            val f = line.split('\t').map(::unescape)
            if (f.size < 8) continue
            val at = f[0].toLongOrNull() ?: continue
            val kind = FailureKind.entries.firstOrNull { it.name == f[1] } ?: continue
            val position = f[6].toLongOrNull()
            val event = PlaybackFailureEvent(
                atMs = at,
                kind = kind,
                videoId = f[2].takeIf { it.isNotBlank() },
                title = f[3].takeIf { it.isNotBlank() },
                sourcePath = f[4].takeIf { it.isNotBlank() },
                option = f[5].takeIf { it.isNotBlank() },
                positionMs = position,
                detail = f[7],
            )
            events.addLast(sanitize(event))
        }
        while (events.size > limit) events.removeFirst()
        val newest = events.maxOfOrNull { it.atMs } ?: return
        prune(newest)
    }

    fun size(): Int = events.size

    /** Yalnız test: belleği boşaltır. */
    fun clear() = events.clear()

    private fun prune(nowMs: Long) {
        val today = dayOf(nowMs)
        val oldest = today - (windowDays - 1)
        events.removeAll { dayOf(it.atMs) < oldest }
    }

    private fun sanitize(event: PlaybackFailureEvent): PlaybackFailureEvent =
        event.copy(
            videoId = event.videoId?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_ID_CHARS),
            title = event.title?.let(::oneLine)?.takeIf { it.isNotEmpty() }?.take(MAX_TITLE_CHARS),
            sourcePath = event.sourcePath?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_PATH_CHARS),
            option = event.option?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_OPTION_CHARS),
            detail = sanitizeDetail(event.detail),
            positionMs = event.positionMs?.takeIf { it >= 0L },
        )

    companion object {
        /** Disk tavanı: 30 olay × ~500 bayt ≈ 15 KB — sabit. */
        const val MAX_EVENTS = 30
        const val WINDOW_DAYS = 7
        const val MAX_DETAIL_CHARS = 240
        const val MAX_TITLE_CHARS = 150
        const val MAX_ID_CHARS = 32
        const val MAX_PATH_CHARS = 40
        const val MAX_OPTION_CHARS = 40
        private const val CLOCK_SKEW_MS = 24L * 60 * 60 * 1000

        private val URL = Regex("""[A-Za-z][A-Za-z0-9+.\-]*://\S+""")
        private val QUERY_SECRET = Regex("""(?i)([?&](?:sig|expire|pot|id|v|n|mn|mt|mv|ei|ip|cpn|itag)=)[^&\s]*""")
        private val CONTROL = Regex("""[\r\n\t]+""")

        /** Serbest teknik ayrıntı: tek satır, URL/imza parametreleri maskeli, uzunluk sınırlı. */
        fun sanitizeDetail(raw: String): String {
            var out = raw.replace(URL, "<url>")
            out = QUERY_SECRET.replace(out) { m -> m.groupValues[1] + "<redacted>" }
            out = CONTROL.replace(out, " ").trim()
            return out.take(MAX_DETAIL_CHARS)
        }

        private fun oneLine(raw: String): String = raw.replace(CONTROL, " ").trim()

        private fun escape(raw: String): String {
            val b = StringBuilder(raw.length)
            for (ch in raw) {
                when (ch) {
                    '\\' -> b.append("\\\\")
                    '\t' -> b.append("\\t")
                    '\n' -> b.append("\\n")
                    '\r' -> b.append("\\r")
                    else -> b.append(ch)
                }
            }
            return b.toString()
        }

        private fun unescape(raw: String): String {
            if ('\\' !in raw) return raw
            val b = StringBuilder(raw.length)
            var i = 0
            while (i < raw.length) {
                val ch = raw[i]
                if (ch == '\\' && i + 1 < raw.length) {
                    when (raw[i + 1]) {
                        '\\' -> { b.append('\\'); i += 2 }
                        't' -> { b.append('\t'); i += 2 }
                        'n' -> { b.append('\n'); i += 2 }
                        'r' -> { b.append('\r'); i += 2 }
                        else -> { b.append(ch); i++ }
                    }
                } else {
                    b.append(ch); i++
                }
            }
            return b.toString()
        }

        private fun dayOf(ms: Long): Long =
            LocalDate.ofInstant(Instant.ofEpochMilli(ms), ZoneOffset.UTC).toEpochDay()
    }
}
