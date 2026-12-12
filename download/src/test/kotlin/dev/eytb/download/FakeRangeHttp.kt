package dev.eytb.download

import dev.eytb.gate.ByteRange
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Sahte bir aralık sunucusu — JVM testlerinin ağ seam'i.
 *
 * Gerçek bir googlevideo yanıtını taklit eder: `206` + `Content-Range`, `200` (Range
 * yok sayılıyor), `403` (URL ömrü bitti), kopan bağlantı. Her istek kaydedilir, böylece
 * "kaldığı yerden devam etti" iddiası **hangi `Range` başlığının gittiğine** bakılarak
 * kanıtlanır — sadece sonucun doğruluğuna değil.
 */
class FakeRangeHttp(
    private val payload: ByteArray,
    /** `false` → sunucu `Range`'i yok sayıyor, `200` + tam gövde dönüyor. */
    var honorRange: Boolean = true,
) : RangeHttp {

    data class Call(val url: String, val range: ByteRange)

    val calls = mutableListOf<Call>()

    /** Kaçıncı istekten **sonra** `403` dönülecek (0 = hemen). `null` = hiç. */
    var forbiddenBefore: Int? = null

    /** Kaçıncı istekten **sonra** bağlantı kopacak (`IOException`). `null` = hiç. */
    var dropBefore: Int? = null

    /** Her istekten sonra çağrılır: testler iptal bayrağını buradan çevirir. */
    var onCall: ((Int) -> Unit)? = null

    override fun get(url: String, range: ByteRange): RangeHttpResponse {
        calls += Call(url, range)
        val index = calls.size

        // "Önce 403": refresh yolunu sınamak için ilk istek(ler) reddedilir.
        if (forbiddenBefore != null && index <= forbiddenBefore!!) {
            return RangeHttpResponse(
                status = 403,
                contentRange = null,
                contentLength = 0,
                body = ByteArrayInputStream(ByteArray(0)),
            )
        }
        if (dropBefore != null && index == dropBefore) {
            throw IOException("bağlantı koptu (sahte)")
        }

        onCall?.invoke(index)

        if (!honorRange) {
            return RangeHttpResponse(
                status = 200,
                contentRange = null,
                contentLength = payload.size.toLong(),
                body = ByteArrayInputStream(payload),
            )
        }

        // Gerçek sunucu gibi: aralık dosyanın dışındaysa `416` + `Content-Range: bytes */N`.
        // (Tamamlanmış bir dosyanın bir kez daha istenmesi tam bu yanıtı alır.)
        if (honorRange && range.start >= payload.size) {
            return RangeHttpResponse(
                status = 416,
                contentRange = ContentRange(-1, -1, payload.size.toLong()),
                contentLength = 0,
                body = ByteArrayInputStream(ByteArray(0)),
            )
        }

        require(range.start < payload.size) { "sahte sunucu: aralık dosya dışında (${range})" }
        val end = minOf(range.endInclusive, payload.size - 1L)
        val slice = payload.copyOfRange(range.start.toInt(), end.toInt() + 1)
        return RangeHttpResponse(
            status = 206,
            contentRange = ContentRange(range.start, end, payload.size.toLong()),
            contentLength = slice.size.toLong(),
            body = ByteArrayInputStream(slice),
        )
    }
}

/**
 * Gerçek yapıda bir fragmented MP4 tohumu: `ftyp` (brand `dash`) + `moov` + `sidx` + dolgu.
 *
 * Ölçülen gerçek akışlarla aynı kutu dizisi (ticket-07 §1.1). İndiricinin konteyner
 * kontrolleri tam olarak bu üç kutuya bakıyor, yani testler üretim yolunu sınıyor.
 */
class FakeMp4(totalBytes: Int = 64 * 1024) {

    /** `ByteRange(0, initEnd)` — ilk yanıtın konteyner kanıtını taşıyan aralık. */
    val initRange: ByteRange

    /** `ByteRange(initEnd+1, sidxEnd)` */
    val indexRange: ByteRange

    val bytes: ByteArray

    init {
        val ftyp = box("ftyp", "dash".toByteArray() + ByteArray(12))
        val moov = box("moov", ByteArray(16))
        val sidx = box("sidx", ByteArray(24))

        val init = ftyp + moov
        require(totalBytes > init.size + sidx.size) { "toplam boyut kutulara yetmiyor" }

        initRange = ByteRange(0, init.size - 1L)
        indexRange = ByteRange(init.size.toLong(), (init.size + sidx.size - 1).toLong())

        // Kalanı doldur: gerçek dosyalarda `moof`/`mdat` çiftleri var; burada tek doku yeter.
        val rest = ByteArray(totalBytes - init.size - sidx.size) { (it % 251).toByte() }
        val out = ByteArrayOutputStream()
        out.write(init)
        out.write(sidx)
        out.write(rest)
        bytes = out.toByteArray()
    }

    private fun box(type: String, body: ByteArray): ByteArray {
        val size = 8 + body.size
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf((size ushr 24).toByte(), (size ushr 16).toByte(), (size ushr 8).toByte(), size.toByte()))
        out.write(type.toByteArray(Charsets.ISO_8859_1))
        out.write(body)
        return out.toByteArray()
    }
}
