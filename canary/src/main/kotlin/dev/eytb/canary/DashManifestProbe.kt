package dev.eytb.canary

import dev.eytb.gate.ByteRange
import dev.eytb.gate.StreamTrack
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.time.Duration
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Üretilen DASH manifestini **Media3'ün okuyacağı gibi** çözer ve ilk medya segmentine
 * kadar takip eder.
 *
 * "MPD metni boş değil" demek yetmez. Media3 `DashMediaSource` şu sırayı işletir
 * (`docs/research/ticket-07-playback.md` §1.3):
 *
 * 1. MPD'yi XML olarak ayrıştırır → `Period` → `AdaptationSet` → `Representation`.
 * 2. `Representation`'ın `<BaseURL>`'ünü manifestin taban URI'sine göre çözer; bizim
 *    üretici mutlak URL yazdığı için sonuç akışın kendi adresidir.
 * 3. `SegmentBase@indexRange` için **Range isteği** atıp `sidx` kutusunu alır; segment
 *    sınırlarını oradan çıkarır.
 * 4. `Initialization@range` ve ardından medya segmentlerini yine byte aralığıyla ister.
 *
 * Eğer aralıklardan biri yanlışsa (ya da URL aralık isteğine 206 yerine 200/403 dönerse)
 * oynatma ilk kareyi göstermeden düşer — bu yüzden canary her üç isteği de gerçekten atar.
 * `SegmentBase`'li bir manifestte "segment URL'si" ayrı bir adres değildir: `<BaseURL>`
 * tabandır, segmentin kendisi o dosya içindeki bir byte aralığıdır. Bu yüzden aşağıda
 * "ilk medya segmenti" = (BaseURL, sidx'ten çıkan aralık) çiftidir.
 */
internal object DashManifestProbe {

    /** Manifest metni küçük olmalı; sınırsız bir yanıt ayrıştırıcıya girmesin. */
    private const val MAX_MANIFEST_BYTES = 64 * 1024

    private val client: HttpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(20))
        .build()

    /**
     * Manifesti doğrular ve insan-okur kanıt satırı döndürür.
     * Herhangi bir iddia tutmazsa `IllegalStateException` fırlatır (canary kırmızı olur).
     */
    fun verify(label: String, manifest: String, track: StreamTrack): String {
        val manifestBytes = manifest.toByteArray(StandardCharsets.UTF_8)
        check(manifestBytes.isNotEmpty()) { "$label: DASH manifesti boş" }
        check(manifestBytes.size <= MAX_MANIFEST_BYTES) {
            "$label: manifest ${manifestBytes.size}B, beklenen üst sınır ${MAX_MANIFEST_BYTES}B"
        }

        val representation = parseManifest(manifest, label)

        // Media3 `Representation@id`/`@bandwidth`/`AdaptationSet@mimeType` ile ne oynattığını
        // bilir. Bu alanların DTO ile aynı olması, StreamTrack'in doğru alanları taşıdığının
        // kanıtı: manifest tek geçişte DTO'dan değil extractor'ın ItagItem'ından üretiliyor.
        val adaptationSet = representation.parentNode as Element
        check(adaptationSet.getAttribute("mimeType") == track.mimeType) {
            "$label: AdaptationSet@mimeType='${adaptationSet.getAttribute("mimeType")}', " +
                "DTO '${track.mimeType}'"
        }
        check(representation.getAttribute("id") == track.itag.toString()) {
            "$label: Representation@id='${representation.getAttribute("id")}', itag=${track.itag}"
        }
        check(representation.getAttribute("bandwidth") == track.bitrate.toString()) {
            "$label: Representation@bandwidth='${representation.getAttribute("bandwidth")}', " +
                "DTO ${track.bitrate}"
        }

        // 2) BaseURL → mutlak medya adresi (Media3 `UriUtil.resolve` ile aynı sonuç).
        val baseUrl = singleDescendant(representation, "BaseURL").textContent.trim()
        check(baseUrl == track.url) { "$label: BaseURL akış adresiyle aynı değil" }
        val mediaUri = URI.create(baseUrl)
        check(mediaUri.isAbsolute && !mediaUri.host.isNullOrEmpty()) {
            "$label: BaseURL mutlak değil: $baseUrl"
        }

        // 3) SegmentBase + Initialization. Üretici `SegmentTemplate`/`SegmentList` değil
        //    `SegmentBase` yazıyor (progressive = aralıkla sunulan tek dosya); bu yüzden
        //    aranan eleman o.
        val segmentBase = singleDescendant(representation, "SegmentBase")
        val indexRange = parseRange(segmentBase.getAttribute("indexRange"), "$label indexRange")
        val initRange = parseRange(
            singleDescendant(segmentBase, "Initialization").getAttribute("range"),
            "$label init range",
        )
        check(indexRange == track.indexRange) {
            "$label: manifest indexRange=$indexRange, DTO ${track.indexRange}"
        }
        check(initRange == track.initRange) {
            "$label: manifest init range=$initRange, DTO ${track.initRange}"
        }

        // 3a) Media3'ün ilk isteği: index aralığı.
        val indexFetch = rangedGet(mediaUri, indexRange)
        requirePartialContent(label, "index", indexRange, indexFetch)

        // **WebM/Matroska** (VP9/Opus, kodek önceliği ADR-0035): SegmentBase index'i ISO
        // `sidx` değil EBML `Cues` elemanıdır. Media3 WebM'de init+index'i birlikte
        // MatroskaExtractor'a verip ChunkIndex çıkarır; burada Cues'tan ilk Cluster
        // konumunu okuyup gerçekten Cluster baytı geldiğini doğruluyoruz.
        if (track.mimeType.lowercase().contains("webm")) {
            return verifyWebm(label, manifestBytes.size, representation, track, mediaUri, initRange, indexRange, indexFetch)
        }

        val segmentIndex = SegmentIndex.parse(indexFetch.body)

        // 3b) sidx'ten ilk medya segmentinin byte aralığı.
        val firstSegment = segmentIndex.firstMediaRange(indexStart = indexRange.start)
        check(firstSegment.start > indexRange.endInclusive) {
            "$label: ilk segment (${firstSegment.start}) indeksin içinde kalıyor ($indexRange)"
        }

        // 4) Initialization ve ilk medya segmenti: gerçekten bayt geliyor mu?
        val initFetch = rangedGet(mediaUri, initRange)
        requirePartialContent(label, "init", initRange, initFetch)
        val initBox = boxType(initFetch.body)

        val segmentFetch = rangedGet(mediaUri, firstSegment)
        requirePartialContent(label, "segment", firstSegment, segmentFetch)
        val segmentBox = boxType(segmentFetch.body)

        return buildString {
            append("$label.Manifest=${manifestBytes.size}B ")
            append("$label.Rep=${representation.getAttribute("id")} ")
            append("$label.SegmentBase=$indexRange ")
            append("$label.Init=$initRange($initBox) ")
            append("$label.SidxRefs=${segmentIndex.referenceCount} ")
            append("$label.SegmentURL=${firstSegment.start}-${firstSegment.endInclusive} ")
            append("$label.Index=${indexFetch.status}/${indexFetch.body.size}B ")
            append("$label.InitFetch=${initFetch.status}/${initFetch.body.size}B ")
            append("$label.SegmentFetch=${segmentFetch.status}/${segmentFetch.body.size}B($segmentBox) ")
            append("$label.ManifestHost=${mediaUri.host} ")
            append("$label.SegmentHost=${segmentFetch.uri.host}")
        }
    }

    /** WebM `Cues` (EBML) yolunu doğrular: EBML başlık + Cues + ilk Cluster baytları. */
    private fun verifyWebm(
        label: String,
        manifestBytes: Int,
        representation: Element,
        track: StreamTrack,
        mediaUri: URI,
        initRange: ByteRange,
        indexRange: ByteRange,
        indexFetch: Fetch,
    ): String {
        val initFetch = rangedGet(mediaUri, initRange)
        requirePartialContent(label, "init", initRange, initFetch)
        val initBody = initFetch.body
        check(initBody.size >= 4 && initBody[0] == 0x1A.toByte() && initBody[1] == 0x45.toByte() &&
            initBody[2] == 0xDF.toByte() && initBody[3] == 0xA3.toByte()) {
            "$label: WebM init 'EBML' (1a45dfa3) ile başlamıyor"
        }

        val segmentDataStart = webmSegmentDataStart(initBody)
        val clusterOffset = webmFirstCueClusterPosition(indexFetch.body)
        val firstCluster = segmentDataStart.toLong() + clusterOffset
        check(firstCluster > indexRange.endInclusive) {
            "$label: WebM ilk Cluster ($firstCluster) indeksin içinde kalıyor ($indexRange)"
        }
        val firstRange = ByteRange(firstCluster, firstCluster + 63)
        val clusterFetch = rangedGet(mediaUri, firstRange)
        requirePartialContent(label, "segment", firstRange, clusterFetch)
        val head = clusterFetch.body
        check(head.size >= 4 && head[0] == 0x1F.toByte() && head[1] == 0x43.toByte() &&
            head[2] == 0xB6.toByte() && head[3] == 0x75.toByte()) {
            "$label: WebM ilk Cluster (1f43b675) ile başlamıyor"
        }

        return buildString {
            append("$label.Manifest=${manifestBytes}B ")
            append("$label.Rep=${representation.getAttribute("id")} ")
            append("$label.SegmentBase=$indexRange ")
            append("$label.Init=$initRange(ebml) ")
            append("$label.Cues=${indexRange.start}-${indexRange.endInclusive} ")
            append("$label.SegmentURL=${firstRange.start}-${firstRange.endInclusive} ")
            append("$label.Index=${indexFetch.status}/${indexFetch.body.size}B ")
            append("$label.InitFetch=${initFetch.status}/${initFetch.body.size}B ")
            append("$label.SegmentFetch=${clusterFetch.status}/${clusterFetch.body.size}B(cluster) ")
            append("$label.ManifestHost=${mediaUri.host} ")
            append("$label.SegmentHost=${clusterFetch.uri.host}")
        }
    }

    /** EBML başlık + Segment başlığını okuyup Segment verisinin başladığı konumu döndürür. */
    private fun webmSegmentDataStart(init: ByteArray): Int {
        var pos = 0
        val (headerId, afterHeaderId) = readEbmlId(init, pos, "EBML")
        check(headerId == 0x1A45DFA3L) { "WebM: EBML başlık kimliği beklenmedik: $headerId" }
        val (headerSize, afterHeaderSize) = readEbmlSize(init, afterHeaderId, "EBML")
        val afterHeader = afterHeaderSize + headerSize.toInt()
        check(afterHeader <= init.size) { "WebM: EBML başlığı init aralığına sığmıyor" }
        pos = afterHeader
        val (segmentId, afterSegmentId) = readEbmlId(init, pos, "Segment")
        check(segmentId == 0x18538067L) { "WebM: Segment kimliği beklenmedik: $segmentId" }
        val (_, afterSegmentSize) = readEbmlSize(init, afterSegmentId, "Segment")
        return afterSegmentSize
    }

    /** Cues içindeki ilk CuePoint/CueTrackPositions'tan `CueClusterPosition` (F1) değeri. */
    private fun webmFirstCueClusterPosition(cues: ByteArray): Long {
        val (cuesId, p1) = readEbmlId(cues, 0, "Cues")
        check(cuesId == 0x1C53BB6BL) { "WebM: index aralığı Cues (1c53bb6b) değil" }
        val (cuesSize, cuesStart) = readEbmlSize(cues, p1, "Cues")
        val cuesEnd = (cuesStart + cuesSize.toInt()).coerceAtMost(cues.size)
        var pos = cuesStart
        while (pos < cuesEnd) {
            val (id, afterId) = readEbmlId(cues, pos, "Cues child")
            val (size, start) = readEbmlSize(cues, afterId, "Cues child")
            val end = (start + size.toInt()).coerceAtMost(cuesEnd)
            if (id == 0xBBL) { // CuePoint
                var cp = start
                while (cp < end) {
                    val (cid, cAfterId) = readEbmlId(cues, cp, "CuePoint child")
                    val (csize, cStart) = readEbmlSize(cues, cAfterId, "CuePoint child")
                    val cEnd = (cStart + csize.toInt()).coerceAtMost(end)
                    if (cid == 0xB7L) { // CueTrackPositions
                        var tp = cStart
                        while (tp < cEnd) {
                            val (tid, tAfterId) = readEbmlId(cues, tp, "CueTrackPositions child")
                            val (tsize, tStart) = readEbmlSize(cues, tAfterId, "CueTrackPositions child")
                            val tEnd = (tStart + tsize.toInt()).coerceAtMost(cEnd)
                            if (tid == 0xF1L) return readUnsigned(cues, tStart, tsize.toInt())
                            tp = tEnd
                        }
                    }
                    cp = cEnd
                }
            }
            pos = end
        }
        throw IllegalStateException("WebM Cues içinde CueClusterPosition (F1) yok")
    }

    /** EBML eleman kimliği (1–4 bayt, işaret bitleri korunur). */
    private fun readEbmlId(data: ByteArray, start: Int, what: String): Pair<Long, Int> {
        check(start < data.size) { "WebM: $what beklenirken veri bitti" }
        val first = data[start].toInt() and 0xFF
        val width = when {
            first and 0x80 != 0 -> 1
            first and 0x40 != 0 -> 2
            first and 0x20 != 0 -> 3
            first and 0x10 != 0 -> 4
            else -> throw IllegalStateException("WebM: $what geçersiz kimlik baytı")
        }
        check(start + width <= data.size) { "WebM: $what kimliği kesik" }
        var value = 0L
        repeat(width) { value = (value shl 8) or (data[start + it].toLong() and 0xFF) }
        return value to start + width
    }

    /** EBML boyut VINT'i; (değer, veri başlangıcı). */
    private fun readEbmlSize(data: ByteArray, start: Int, what: String): Pair<Long, Int> {
        check(start < data.size) { "WebM: $what boyutu beklenirken veri bitti" }
        val first = data[start].toInt() and 0xFF
        val width = when {
            first and 0x80 != 0 -> 1
            first and 0x40 != 0 -> 2
            first and 0x20 != 0 -> 3
            first and 0x10 != 0 -> 4
            first and 0x08 != 0 -> 5
            first and 0x04 != 0 -> 6
            first and 0x02 != 0 -> 7
            first and 0x01 != 0 -> 8
            else -> throw IllegalStateException("WebM: $what geçersiz boyut baytı")
        }
        check(start + width <= data.size) { "WebM: $what boyutu kesik" }
        val mask = (1 shl (8 - width)) - 1
        var value = (first and mask).toLong()
        for (i in 1 until width) value = (value shl 8) or (data[start + i].toLong() and 0xFF)
        return value to start + width
    }

    private fun readUnsigned(data: ByteArray, start: Int, size: Int): Long {
        check(size in 1..8 && start + size <= data.size) { "WebM: CueClusterPosition boyutu geçersiz" }
        var value = 0L
        repeat(size) { value = (value shl 8) or (data[start + it].toLong() and 0xFF) }
        return value
    }

    // ------------------------------------------------------------------ XML

    private fun parseManifest(manifest: String, label: String): Element {
        val doc: Document = newDocumentBuilder().parse(
            ByteArrayInputStream(manifest.toByteArray(StandardCharsets.UTF_8)),
        )
        val mpd = doc.documentElement
        check(mpd.tagName == "MPD") { "$label: kök eleman '${mpd.tagName}', MPD bekleniyordu" }

        val representations = doc.getElementsByTagName("Representation")
        check(representations.length == 1) {
            "$label: tek Representation bekleniyordu, ${representations.length} bulundu"
        }
        return representations.item(0) as Element
    }

    private fun newDocumentBuilder() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        isExpandEntityReferences = false
        // Manifest bizim ürettiğimiz metin ama yine de dış varlık/DTD çözümü kapalı olsun:
        // bu sunucudan gelen bir belge ve ayrıştırıcı bir saldırı yüzeyi olmamalı.
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    }.newDocumentBuilder()

    private fun singleDescendant(parent: Element, name: String): Element {
        val nodes = parent.getElementsByTagName(name)
        check(nodes.length >= 1) { "'$name' elemanı yok" }
        return nodes.item(0) as Element
    }

    /** `"739-806"` → `ByteRange(739, 806)`; DASH ve HTTP `Range` aynı, iki uç dahil. */
    private fun parseRange(value: String, what: String): ByteRange {
        check(value.isNotEmpty()) { "$what özniteliği yok" }
        val parts = value.split('-')
        check(parts.size == 2) { "$what biçimi beklenmedik: $value" }
        return ByteRange(parts[0].toLong(), parts[1].toLong())
    }

    // ------------------------------------------------------------------ HTTP

    private class Fetch(val status: Int, val body: ByteArray, val uri: URI)

    /**
     * Byte aralığı isteği. `media3-datasource`'in `DefaultHttpDataSource`'i gibi `Range`
     * başlığı yazar; 206 dışındaki her yanıt oynatmayı düşürür, bu yüzden burada da öyle.
     */
    private fun rangedGet(uri: URI, range: ByteRange): Fetch {
        val request = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(30))
            .header("Range", range.toHttpRangeHeader())
            .GET()
            .build()

        var response: HttpResponse<ByteArray>? = null
        var attempt = 0
        while (response == null) {
            attempt++
            try {
                response = client.send(request, HttpResponse.BodyHandlers.ofByteArray())
            } catch (e: HttpTimeoutException) {
                if (attempt >= 2) throw e
            }
        }
        return Fetch(response.statusCode(), response.body(), response.uri())
    }

    private fun requirePartialContent(label: String, what: String, range: ByteRange, fetch: Fetch) {
        check(fetch.status == 206) {
            "$label: $what aralığı ($range) HTTP ${fetch.status} döndü, 206 bekleniyordu"
        }
        check(fetch.body.isNotEmpty()) { "$label: $what aralığı ($range) boş gövde döndü" }
        check(fetch.body.size.toLong() <= range.length) {
            "$label: $what gövdesi ${fetch.body.size}B, istenen aralık ${range.length}B"
        }
    }

    /** İlk kutunun 4 harflik tipi (`ftyp`, `moof`, `sidx`, …) — gövde gerçekten MP4 mü? */
    private fun boxType(body: ByteArray): String {
        if (body.size < 8) return "?"
        val type = String(body, 4, 4, StandardCharsets.ISO_8859_1)
        return if (type.all { it.code in 0x20..0x7e }) type else "?"
    }
}

/**
 * `sidx` kutusunun (ISO/IEC 14496-12 §8.16.3) asgari okuyucusu.
 *
 * Media3'ün `DashUtil.parseChunkIndex`'i tam olarak bunu yapar: `SegmentBase@indexRange`
 * ile alınan kutudan alt-parça sayısını, her birinin boyunu ve `first_offset`'i okur.
 * Biz yalnızca ilk **medya** referansının başlangıcını ve boyunu gerektiriyoruz; ama
 * referans sayısını da rapor ediyoruz çünkü 0 ise manifest oynatılamaz demektir.
 */
internal class SegmentIndex private constructor(
    private val boxSize: Long,
    private val firstOffset: Long,
    private val references: List<Reference>,
) {

    private class Reference(val type: Int, val size: Long)

    val referenceCount: Int get() = references.size

    /**
     * İlk medya alt-parçasının dosya içi byte aralığı.
     *
     * `indexStart` dosyadaki sidx'in başlangıcıdır; alt-parçalar `sidx`'in **bitiminden**
     * `first_offset` kadar sonra başlar (spec §8.16.3.3). Yani ofset mutlak: dosyanın
     * başından sayılır, isteğin başından değil.
     */
    fun firstMediaRange(indexStart: Long): ByteRange {
        var offset = indexStart + boxSize + firstOffset
        for (reference in references) {
            if (reference.type == MEDIA) return ByteRange(offset, offset + reference.size - 1)
            offset += reference.size
        }
        throw IllegalStateException("sidx hiç medya referansı içermiyor")
    }

    companion object {
        private const val MEDIA = 0

        fun parse(data: ByteArray): SegmentIndex {
            check(data.size >= 32) { "sidx çok kısa: ${data.size}B" }
            val buffer = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)

            var size = buffer.getInt(0).toLong() and 0xFFFFFFFFL
            val type = String(data, 4, 4, StandardCharsets.ISO_8859_1)
            check(type == "sidx") { "indeks aralığı 'sidx' değil, '$type' ile başlıyor" }

            var position: Int
            if (size == 1L) {
                // 64-bit largesize: 8 bayt, tipin hemen ardından.
                size = buffer.getLong(8)
                position = 16
            } else {
                check(size in 32..data.size.toLong()) { "sidx boyutu tutarsız: $size (${data.size}B)" }
                position = 8
            }

            val version = data[position].toInt()
            position += 4 // version + flags
            position += 4 // reference_ID
            position += 4 // timescale

            position += if (version == 0) 4 else 8 // earliest_presentation_time
            val firstOffset = if (version == 0) {
                buffer.getInt(position).toLong() and 0xFFFFFFFFL
            } else {
                buffer.getLong(position)
            }
            position += if (version == 0) 4 else 8

            position += 2 // reserved
            val count = buffer.getShort(position).toInt() and 0xFFFF
            position += 2

            check(count > 0) { "sidx referans sayısı 0 — segment sınırları bilinemez" }
            check(position + count * 12 <= data.size) {
                "sidx $count referans bildiriyor ama ${data.size}B veri var"
            }

            val references = ArrayList<Reference>(count)
            repeat(count) {
                val word = buffer.getInt(position).toLong() and 0xFFFFFFFFL
                val referenceType = (word ushr 31).toInt()
                val referenceSize = word and 0x7FFFFFFFL
                check(referenceSize > 0) { "sidx referansı ${referenceSize}B — geçersiz" }
                references += Reference(referenceType, referenceSize)
                position += 12 // referenced_size + subsegment_duration + SAP
            }

            return SegmentIndex(size, firstOffset, references)
        }
    }
}
