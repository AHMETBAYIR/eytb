package dev.eytb.download

import dev.eytb.gate.ByteRange

/**
 * HTTP `Content-Range` başlığının ayrıştırılmış hâli: `Content-Range: bytes 0-738/433081`.
 *
 * Var olma sebebi: **toplam dosya boyutu hiçbir yerde hazır gelmiyor.** `StreamTrack`
 * yalnızca `initRange` ve `indexRange` taşıyor (`:gate` DTO'su, ticket 07); dosyanın
 * tamamının kaç bayt olduğunu sunucu söylüyor. Ayrı bir `HEAD` isteği atmıyoruz: ilk
 * `Range` yanıtı zaten `Content-Range` ile toplamı veriyor, yani boyut öğrenmek için
 * harcanan istek **sıfır** (docs/research/ticket-09-10-downloads.md §2.3).
 *
 * `total = -1` "sunucu boyutu bilmiyor" demektir (`bytes 0-1023/toplam-yok`); bu durumda
 * indirme sınırsız akışa düşer ama yine de ilerleme raporlanır.
 */
data class ContentRange(val first: Long, val last: Long, val total: Long) {

    val length: Long get() = last - first + 1

    companion object {
        /** `bytes=` değil `bytes ` (RFC 9110 tek boşluk ister); toleranslı ayrıştırıyoruz. */
        private val RANGE = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)

        /** `bytes *\/433081` — "istenen aralık dosyanın dışında" (HTTP 416). Toplam yine değerli. */
        private val UNSATISFIED = Regex("""bytes\s+\*/(\d+|\*)""", RegexOption.IGNORE_CASE)

        /**
         * `null` = başlık yok ya da anlaşılmıyor. Anlaşılmayan bir başlık **hata değil**:
         * sunucu `Range`'i yok sayıp 200 döndürdüğünde de bu başlık gelmez, indirici o
         * durumda baştan başlar (bkz. [RangeDownloader]).
         */
        fun parse(header: String?): ContentRange? {
            val value = header?.trim().orEmpty()
            if (value.isEmpty()) return null

            RANGE.matchEntire(value)?.let { match ->
                val first = match.groupValues[1].toLongOrNull() ?: return null
                val last = match.groupValues[2].toLongOrNull() ?: return null
                val total = match.groupValues[3].let { if (it == "*") -1L else it.toLongOrNull() ?: return null }
                if (last < first) return null
                return ContentRange(first, last, total)
            }

            UNSATISFIED.matchEntire(value)?.let { match ->
                val total = match.groupValues[1].let { if (it == "*") -1L else it.toLongOrNull() ?: return null }
                return ContentRange(-1, -1, total)
            }

            return null
        }
    }
}

/**
 * Bir parçanın indirme sırası — saf aritmetik, dosya ve ağ yok.
 *
 * ## Neden `initRange`/`indexRange` ile başlıyoruz
 *
 * İki aralık da `StreamTrack`'te zorunlu (`:gate`), ve indiricinin onları **gerçekten**
 * kullanması üç işi birden yapıyor:
 *
 * 1. **`Range` desteğini kanıtlar.** İlk istek `Range: bytes=0-738`; yanıt `206` değilse
 *    sunucu aralık sunmuyordur ve devam ettirme (resume) tasarımı baştan çürük demektir —
 *    bunu 200 MB indirdikten sonra değil, ilk 739 baytta öğreniyoruz.
 * 2. **Toplam boyutu verir.** `Content-Range: bytes 0-738/433081` → `total`.
 * 3. **Konteyner kimliğini verir.** `ftyp` markası ve hemen ardından `sidx` kutusu; mux
 *    aşamasına "elimizde fragmented MP4 var mı" sorusunun cevabı bu iki aralıkta duruyor.
 *    Bu kontrol başarısızsa dosya hiç mux'a gitmez.
 *
 * `initRange` ve `indexRange` YouTube'un fMP4'ünde **bitişiktir** (`init=0-738`,
 * `index=739-806`; ticket-07 §1.1), yani istekleri sıralı yapmak dosyayı baştan sona
 * yazmaya devam ediyor — sıçramalı (sparse) bir dosya makinesi kurmaya gerek yok.
 */
object RangePlan {

    /**
     * 512 KB: LibreTube'un parça boyutu (`RawByteStreamDownloadProvider.kt:107`).
     * Küçük parça = daha çok istek ve daha çok TLS el sıkışması; büyük parça = iptal
     * ve ilerleme geri bildirimi gecikir. 512 KB ikisinin arasında kalıyor.
     *
     * **yt-dlp'den almadığımız şey:** yt-dlp her istekte parça boyutunu ±%5 rastgele
     * seçiyor (`yt_dlp/downloader/http.py:47-50` ve `:71-72`, `random.randint(chunk*0.95,
     * chunk)`). Amacı hız değil, parmak izi kırmak (sunucu tarafında örüntü tanımayı
     * zorlaştırmak). Bizde bu gerekmiyor — googlevideo istekleri extractor'ın istemci
     * başlıklarıyla gidiyor — ve testlerde `/` determinizmi bozardı. Sabit boyut korunuyor.
     */
    const val CHUNK_BYTES: Int = 512 * 1024

    /**
     * Diskte `position` bayt varken istenecek **sıradaki** aralık.
     *
     * `total <= 0` = dosya boyutu henüz bilinmiyor. Bu durumda üst sınır yok sayılır:
     * ilk istek zaten [ByteRange] sınırlı (`initRange`), ve yanıtı boyutu getirir.
     *
     * `null` = indirilecek bir şey kalmadı.
     */
    fun next(
        position: Long,
        init: ByteRange,
        index: ByteRange,
        total: Long,
        chunk: Int = CHUNK_BYTES,
    ): ByteRange? {
        require(chunk > 0) { "parça boyutu pozitif olmalı: $chunk" }
        require(position >= 0) { "konum negatif: $position" }
        if (total > 0 && position >= total) return null

        val limit = if (total > 0) total - 1 else Long.MAX_VALUE

        // 1) Başlatma segmenti (`ftyp`+`moov`): bir bütün olarak, parçalanmadan.
        if (position <= init.endInclusive) {
            return ByteRange(position, minOf(init.endInclusive, limit))
        }

        // 2) İndeks (`sidx`): o da bir bütün olarak.
        if (position <= index.endInclusive) {
            return ByteRange(position, minOf(index.endInclusive, limit))
        }

        // 3) Geri kalanı: sabit boyutlu parçalar.
        return ByteRange(position, minOf(position + chunk - 1, limit))
    }

    /** Sabit parçalara bölünmüş tam liste — testler ve "kaç istek" hesabı için. */
    fun chunks(total: Long, chunk: Int = CHUNK_BYTES): List<ByteRange> {
        require(chunk > 0)
        if (total <= 0) return emptyList()
        val out = ArrayList<ByteRange>((total / chunk + 1).toInt())
        var position = 0L
        while (position < total) {
            out += ByteRange(position, minOf(position + chunk - 1, total - 1))
            position = minOf(position + chunk, total)
        }
        return out
    }

    /**
     * Aralıklar bu dosya için **anlamlı** mı? İndirme başlamadan önce sorulur.
     *
     * Bilinen dosya boyutu (`total`) gerekiyor; bu yüzden ilk isteften sonra çağrılır.
     * Kural: `init` dosyanın başından başlamalı ve `index` ondan sonra gelmeli; ikisi de
     * dosyanın içinde kalmalı. Aksi hâlde `:gate` DTO'su ile sunucunun dosyası
     * uyuşmuyor demektir (bayat extraction, karışmış itag) — fail-closed.
     */
    fun isPlausible(init: ByteRange, index: ByteRange, total: Long): Boolean {
        if (total <= 0) return false
        if (init.start != 0L) return false
        if (init.endInclusive >= total) return false
        if (index.start <= init.endInclusive) return false
        if (index.endInclusive >= total) return false
        return true
    }
}

/**
 * MP4 kutu tanıma — bayt dizisi üzerinde, saf.
 *
 * Mux'a girmeden önce "bu gerçekten fragmented MP4 mü" sorusunun cevabı. Ölçüm
 * (ticket-07 §1.1): YouTube akışları `ftyp brand=dash` + `moov` + `sidx` + `moof/mdat`.
 * `Transformer`'ın `FragmentedMp4Extractor`'ı markayı değil `mvex`/`moof` varlığını
 * sniff ediyor, ama marka bizim için **teşhis** bilgisi: yanlış parça (webm, ses yerine
 * video) indirdiğimizi burada, 200 MB'lık mux denemesinden önce görürüz.
 */
/**
 * WebM/Matroska (EBML) tanıma — **MP4 değil** demek "bozuk" demek değil (ADR-0010).
 *
 * Eski hat mux hedefi MP4 olduğu için `ftyp` istiyordu; artık indirme bir iz demetidir ve
 * webm de geçerli bir izdir. Tek aradığımız şey **konteyner imzası**: EBML başlık kimliği
 * `0x1A 0x45 0xDF 0xA3` (Matroska/WebM belgelerinin ilk dört baytı). Yanlış içerik (HTML
 * hata sayfası, ses yerine video) burada, indirme bittikten sonra ve oynatmadan **önce**
 * yakalanır.
 */
object EbmlSniff {

    /** Matroska/WebM başlık kimliği. */
    fun isEbml(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x1A.toByte() &&
            bytes[1] == 0x45.toByte() &&
            bytes[2] == 0xDF.toByte() &&
            bytes[3] == 0xA3.toByte()
}

object Mp4Sniff {

    /** `ftyp` kutusundaki major brand (`dash`, `iso6`, `mp41` …); kutu yoksa `null`. */
    fun brand(bytes: ByteArray): String? {
        if (bytes.size < 12) return null
        if (!bytes.ascii(4, 4).equals("ftyp")) return null
        return bytes.ascii(8, 4).ifEmpty { null }
    }

    /**
     * `initRange` sonrası okunan baytlar `moov` içeriyor mu? `ftyp`+`moov` dışında bir şey
     * geliyorsa (ör. sunucu HTML hata sayfası döndürdü) burada yakalanır.
     */
    fun hasMoov(bytes: ByteArray): Boolean = bytes.indexOfAscii("moov") >= 0

    /** `indexRange` ile istenen baytlar gerçekten `sidx` kutusuyla başlıyor mu? */
    fun startsWithSidx(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        return bytes.ascii(4, 4).equals("sidx")
    }

    private fun ByteArray.ascii(offset: Int, length: Int): String {
        if (offset + length > size) return ""
        return String(this, offset, length, Charsets.ISO_8859_1)
    }

    private fun ByteArray.indexOfAscii(needle: String): Int {
        val pattern = needle.toByteArray(Charsets.ISO_8859_1)
        if (pattern.isEmpty() || size < pattern.size) return -1
        outer@ for (i in 0..size - pattern.size) {
            for (j in pattern.indices) {
                if (this[i + j] != pattern[j]) continue@outer
            }
            return i
        }
        return -1
    }
}
