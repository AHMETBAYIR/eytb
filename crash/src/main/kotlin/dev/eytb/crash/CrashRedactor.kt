/*
 * eytb — GPL-3.0. Redaksiyon: docs/research/crash-reporting-privacy.md §8.4.
 *
 * Kaynak: Flow (GPL-3.0) bu işi yapmıyor — FlowCrashHandler.kt ham `throwable.message`'ı
 * olduğu gibi yazıyor (`buildCrashReport` → `FlowCrashReportSnapshot.exceptionMessage`).
 * Yani bu dosyada **kopyalanacak kod yok**; yalnız Flow'un "top stack frames" fikri
 * FlowCrashReportFormatter.kt:70-79'dan alındı (bkz. ATTRIBUTION).
 */

package dev.eytb.crash

/**
 * Sızıntı **niyetle** değil, **yan etkiyle** olur. Adlandırılmış yüzeyler ve karşı önlem:
 *
 * | Yüzey | Nasıl sızar | Buradaki kural |
 * |---|---|---|
 * | `exception.message` | `HttpURLConnection`, fırlattığı `IOException`'a **tam URL'i** koyar: `…googlevideo.com/videoplayback?…&id=o-Ax7…&sig=…` | [URL] → `<url>` (tüm URL), sonra [QUERY_PARAM] → `=<redacted>` |
 * | Kanal kimliği | `UC` + 22 karakter bir mesaja/URL'e girer | [CHANNEL_ID] → `<channel-id>` |
 * | Video kimliği | 11 karakter base64url; URL dışında da (ör. `PlayerFailure` metni) görünür | [VIDEO_ID] → `<video-id>` |
 * | Dosya yolu | `filesDir` `IOException`'ın içinde: `/data/data/dev.eytb/files/…` | [FILE_PATH] → `<path>` |
 * | E-posta | Bir 3. parti istisnası kullanıcı hesabını mesaja koyabilir | [EMAIL] → `<email>` |
 * | Extractor istisnası | `YoutubeParserException` mesajı video kimliği/JSON parçası taşır | [message] → `<message withheld: extractor>`, **her zaman** |
 *
 * Video kimliği kuralı **dar** tutuldu (aşağıya bak), çünkü geniş bir "11 karakter" kuralı
 * yığın izini çöpe çevirir ve "redakte ettim" iddiasını kanıtsız bırakır: `Redactor.kt`
 * 11 karakterdir ama **rakam içermez**, dolayısıyla dokunulmaz.
 */
object CrashRedactor {
    private const val URL_MASK = "<url>"
    private const val CHANNEL_MASK = "<channel-id>"
    private const val VIDEO_MASK = "<video-id>"
    private const val PATH_MASK = "<path>"
    private const val EMAIL_MASK = "<email>"

    /** Extractor istisnasının mesajının **tek** temsili. */
    const val EXTRACTOR_WITHHELD = "<message withheld: extractor>"

    /**
     * Extractor'ın yaşadığı paketler. `:crash` `:data-extractor`'a **bağlanmaz** (ve
     * bağlanamaz — `ModuleIsolationTest`), o yüzden sınıf adı düz metin olarak eşleştirilir.
     * NewPipeExtractor'ın kök paketi `org.schabi.newpipe.extractor`.
     */
    private val EXTRACTOR_PACKAGES =
        listOf(
            "org.schabi.newpipe.extractor.",
            "com.github.TeamNewPipe.",
            "dev.eytb.extractor.",
        )

    /** `[?&]sig=…`, `&expire=…`, `&pot=…`, `&id=…`, `&itag=…` — şema yoksa da yakalanır. */
    private val QUERY_PARAM =
        Regex(
            "([?&])(sig|expire|pot|id|itag|n|mn|mt|mv|mvi|pl|ei|ip|cpn|ratebypass|sparams|range|requiressl|lsparams|redirect_counter)=[^&\\s]*",
            RegexOption.IGNORE_CASE,
        )

    /** `\w+://\S+` — §8.4 #1'in birebir kuralı; şemadan sonra boşluğa kadar **her şey** gider. */
    private val URL = Regex("""[A-Za-z][A-Za-z0-9+.\-]*://\S+""")

    private val EMAIL = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""")

    /** En az iki parçalı mutlak yol: `/data/data/dev.eytb/files/x`. Tek `/` eşleşmez. */
    private val FILE_PATH = Regex("""(?<![\w.])/(?:[A-Za-z0-9._%+\-]+/)+[A-Za-z0-9._\-]+""")

    /**
     * Kanal kimliği: `UC` + tam 22 karakter (toplam 24).
     *
     * `IGNORE_CASE` bilinçli: bir gün bir yol kimliği küçük harfe indirirse (`.lowercase()`
     * bir karşılaştırmada) sızıntı olmasın. Yanlış pozitifin maliyeti "bir dize maskelendi",
     * yanlış negatifin maliyeti "bir kanal kimliği cihazdan çıktı" — asimetri net.
     *
     * Sınırlar video kimliğindeki gibi **yalnız harf/rakam**: `UC…--` gibi tireyle bitişik
     * yazım da maskelenir.
     */
    private val CHANNEL_ID = Regex("""(?<![A-Za-z0-9])UC[A-Za-z0-9_\-]{22}(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)

    /**
     * 11 karakter base64url; aday [looksLikeVideoId] ile daraltılır.
     *
     * Sınırlar bilinçli olarak **yalnız harf/rakam**: `-`/`_` de kimliğin alfabesinde.
     * `dQw4w9WgXcQ--` veya `id_dQw4w9WgXcQ` gibi tire/alt çizgiyle bitişik yazılmış bir
     * kimlik sızmamalı (metamorfik test bunu böyle buldu). Uzun bir token'ın **ortasına**
     * denk gelen 11'lik pencere eşleşmez, çünkü komşusu harf/rakamdır.
     */
    private val VIDEO_CANDIDATE = Regex("""(?<![A-Za-z0-9])[A-Za-z0-9_\-]{11}(?![A-Za-z0-9])""")

    /**
     * Sıra **önemli**: URL'i önce silmek, içindeki `?id=`/`sig=` parametrelerinin ayrı ayrı
     * aranmasına gerek bırakmaz — ama şemasız `&sig=` metinleri için ikinci kural kalıyor.
     */
    fun redact(input: String?): String? {
        if (input.isNullOrEmpty()) return input
        var out = input

        out = URL.replace(out) { URL_MASK }
        out =
            QUERY_PARAM.replace(out) { m ->
                m.groupValues[1] + m.groupValues[2] + "=<redacted>"
            }
        out = EMAIL.replace(out) { EMAIL_MASK }
        out = FILE_PATH.replace(out) { PATH_MASK }
        out = CHANNEL_ID.replace(out) { CHANNEL_MASK }
        out =
            VIDEO_CANDIDATE.replace(out) { m ->
                if (looksLikeVideoId(m.value)) VIDEO_MASK else m.value
            }
        return out
    }

    /**
     * Aynı işi her satıra uygular. Yığın izi **okunur kalmalı**: `at dev.eytb.gate.Gate
     * .check(Gate.kt:42)` satırı `at …(Gate.kt:42)` olarak aynen çıkar; kırpma yalnız
     * gizli dizilerde olur (sentinel testi ikinci yönü de doğrular).
     */
    fun redactLines(lines: List<String>): List<String> = lines.map { redact(it) ?: "" }

    /**
     * İstisna mesajı: extractor'dan geliyorsa **her zaman** gizlenir — mesajı okumak yerine
     * sınıf adına bakmak bilinçli, çünkü o mesajların biçimi bizim denetimimizde değil.
     * Aksi hâlde redakte edilir ve 200 karakterde kesilir.
     */
    fun message(
        exceptionClass: String,
        raw: String?,
    ): String? {
        if (isExtractorException(exceptionClass)) return EXTRACTOR_WITHHELD
        val redacted = redact(raw) ?: return null
        return redacted.take(CrashReport.MAX_MESSAGE_CHARS)
    }

    fun isExtractorException(exceptionClass: String): Boolean =
        EXTRACTOR_PACKAGES.any { exceptionClass.startsWith(it) } ||
            exceptionClass.endsWith("ExtractionException") ||
            exceptionClass.endsWith("ParserException")

    /**
     * Throwable'ı redakte edilmiş kare listesine çevirir. `… N more` satırı Flow'un
     * `topStackFrames` fikrinin yerini alır (Flow bunu yapmıyor; §8.1 "40 kare, sonra N more").
     */
    fun frames(
        throwable: Throwable,
        limit: Int,
    ): List<String> {
        val text =
            java.io.StringWriter()
                .also { throwable.printStackTrace(java.io.PrintWriter(it)) }
                .toString()
        val all = text.lineSequence().filter { it.isNotBlank() }.map { it.trim() }.toList()
        val kept = all.take(limit)
        val out = kept.map { redact(it) ?: "" }
        return if (all.size > kept.size) out + "… ${all.size - kept.size} more" else out
    }

    /**
     * 11 karakterlik adayın video kimliği olma olasılığı: **rakam ve harf birlikte**.
     *
     * Neden bu kadar dar: geniş bir "11 karakter" kuralı yığın izini çöpe çevirir ve
     * "redakte ettim" iddiasını kanıtsız bırakır. `IllegalArgu`, `Redactor.kt`,
     * `CrashStore` gibi tanımlayıcılar rakamsız → dokunulmaz. `dQw4w9WgXcQ` rakamlı → maskelenir.
     * Harf **ve** rakam koşulu bilinçli: kimliğin büyük/küçük harf dağılımına güvenilmez
     * (küçük harfe indirilmiş bir kimlik de sızmamalı).
     */
    private fun looksLikeVideoId(candidate: String): Boolean = candidate.any { it.isDigit() } && candidate.any { it.isLetter() }
}
