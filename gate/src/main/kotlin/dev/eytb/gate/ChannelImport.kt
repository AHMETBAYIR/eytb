// Kaynak: NewPipe (GPL-3.0), app/src/main/java/org/schabi/newpipe/local/subscription/workers/
// ImportExportJsonHelper.kt — dosya **biçimi** (kök `subscriptions`, her öğede `service_id`
// + `url`) ve "0 = YouTube" kuralı buradan alındı. Kod uyarlanmadı: NewPipe dosyayı Jackson
// ile okuyup Room'a yazıyor; bizde yazma yolunun **tek** sahibi ebeveyn allowlist'i (ADR-0001)
// olduğu için burada yalnız satır çıkarma ve kimlik doğrulama var. Ayrıntı: docs/ATTRIBUTION.md.
package dev.eytb.gate

import dev.eytb.policy.ChannelId

/**
 * Kanal listesi içe aktarma (ticket 15) — **yeni bir içerik yolu değil**.
 *
 * Bu nesne hiçbir şey yazmaz: yalnız satırları çıkarır, her satırı çözer ve **doğrulanmış**
 * `UC…` kimliklerini geri verir. Yazma çağıranın işidir ve çağıran tek yer: ebeveyn modu
 * allowlist'i (`ParentStore.addChannel`). Böylece içe aktarılan her kanal, elle eklenen
 * kanalla aynı kapıdan geçer (ADR-0001) — içe aktarma için "önceden onaylanmış" bir yol yok.
 *
 * **Yarım çözülmüş yol parçası asla listeye girmez**: [run] hem çözücünün `null`
 * dönmesini hem de dönen kimliğin [isChannelId] süzgecini geçmesini şart koşar. Extractor
 * `/c/` veya `/user/` yolunu çözemezse çözülmemiş parçayı kimlik olarak döndürebiliyor;
 * o değer burada [ImportReport.unresolved]'a düşer, allowlist'e değil.
 */
object ChannelImport {
    /** NewPipe dosyasında YouTube aboneliklerinin `service_id` değeri. */
    private const val YOUTUBE_SERVICE_ID = 0

    /** YouTube kanal kimliği: `UC` + 22 karakter. Daha kısası yarım çözümdür. */
    private const val CHANNEL_ID_LENGTH = 24

    /**
     * Girdiyi ham satırlara çevirir. İki biçim:
     * - **NewPipe JSON** (kök `{`, `subscriptions` dizisi) → kanal URL'leri,
     * - **düz metin** → satır başına bir URL/handle; boş satırlar ve `#`/`//` yorumları atılır.
     *
     * Sıra korunur: özet satırı kullanıcının yapıştırdığı sırayla eşleşsin.
     */
    fun parse(text: String): List<String> {
        val trimmed = text.trimStart()
        val fromJson = if (trimmed.startsWith("{")) newPipeUrls(trimmed) else null
        if (fromJson != null) return fromJson

        return text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("//") }
            .toList()
    }

    /**
     * Satırları çözer ve **yazılabilir** kanalları döndürür.
     *
     * @param existing allowlist'te zaten olan kimlikler; tekrar eklenmez (idempotent).
     * @param resolve kapılı kaynağın çözücüsü: `null` = çözülemedi.
     */
    fun run(
        text: String,
        existing: Set<ChannelId>,
        resolve: (String) -> ChannelSummary?,
    ): ImportReport {
        val seen = existing.toMutableSet()
        val added = mutableListOf<ChannelSummary>()
        val duplicates = mutableListOf<ChannelId>()
        val unresolved = mutableListOf<String>()

        for (line in parse(text)) {
            // Çözücü istisna fırlatsa bile satır **kaybolmaz**: çözülemedi sayılır ve listelenir.
            val resolved = runCatching { resolve(line) }.getOrNull()
            if (resolved == null || !isChannelId(resolved.channelId.value)) {
                unresolved += line
                continue
            }
            if (!seen.add(resolved.channelId)) {
                duplicates += resolved.channelId
                continue
            }
            added += resolved
        }

        return ImportReport(added = added, duplicateCount = duplicates.size, unresolved = unresolved)
    }

    /**
     * Değer gerçek bir YouTube kanal kimliği mi? `channel/UC…`, `UC…/featured`, `@handle`
     * veya kırpılmış `UCabc` bu süzgeçten geçmez — allowlist'e yalnız tam kimlik yazılır.
     */
    fun isChannelId(value: String): Boolean =
        value.length == CHANNEL_ID_LENGTH &&
            value.startsWith("UC") &&
            value.all { it.isLetterOrDigit() && it.code < 128 || it == '-' || it == '_' }

    /** NewPipe dosyasından kanal URL'leri; `null` = dosya NewPipe abonelik dosyası değil. */
    private fun newPipeUrls(json: String): List<String>? {
        val root = runCatching { MiniJson(json).document() }.getOrNull() as? Map<*, *> ?: return null
        val subscriptions = root["subscriptions"] as? List<*> ?: return null

        return subscriptions.mapNotNull { entry ->
            val item = entry as? Map<*, *> ?: return@mapNotNull null
            // `service_id` yoksa YouTube kabul edilir (eski dosyalar alanı hiç yazmıyor).
            val service = (item["service_id"] as? Number)?.toInt() ?: YOUTUBE_SERVICE_ID
            // YouTube dışı abonelik (SoundCloud vb.) bizim allowlist'imize giremez; satır
            // "çözülemedi" diye de raporlanmaz — hiç YouTube kanalı değil.
            if (service != YOUTUBE_SERVICE_ID) return@mapNotNull null
            (item["url"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        }
    }
}

/** İçe aktarma sonucu: üç sayaç + çözülemeyen satırların **kendisi**. */
data class ImportReport(
    val added: List<ChannelSummary>,
    val duplicateCount: Int,
    val unresolved: List<String>,
) {
    /** "12 eklendi, 2 zaten vardı, 1 çözülemedi" — sessizce yutulan satır yok. */
    val summary: String
        get() = "${added.size} eklendi, $duplicateCount zaten vardı, ${unresolved.size} çözülemedi"
}

/**
 * Yalnız NewPipe abonelik dosyasını okuyacak kadar JSON (nesne/dizi/metin/sayı/`true`/
 * `false`/`null`). Bağımlılık eklemedik: `:gate` Android'siz ve kütüphanesiz kalmalı
 * (AGENTS.md), dosya biçimi de tek ekranlık bir yapı.
 */
private class MiniJson(private val src: String) {
    private var i = 0

    fun document(): Any? {
        skipWs()
        val value = value()
        skipWs()
        if (i < src.length) error("fazla karakter")
        return value
    }

    private fun value(): Any? =
        when (peek()) {
            '{' -> obj()
            '[' -> arr()
            '"' -> string()
            't' -> literal("true", true)
            'f' -> literal("false", false)
            'n' -> literal("null", null)
            else -> number()
        }

    private fun obj(): Map<String, Any?> {
        expect('{')
        val map = LinkedHashMap<String, Any?>()
        skipWs()
        if (peek() == '}') {
            i++
            return map
        }
        while (true) {
            skipWs()
            val key = string()
            skipWs()
            expect(':')
            skipWs()
            map[key] = value()
            skipWs()
            when (next()) {
                ',' -> continue
                '}' -> return map
                else -> error("nesne kapanmadı")
            }
        }
    }

    private fun arr(): List<Any?> {
        expect('[')
        val list = ArrayList<Any?>()
        skipWs()
        if (peek() == ']') {
            i++
            return list
        }
        while (true) {
            skipWs()
            list += value()
            skipWs()
            when (next()) {
                ',' -> continue
                ']' -> return list
                else -> error("dizi kapanmadı")
            }
        }
    }

    private fun string(): String {
        expect('"')
        val out = StringBuilder()
        while (true) {
            val c = next()
            when {
                c == '"' -> return out.toString()
                c == '\\' ->
                    when (val esc = next()) {
                        '"', '\\', '/' -> out.append(esc)
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            out.append(src.substring(i, i + 4).toInt(16).toChar())
                            i += 4
                        }
                        else -> error("kaçış: $esc")
                    }
                else -> out.append(c)
            }
        }
    }

    private fun number(): Double {
        val start = i
        if (peek() == '-') i++
        while (i < src.length && (src[i].isDigit() || src[i] == '.' || src[i] == 'e' || src[i] == 'E' || src[i] == '+' || src[i] == '-')) i++
        return src.substring(start, i).toDouble()
    }

    private fun literal(text: String, value: Any?): Any? {
        if (!src.startsWith(text, i)) error("beklenen $text")
        i += text.length
        return value
    }

    private fun skipWs() {
        while (i < src.length && src[i].isWhitespace()) i++
    }

    private fun peek(): Char = if (i < src.length) src[i] else error("beklenmeyen son")

    private fun next(): Char = peek().also { i++ }

    private fun expect(c: Char) {
        if (next() != c) error("beklenen $c")
    }

    private fun error(message: String): Nothing = throw IllegalArgumentException("JSON: $message (konum $i)")
}
