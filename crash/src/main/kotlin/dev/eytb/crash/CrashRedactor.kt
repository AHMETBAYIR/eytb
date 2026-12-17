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
 * | Video kimliği | 11 karakter base64url; URL dışında da (ör. `PlayerFailure` metni) görünür | **serbest metinde** [VIDEO_ID_TEXT] → `<video-id>`; kare satırlarında **dokunulmaz** |
 * | Dosya yolu | `filesDir` `IOException`'ın içinde: `/data/data/dev.eytb/files/…` | [FILE_PATH] → `<path>` |
 * | E-posta | Bir 3. parti istisnası kullanıcı hesabını mesaja koyabilir | [EMAIL] → `<email>` |
 * | Kanal handle'ı | `@kanal-adı` serbest metinde | [HANDLE] → `<handle>` |
 * | Extractor istisnası | `YoutubeParserException` mesajı video kimliği/JSON parçası taşır | [message] → `<message withheld: extractor>`, **her zaman** |
 * | Yığın başlığı / `Caused by` | `printStackTrace` mesajı **kare listesine** de yazar | [frames] yalnız sınıf + kare yazar, mesaj **atılır** |
 *
 * ## İki bağlam, iki kural kümesi
 *
 * Tek "11 karakter" kuralı iki isteği birlikte karşılayamıyordu: rakam şartı kare
 * satırlarını (`CrashReport`, `IllegalArgu`) kurtarıyor ama **rakamsız** kimlikleri
 * (gerçek YouTube kimliklerinin ~%11–15'i) kaçırıyordu. Bu yüzden bağlamlar ayrıldı:
 *
 * - **Kare satırları** (`at …`, `… N more`): [redactFrame] — yol/URL/kanal/sorgu kuralları.
 *   Tanımlayıcılar (`dev.eytb.CrashReport`) okunur kalır; tanılama bunlara bağlı.
 * - **Serbest metin** (istisna mesajı, `threadName`, `causes`, `ExitInfo` açıklaması):
 *   [redactText] — kare kuralları + **rakam şartsız** video kimliği + handle. Burada bir
 *   yanlış pozitifin maliyeti "bir dize maskelendi"; yanlış negatifin maliyeti "bir
 *   kimlik cihazdan çıktı". Asimetri serbest metinde **bilinçli** olarak katı tarafı seçer.
 */
object CrashRedactor {
    private const val URL_MASK = "<url>"
    private const val CHANNEL_MASK = "<channel-id>"
    private const val VIDEO_MASK = "<video-id>"
    private const val PATH_MASK = "<path>"
    private const val EMAIL_MASK = "<email>"
    private const val HANDLE_MASK = "<handle>"

    /** Extractor istisnasının mesajının **tek** temsili. */
    const val EXTRACTOR_WITHHELD = "<message withheld: extractor>"

    /**
     * Extractor'a dayanan kodun yaşadığı paketler — mesaj **her zaman** gizlenir.
     *
     * `:crash` `:data-extractor`'a **bağlanmaz** (ve bağlanamaz — `ModuleIsolationTest`),
     * o yüzden sınıf adı düz metin olarak eşleştirilir. NewPipeExtractor'ın kök paketi
     * `org.schabi.newpipe.extractor`; bizim adaptör modülümüz `:data-extractor` ise
     * **tamamen** `dev.eytb.data` paketindedir (`NewPipeContentSource`, `DashManifests`,
     * `HttpFetcher`…) ve mesajlarına `video.value`/JSON parçası gömer. (Eski liste
     * `dev.eytb.extractor.` diyordu — öyle bir paket yoktu; sentinel test bunu tutuyor.)
     */
    private val EXTRACTOR_PACKAGES =
        listOf(
            "org.schabi.newpipe.extractor.",
            "com.github.TeamNewPipe.",
            "dev.eytb.data.",
        )

    /** Sorgu parametresi adları — ham (`?v=`) ve percent-kodlu (`%3Fv%3D`) biçimlerde aynı liste. */
    private const val PARAM_NAMES =
        "sig|expire|pot|id|v|video_id|videoid|itag|n|mn|mt|mv|mvi|pl|ei|ip|cpn|ratebypass|sparams|range|requiressl|lsparams|redirect_counter|playlist_id|channel_id"

    /** `[?&]sig=…`, `&expire=…`, `&v=…`, `&id=…` … — şema yoksa da yakalanır. */
    private val QUERY_PARAM =
        Regex("([?&])($PARAM_NAMES)=[^&\\s]*", RegexOption.IGNORE_CASE)

    /**
     * Percent-kodlu sorgu: `watch%3Fv%3D<id>%26…`. Ayraçlar kodlu olduğu için [QUERY_PARAM]
     * ve [URL] burayı göremez; değer `%`'de durur (`%26` = `&`), böylece maskelenen kısım
     * yalnız değerdir, geri kalan metin okunur.
     */
    private val ENCODED_QUERY_PARAM =
        Regex("(%3F|%26)($PARAM_NAMES)%3D[^&\\s%]*", RegexOption.IGNORE_CASE)

    /** `\w+://\S+` — §8.4 #1'in birebir kuralı; şemadan sonra boşluğa kadar **her şey** gider. */
    private val URL = Regex("""[A-Za-z][A-Za-z0-9+.\-]*://\S+""")

    /**
     * JSON-kaçışlı URL: `https:\/\/host\/path?…` (`\/` yerine `/`). Şema kuralı `://`
     * istediği için bu biçim ondan kaçardı. `"` ve boşlukta durur (JSON dize sınırı).
     */
    private val ESCAPED_URL = Regex("""[A-Za-z][A-Za-z0-9+.\-]*:(?:\\?/){2}[^\s"]*""")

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
     * Kanal handle'ı: `@` + en az 3 karakter (harf, rakam, `.`, `-`, `_`). `@Override`,
     * `@param` gibi ek açıklamalar **serbest metinde** kare satırında olmadığından ve
     * [redactFrame]'in handle kuralını çalıştırmaması yüzünden sorun değil; e-posta kuralı
     * **önce** çalışır, `veli@example.com` handle sayılmaz (`@`'in önünde harf var).
     */
    private val HANDLE = Regex("""(?<![A-Za-z0-9._%+\-])@[A-Za-z0-9][A-Za-z0-9.\-_]{2,}""")

    /**
     * Video kimliği — **serbest metin** kuralı: 11 karakter base64url, **rakam şartsız**.
     *
     * Sınırlar bilinçli:
     * - **solda** harf/rakam yasak; noktalı tanımlayıcı yolu (`dev.eytb.CrashReport`)
     *   korunur (`CrashReport` 11 harf ama önünde `.` var). `_` ve `-` **serbest**, böylece
     *   `id_dQw4w9WgXcQ` ve `x-dQw4w9WgXcQ` da maskelenir.
     * - **sağda** harf/rakam yasak (`.`/`-`/`_` serbest: `dQw4w9WgXcQ.mp4`, `dQw4w9WgXcQ--`
     *   maskelenir) — tek istisna bir **kaynak dosya uzantısı**: serbest metinde geçen bir
     *   dosya konumu (`CrashReport.kt:85`) kimlik sanılmaz.
     *
     * Uzun bir token'ın **ortasına** denk gelen 11'lik pencere eşleşmez (komşusu harf/rakam).
     * Tamamen küçük harf 11'lik sözcükler istisna: aday filtresi [isVideoIdCandidate].
     */
    private val VIDEO_ID_TEXT =
        Regex(
            """(?<![A-Za-z0-9])(?<![A-Za-z0-9]\.)[A-Za-z0-9_\-]{11}(?![A-Za-z0-9])(?!\.(?:kt|java|xml|json|txt|db|properties|pro|gradle|kts)\b)""",
        )

    /**
     * Aday bir video kimliği **olabilir mi?**
     *
     * Olamaz: tümü rakam (`17356896000` — zaman damgası / sayaç) ve tümü aynı karakter.
     * Sayılmaz: tamamı **küçük harf** sözcük (`dispatching`, `information`). Gerçek bir
     * kimlik base64url alfabesinde (64 karakter) yalnız küçük harflerden oluşursa bu
     * ~29.000'de bir görülür; karşılığında ANR metinleri (`Input dispatching timed out`)
     * okunur kalır. Rakam, büyük harf ya da `-`/`_` içeren her aday maskelenir.
     */
    private fun isVideoIdCandidate(token: String): Boolean {
        if (token.all { it.isDigit() }) return false
        if (token.toSet().size <= 1) return false
        return token.any { it.isUpperCase() } || token.any { it.isDigit() } || token.any { it == '-' || it == '_' }
    }

    /**
     * `printStackTrace` başlığı / `Caused by:` / `Suppressed:`:
     * `[Exception in thread "x" ][Caused by: ]<sınıf>[: mesaj]`.
     *
     * Bilinçli daraltma: başlık ya **mesaj kısmı** (`: …`) ya da bilinen bir önek taşır.
     * Mesajsız tek token'luk bir satır (`failed`) başlık **sayılmaz** ve [redactText]'e düşer —
     * yoksa `dQw4w9WgXcQ` gibi tek token'lık bir mesaj "sınıf adı" sanılıp masking'siz geçerdi.
     */
    private val STACK_HEADER =
        Regex(
            """^((?:Exception in thread "[^"]*" )?(?:Caused by: |Suppressed: )?)([\w$.]+?)(?::\s?(.*))$""",
        )

    /** Bilinen önekli başlık (mesaj olmasa da): `Caused by: java.lang.X`. */
    private val STACK_HEADER_PREFIX = Regex("""^(?:Exception in thread "[^"]*" |Caused by: |Suppressed: )[\w$.]+$""")

    /** Kare satırı: `at …` ya da `… N more`. Tanımlayıcılar dokunulmaz. */
    private val FRAME_LINE = Regex("""^\s*(at\s|…\s*\d+\s+more)""")

    /**
     * Sıra **önemli**: URL'i önce silmek, içindeki `?id=`/`sig=` parametrelerinin ayrı ayrı
     * aranmasına gerek bırakmaz — ama şemasız `&sig=` metinleri için ikinci kural kalıyor.
     * Bu küme **iki bağlamda da** çalışır (ortak zemin).
     */
    private fun redactCommon(input: String): String {
        var out = input
        out = URL.replace(out) { URL_MASK }
        out = ESCAPED_URL.replace(out) { URL_MASK }
        out = QUERY_PARAM.replace(out) { m ->
            m.groupValues[1] + m.groupValues[2] + "=<redacted>"
        }
        out = EMAIL.replace(out) { EMAIL_MASK }
        out = FILE_PATH.replace(out) { PATH_MASK }
        out = CHANNEL_ID.replace(out) { CHANNEL_MASK }
        return out
    }

    /** Kare satırları: ortak kurallar; **video kimliği ve handle dokunulmaz**. */
    fun redactFrame(input: String?): String? {
        if (input.isNullOrEmpty()) return input
        return redactCommon(input)
    }

    /**
     * Serbest metin: ortak kurallar + percent-kodlu sorgu + handle + video kimliği
     * (rakam şartsız). `Exception in thread`/`Caused by` başlıkları buraya gelmez
     * (onları [redact] yakalar ve mesajı atar) — ama gelse bile mesaj aynı kurallardan geçer.
     */
    fun redactText(input: String?): String? {
        if (input.isNullOrEmpty()) return input
        var out = redactCommon(input)
        out = ENCODED_QUERY_PARAM.replace(out) { m -> m.groupValues[1] + m.groupValues[2] + "=<redacted>" }
        out = HANDLE.replace(out) { HANDLE_MASK }
        out = VIDEO_ID_TEXT.replace(out) { m -> if (isVideoIdCandidate(m.value)) VIDEO_MASK else m.value }
        return out
    }

    /**
     * Tek giriş — satırın **türüne** karar verir:
     *  - yığın başlığı → sınıf adı, mesaj **atılır** ([stackHeader]);
     *  - kare satırı → [redactFrame] (tanımlayıcılar korunur);
     *  - diğer her şey → [redactText] (katı kural).
     *
     * Kare satırı bir URL/path taşıyorsa yine maskelenir; `redactText`'e hiç düşmez,
     * yani `at dev.eytb.crash.CrashReport.capture(CrashReport.kt:85)` aynen kalır.
     */
    fun redact(input: String?): String? {
        if (input.isNullOrEmpty()) return input
        // **Oynatma bağlamı satırı** (2026-12-17, ürün sahibi: "hangi videonun nasıl çöktüğü"):
        // `playback: video=<id> · title="..." · yol=<yol> · kalite=<seçenek>`. Video kimliği
        // burada **bilinçli** görünür kalır (raporda hangi video olduğunu göstermek için);
        // URL/yol/e-posta/kanal gibi ortak sırlar yine maskelenir. Diğer serbest metinlerde
        // video kimliği kuralı aynen sürer.
        if (input.startsWith("playback: ")) return redactCommon(input)
        stackHeaderOf(input)?.let { return stackHeader(it) }
        // Bilinen önekli ama mesajsız başlık (`Caused by: java.lang.X`): sınıf adı zaten tek.
        if (STACK_HEADER_PREFIX.matches(input)) return input
        if (FRAME_LINE.matches(input)) return redactFrame(input)
        return redactText(input)
    }

    /**
     * Aynı işi her satıra uygular. Yığın izi **okunur kalmalı**: `at dev.eytb.gate.Gate
     * .check(Gate.kt:42)` satırı `at …(Gate.kt:42)` olarak aynen çıkar; kırpma yalnız
     * gizli dizilerde vurur.
     */
    fun redactLines(lines: List<String>): List<String> = lines.map { redact(it) ?: "" }

    /**
     * İstisna mesajı: extractor'dan geliyorsa **her zaman** gizlenir — mesajı okumak yerine
     * sınıf adına bakmak bilinçli, çünkü o mesajların biçimi bizim denetimimizde değil.
     * Aksi hâlde [redactText] ile redakte edilir ve 200 karakterde kesilir.
     */
    fun message(
        exceptionClass: String,
        raw: String?,
    ): String? {
        if (isExtractorException(exceptionClass)) return EXTRACTOR_WITHHELD
        val redacted = redactText(raw) ?: return null
        return redacted.take(CrashReport.MAX_MESSAGE_CHARS)
    }

    fun isExtractorException(exceptionClass: String): Boolean =
        EXTRACTOR_PACKAGES.any { exceptionClass.startsWith(it) } ||
            exceptionClass.endsWith("ExtractionException") ||
            exceptionClass.endsWith("ParserException")

    /**
     * Throwable'ı redakte edilmiş kare listesine çevirir. `… N more` satırı Flow'un
     * `topStackFrames` fikrinin yerini alır (Flow bunu yapmıyor; §8.1 "40 kare, sonra N more").
     *
     * **Mesaj yığına girmez**: `printStackTrace` başlığı (`sınıf: mesaj`) ve her `Caused by:`
     * satırı yalnız **sınıf adına** indirilir. Mesajın serbest metni yalnız `exceptionMessage`
     * alanında, [message] üzerinden yer (extractor'sa gizlenir, değilse [redactText]).
     * Kare satırları [redactFrame]: tanımlayıcılar okunur kalır.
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
     * Yığın başlığı: sınıf adı kalır, mesaj **atılır**.
     * `Exception in thread "main" java.lang.RuntimeException: mesaj` →
     * `Exception in thread "main" java.lang.RuntimeException`.
     */
    private fun stackHeader(match: MatchResult): String = match.groupValues[1] + match.groupValues[2]

    /** Sınıf görünümü: `…Exception` / `…Error` / `…Throwable` ile biten (paket alan) ad. */
    private val CLASS_SUFFIX = Regex("""(?:Exception|Error|Throwable)$""")

    /**
     * Satır **yığın başlığı mı**? İki nokta **zorunlu**; ayrıca bilinen bir önek ya da sınıf
     * görünümü (noktalı ad ya da `…Exception`/`…Error`) gerekir.
     *
     * Neden bu kadar sıkı: başlık sanılan satırın mesajı **atılır**. Tek token'lık bir satır
     * (`failed`, `dQw4w9WgXcQ`) başlık olsaydı kimlik maskesiz geçerdi; `Hata: …` gibi sınıf
     * görünümü olmayan bir metin başlık olsaydı mesajı kaybolurdu. İkisi de [redactText]'e
     * düşer: mesaj korunur, sırlar maskelenir.
     */
    private fun stackHeaderOf(line: String): MatchResult? {
        val m = STACK_HEADER.matchEntire(line) ?: return null
        if (m.groupValues[3].isEmpty()) return null
        val cls = m.groupValues[2]
        val classLike = '.' in cls || CLASS_SUFFIX.containsMatchIn(cls)
        return if (m.groupValues[1].isNotEmpty() || classLike) m else null
    }
}
