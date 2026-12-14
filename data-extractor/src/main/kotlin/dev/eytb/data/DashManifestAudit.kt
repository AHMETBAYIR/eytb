package dev.eytb.data

import java.io.ByteArrayInputStream
import java.net.URI
import java.nio.charset.StandardCharsets
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Document

/**
 * Üretilen DASH manifestinin **reklamsızlık denetimi** (ticket 25).
 *
 * ## Neden bu denetim var
 *
 * Reklam yokluğu bugün bir mimari sonuç (AGENTS.md §Değişmezler): YouTube reklamı
 * **oynatıcıya** enjekte eder, biz oynatıcıyı kullanmıyoruz; extractor ham ses/video akışları
 * veriyor ve MPD'yi **biz** üretiyoruz ([DashManifests]). "Bugün öyle" bir garanti değil.
 * Bu nesne o iddiayı **kontrol edilebilir** hâle getirir: manifest metninde görünen her şey
 * burada sayılır ve bilinen-inanılan bir listeden değil, **kuraldan** geçer.
 *
 * Denetim üç yapısal iddia kurar; üçü de "reklam eklenmiş bir manifest nasıl görünür"ün
 * doğrudan karşılığıdır:
 *
 * 1. **Tek `Period`.** DASH'te ikinci bir `Period` (ya da `Period@xlink:href` ile dışarıdan
 *    getirilen bir periyot) reklam/paket içeriğini eklemenin standart yoludur. Bizim
 *    manifestimiz tek parçalı tek dosya: tek `Period` olmalı.
 * 2. **Tek `Representation`, tek `BaseURL`.** Seçilen parça neyse manifest onu taşır; ikinci
 *    bir `Representation` "seçilmeyen parça", ikinci bir `BaseURL` "fazla adres" demektir.
 * 3. **Her mutlak adres izinli host'ta.** [ALLOWED_HOSTS] tek yerde durur.
 *
 * ## Nerede çalışıyor
 *
 * Üretim zamanında **değil**, kanıt zamanında: `:data-extractor` birim testi (üretilen
 * gerçek MPD + bozulmuş kopyaları) ve `:canary` (gerçek YouTube'a karşı üretilen MPD).
 * Üretimde fırlatmak bilinçli olarak yok: YouTube bir gün yeni bir host'a geçtiğinde
 * kullanıcının oynatmasını **düşürmek** değil, **release'i durdurmak** istiyoruz. Kırmızı
 * canary = yayınlanmaz (bkz. AGENTS.md, ticket 25 notu).
 */
object DashManifestAudit {

    /**
     * MPD'nin adres verebileceği **tek** host ailesi — `*.googlevideo.com`.
     *
     * Liste tek yerde duruyor ve [DashManifestAuditTest] değerini kilitliyor: buraya bir
     * satır eklemek "küçük bir değişiklik" değil, şu karardır: *manifest artık YouTube'un
     * medya CDN'i dışında bir sunucuya da adres veriyor*. Reklam/izleme eklemenin en kolay
     * yolu tam olarak budur. Genişletmek bilinçli olmalı: karar yazılır (AGENTS.md/ADR),
     * test de o zaman güncellenir.
     */
    val ALLOWED_HOSTS: List<String> = listOf("googlevideo.com")

    /** Metinde geçen her mutlak adres — ayrıştırmadan, kaçışlardan bağımsız ikinci ağ. */
    private val ABSOLUTE_URL = Regex("""https?://[^\s"'<>\\&]+""")

    /**
     * **İçerik adresi sayılmayan** adres taşıyıcıları: namespace bildirimleri ve şema konumu.
     *
     * `xmlns:xlink="http://www.w3.org/1999/xlink"` bir adres değil bir **tanımlayıcıdır**;
     * oradan bayt indirilmez. Bunlar ayıklanmazsa denetim kendi manifestimizde `www.w3.org`
     * görüp yalancı kırmızı verirdi — ve yalancı alarm, alarmın kendisini değersizleştirir.
     * Reklam ise `BaseURL`/`media` üzerinden **indirilir**; o yollar denetimin dışında değil.
     */
    private val NAMESPACE_DECLARATION = Regex("""\sxmlns(:[\w.-]+)?\s*=\s*(?:"[^"]*"|'[^']*')""")
    private val SCHEMA_LOCATION = Regex("""\sxsi:schemaLocation\s*=\s*(?:"[^"]*"|'[^']*')""")

    /** ISO 8601 süre (`PT3M24.545S`). Yalnız bizim ürettiğimiz biçimi değil, D/M/H/S'yi de okur. */
    private val ISO_DURATION =
        Regex("""^P(?:([\d.]+)D)?(?:T(?:([\d.]+)H)?(?:([\d.]+)M)?(?:([\d.]+)S)?)?$""")

    /**
     * Adresi taşıyabilecek **öznitelikler**. `BaseURL` bir eleman (metni okunuyor), bunlar
     * öznitelik: `SegmentTemplate@media`, `SegmentBase/Initialization@sourceURL`,
     * `Period@xlink:href` gibi. Hepsi mutlak olmak zorunda değil; mutlaksa host'u denetlenir.
     */
    private val URL_ATTRIBUTES = listOf("media", "initialization", "sourceURL", "xlink:href", "href", "poster")

    /** Bu host izinli mi? `googlevideo.com` **ve** alt alanları; `googlevideo.com.x.example` değil. */
    fun hostAllowed(host: String): Boolean = ALLOWED_HOSTS.any { allowed ->
        host.equals(allowed, ignoreCase = true) || host.endsWith(".$allowed", ignoreCase = true)
    }

    /** Manifesti denetler; bulguları döndürür. Fırlatmaz — karar çağıranın ([Report.requireClean]). */
    fun audit(manifest: String): Report {
        val document = parse(manifest)
        val problems = LinkedHashSet<String>()

        if (document.documentElement.tagName != "MPD") {
            problems += "kök eleman '${document.documentElement.tagName}', MPD bekleniyordu"
        }

        val periods = count(document, "Period")
        if (periods != 1) {
            problems += "MPD'de $periods Period var, 1 bekleniyordu (ikinci periyot = reklam/dış içerik)"
        }

        val adaptationSets = count(document, "AdaptationSet")
        if (adaptationSets != 1) {
            problems += "MPD'de $adaptationSets AdaptationSet var, 1 bekleniyordu"
        }

        val representations = count(document, "Representation")
        if (representations != 1) {
            problems += "MPD'de $representations Representation var, 1 bekleniyordu (seçilmeyen parça)"
        }

        // `xlink` her yerde yasak: DASH'te dışarıdan içerik getirmenin yolu bu, ve getirilen
        // içeriğin ne olduğunu manifest okunurken göremeyiz — yani denetlenemez.
        xlinkProblems(document).forEach { problems += it }

        val baseUrls = baseUrlsOf(document)
        if (baseUrls.size != 1) {
            problems += "MPD'de ${baseUrls.size} BaseURL var, 1 bekleniyordu (fazla adres)"
        }

        val hosts = LinkedHashSet<String>()
        for ((where, url) in urlCandidates(document, manifest)) {
            val host = hostOf(url)
            if (host == null) {
                problems += "$where: adres mutlak değil: $url"
                continue
            }
            hosts += host
            if (!hostAllowed(host)) {
                problems += "izinli olmayan host: '$host' ($where) — izinli: ${ALLOWED_HOSTS.joinToString()}"
            }
        }

        return Report(
            periodCount = periods,
            adaptationSetCount = adaptationSets,
            representationCount = representations,
            baseUrls = baseUrls,
            hosts = hosts,
            mediaPresentationDurationMs = mediaPresentationDurationMs(document),
            problems = problems.toList(),
        )
    }

    /**
     * Denetimin sonucu. [problems] boşsa manifest temiz; [requireClean] kırmızıysa **hepsini**
     * tek satırda söyler — kırılma anında "hangi iddia" sorusu kaybolmasın.
     */
    class Report internal constructor(
        val periodCount: Int,
        val adaptationSetCount: Int,
        val representationCount: Int,
        /** Manifestteki `BaseURL` metinleri (kaçışları çözülmüş). Tek olmalı. */
        val baseUrls: List<String>,
        /** Manifestte görülen **tüm** host'lar (izinli olanlar dahil) — kanıt satırı için. */
        val hosts: Set<String>,
        /** `MPD@mediaPresentationDuration`; okunamıyorsa `null`. */
        val mediaPresentationDurationMs: Long?,
        val problems: List<String>,
    ) {
        val baseUrlCount: Int get() = baseUrls.size

        val clean: Boolean get() = problems.isEmpty()

        /** Kırmızıysa fırlatır; yeşilse kendini döndürür (zincirleme kanıt satırı için). */
        fun requireClean(label: String = "DASH manifesti"): Report {
            check(clean) { "$label: reklamsızlık denetimi kırmızı — ${problems.joinToString(" | ")}" }
            return this
        }

        /** İnsan-okur kanıt: `periods=1 reps=1 hosts=rr3---…googlevideo.com`. */
        fun describe(label: String): String = buildString {
            append("$label.periods=$periodCount reps=$representationCount baseUrls=$baseUrlCount ")
            append("$label.hosts=${hosts.joinToString(",").ifEmpty { "-" }} ")
            append("$label.MpdDurationMs=${mediaPresentationDurationMs ?: "-"}")
        }
    }

    // ------------------------------------------------------------------ ayrıştırma

    private fun parse(manifest: String): Document {
        check(manifest.isNotBlank()) { "DASH manifesti boş — denetlenecek bir şey yok" }
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            // Manifest bizim ürettiğimiz metin ama kaynağı ağ: Dış varlık/DTD çözümü kapalı.
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        return factory.newDocumentBuilder()
            .parse(ByteArrayInputStream(manifest.toByteArray(StandardCharsets.UTF_8)))
    }

    private fun count(document: Document, tag: String): Int = document.getElementsByTagName(tag).length

    private fun baseUrlsOf(document: Document): List<String> {
        val nodes = document.getElementsByTagName("BaseURL")
        return (0 until nodes.length).map { (nodes.item(it).textContent ?: "").trim() }
    }

    private fun xlinkProblems(document: Document): List<String> {
        val elements = document.getElementsByTagName("*")
        val problems = LinkedHashSet<String>()
        for (index in 0 until elements.length) {
            val element = elements.item(index) as? org.w3c.dom.Element ?: continue
            for (name in listOf("xlink:href", "href")) {
                if (element.hasAttribute(name)) {
                    problems += "<${element.tagName} $name=\"${element.getAttribute(name)}\"> — dış " +
                        "içerik referansı denetlenemez"
                }
            }
        }
        return problems.toList()
    }

    /**
     * Adresi taşıyabilecek her yer: önce DOM (kaçışlar çözülmüş, tam adres), sonra ham metin
     * (DOM'da tanımadığımız bir yere gömülmüş adres kalmasın). Aynı adres iki kez sayılmaz.
     */
    private fun urlCandidates(document: Document, manifest: String): List<Pair<String, String>> {
        val candidates = LinkedHashMap<String, String>()

        baseUrlsOf(document).forEach { if (it.isNotEmpty()) candidates.putIfAbsent(it, "BaseURL") }

        val elements = document.getElementsByTagName("*")
        for (index in 0 until elements.length) {
            val element = elements.item(index) as? org.w3c.dom.Element ?: continue
            for (name in URL_ATTRIBUTES) {
                if (!element.hasAttribute(name)) continue
                val value = element.getAttribute(name).trim()
                if (value.isEmpty()) continue
                candidates.putIfAbsent(value, "<${element.tagName} $name>")
            }
        }

        ABSOLUTE_URL.findAll(contentText(manifest)).forEach { match ->
            candidates.putIfAbsent(match.value, "manifest metni")
        }

        return candidates.map { (url, where) -> where to url }
    }

    /** Metnin **içerik adresi** taşımayan kısımları ayıklanmış hâli (bkz. [NAMESPACE_DECLARATION]). */
    private fun contentText(manifest: String): String = manifest
        .replace(NAMESPACE_DECLARATION, "")
        .replace(SCHEMA_LOCATION, "")

    /** Adresin host'u; mutlak değilse ya da host yoksa `null`. */
    private fun hostOf(url: String): String? {
        val uri = runCatching { URI.create(url) }.getOrNull() ?: return null
        if (!uri.isAbsolute) return null
        return uri.host?.takeIf { it.isNotBlank() }
    }

    private fun mediaPresentationDurationMs(document: Document): Long? {
        val mpd = document.documentElement
        if (!mpd.hasAttribute("mediaPresentationDuration")) return null
        return parseIsoDurationMs(mpd.getAttribute("mediaPresentationDuration"))
    }

    /** `PT3M24.545S` → 204_545. Bilinmeyen biçimde `null` (uydurma süre yok). */
    fun parseIsoDurationMs(value: String): Long? {
        val match = ISO_DURATION.find(value.trim()) ?: return null
        val days = match.groupValues[1].toDoubleOrNull()
        val hours = match.groupValues[2].toDoubleOrNull()
        val minutes = match.groupValues[3].toDoubleOrNull()
        val seconds = match.groupValues[4].toDoubleOrNull()
        if (days == null && hours == null && minutes == null && seconds == null) return null
        val total = (days ?: 0.0) * 86_400 + (hours ?: 0.0) * 3_600 +
            (minutes ?: 0.0) * 60 + (seconds ?: 0.0)
        return (total * 1000).toLong()
    }
}
