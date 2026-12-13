package dev.eytb.download

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/**
 * **Yarım dosya asla tamam görünmez.** İndirme hattının en küçük ve en önemli değişmezi.
 *
 * Uygulanışı tek cümle: geçici dosya `.tmp/` altında, adı `.part` ile biter; son ad
 * (`<videoId>.mp4`) yalnızca `fsync` + **atomik rename** ile, tek bir sistem çağrısında
 * doğar. Aynı dosya sisteminde `rename` atomiktir, yani okuyucu ya eski (yok) hâli ya da
 * tamamlanmış dosyayı görür — yarım dosyayı göremez.
 *
 * Ayrıntı kararları:
 *
 * - **`.tmp/` alt dizini** (araştırma §4.3 dosya düzeni). Kütüphane taraması `*.mp4`
 *   üzerinden yürürse yarım dosyalar listeye hiç girmez.
 * - **`attempt` numarası** dosya adında: aynı videoyu iki kez indirmeye çalışan iki iş
 *   birbirinin `.part`'ını ezmesin. (Tek worker var; bu yine de yeniden başlatmalarda
 *   kalıntı `.part`'ı yanlışlıkla sürdürmemek için gerekli.)
 * - **Başlık dosya adına yazılmaz** (araştırma §4.3): dosya adından tema/başlık sızmaz.
 * - **`fsync`**: `rename` sonrası güç kesilirse içerik kaybolmasın. `FileDescriptor.sync()`
 *   hem sayfaları hem meta veriyi iter.
 *
 * Yarış notu: `rename` hedefi varsa **üzerine yazar** (`File.renameTo` POSIX `rename(2)`).
 * Yeniden indirme bu yüzden "önce sil" gerektirmez; eski dosya ta ki yeni dosya hazır olana
 * kadar okunabilir kalır. Bu bilinçli: oynatma sırasında yeniden indirme oynatmayı bozmaz.
 */
class StagingArea(val root: File) {

    /** `.tmp/` — hiçbir koşulda son ürünün yanında durmaz. */
    val tmp: File get() = File(root, TMP_DIR)

    fun ensureDirs() {
        if (!root.isDirectory) check(root.mkdirs() || root.isDirectory) { "indirme dizini açılamadı: $root" }
        if (!tmp.isDirectory) check(tmp.mkdirs() || tmp.isDirectory) { "geçici dizin açılamadı: $tmp" }
    }

    /** İndirilmekte olan ses/video parçası. */
    fun part(videoId: String, kind: TrackKind, attempt: Int): File =
        File(tmp, "$videoId.$attempt${kind.partSuffix}")

    /** Mux çıktısının tamamlanmamış hâli. */
    fun muxPart(videoId: String, attempt: Int): File = File(tmp, "$videoId.$attempt.mp4.part")

    /**
     * `.tmp/` içinde bu videoya ait **bütün** yarım dosyalar (mux artığı dahil).
     *
     * Açılış toparlaması "ya sürdür ya süpür" kararını buna dayandırıyor: süpürülecekse
     * geriye tek bir bayt kalmamalı ([LocalLibrary.recover]).
     */
    fun partsOf(videoId: String): List<File> =
        tmp.listFiles()
            ?.filter { it.isFile && it.name.startsWith("$videoId.") && it.name.endsWith(PART_SUFFIX) }
            .orEmpty()

    /**
     * Mux başarılı olduğunda hedef: `<videoId>.mp4`. Bu ad **yoksa oynatılabilir yerel
     * kopya da yoktur** — tek yetki kaynağı budur.
     */
    fun final(videoId: String): File = File(root, "$videoId.mp4")

    /**
     * Mux başarısız olduğunda B planı: iki ayrı dosya (sessiz MP4 + M4A). Oynatıcı bunları
     * `MergingMediaSource` ile birleştirir; ürün açısından sonuç aynı, dosya düzeni farklı.
     */
    fun pair(videoId: String, kind: TrackKind): File = File(root, "$videoId.${kind.name.lowercase()}.mp4")

    /** Bir kaydın diskteki oynatılabilir dosyaları — sırası önemli (video birincil). */
    fun playableFiles(videoId: String, path: MuxPath): List<File> = when (path) {
        MuxPath.MUXED -> listOf(final(videoId))
        MuxPath.PAIRED -> listOf(pair(videoId, TrackKind.VIDEO), pair(videoId, TrackKind.AUDIO))
    }

    /**
     * `.part` → son ad. Bu fonksiyon **tek** yerde çağrılır ve tek bir şey yapar.
     *
     * `require(part.length() > 0)`: boş dosya "tamamlandı" sayılmaz. Bu satır, `fsync`
     * yapmadan önce dosyanın gerçekten yazıldığını kanıtlayan ucuz bir kontrol —
     * boş bir `.mp4` üretip onu oynatılabilir saymak, sessiz bir hata sınıfıdır.
     *
     * @return son dosyanın boyutu.
     */
    fun commit(part: File, target: File): Long {
        check(part.isFile) { "commit: geçici dosya yok: $part" }
        val bytes = part.length()
        check(bytes > 0) { "commit: boş dosya tamamlanmış sayılmaz: $part" }

        syncFile(part)

        target.parentFile?.let { if (!it.isDirectory) check(it.mkdirs() || it.isDirectory) }
        // rename(2): aynı birimde atomik. Üzerine yazması bilinçli (bkz. sınıf notu).
        check(part.renameTo(target)) { "commit: taşınamadı ${part.name} → ${target.name}" }
        return target.length()
    }

    /**
     * Açılışta artık temizliği. Üç sınıf dosya silinir:
     *
     * 1. Boş (0 bayt) `.part`'lar — yaşları ne olursa olsun işe yaramazlar.
     * 2. `isLive` **false** dönen ve `maxAgeMs`'ten eski dosyalar — sahibi ölmüş işler.
     * 3. `.tmp/` içindeki diğer her şey (ör. mux artığı), aynı yaş kuralıyla.
     *
     * `isLive` **true** dönen dosyalara dokunulmaz: yarıda kalmış ama sürdürülebilir bir
     * indirme olabilir. Bu yüzden `maxAgeMs` var; "bekleme süresi dolmadan sil" veri
     * kaybıdır.
     *
     * @return silinen dosyalar (teşhis için).
     */
    fun sweep(now: Long, maxAgeMs: Long = DEFAULT_MAX_AGE_MS, isLive: (File) -> Boolean = { false }): List<File> {
        if (!tmp.isDirectory) return emptyList()

        val deleted = ArrayList<File>()
        tmp.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val stale = now - file.lastModified() > maxAgeMs
            val empty = file.length() == 0L
            val removable = empty || (stale && !isLive(file))
            if (removable && file.delete()) deleted += file
        }
        return deleted
    }

    companion object {
        const val TMP_DIR = ".tmp"
        const val PART_SUFFIX = ".part"

        /** 7 gün: araştırma §4.3 "`created_at` > 7 gün olan `*.part`'ları sil". */
        const val DEFAULT_MAX_AGE_MS: Long = 7L * 24 * 60 * 60 * 1000

        /**
         * `fsync`. `RandomAccessFile` ile açıp `fd.sync()` çağırmak, `FileOutputStream`'un
         * kapanış flush'ından farklı olarak **çekirdek sayfa önbelleğini** de diske iter.
         * `rw` ile açılıyor çünkü salt-okunur descriptor'da `sync` bazı çekirdeklerde
         * `EINVAL` veriyor.
         */
        fun syncFile(file: File) {
            RandomAccessFile(file, "rw").use { it.fd.sync() }
        }
    }
}

/** Ses ve video ayrımı. Ad, dosya uzantısına ve mux sırasına giriyor. */
enum class TrackKind(val partSuffix: String) {
    VIDEO(".v.part"),
    AUDIO(".a.part"),
}

/**
 * İndirme kaydının durumu — **açık geçiş tablosu**, test edilebilir.
 *
 * `READY` ve `PAIRED` terminal: dosya artık oynatılabilir, geri dönüş yok (yeniden indirme
 * yeni bir kayıt/deneme açar). `FAILED` terminal *değil*: kullanıcı "yeniden dene" der ve
 * `QUEUED`'a döner.
 *
 * Neden burada: durum makinesi, `DownloadPipeline`'ın içine gömülü `if`'ler olarak
 * yaşarsa "yarım dosya READY oldu" türü hatalar test edilemez. Tablo hâlinde, her
 * geçiş tek satırda okunur.
 */
enum class DownloadState {
    QUEUED,
    DOWNLOADING,
    MUXING,
    READY,
    PAIRED,
    FAILED;

    val isTerminal: Boolean get() = this == READY || this == PAIRED
    val isPlayable: Boolean get() = isTerminal

    fun canGoTo(next: DownloadState): Boolean = when (this) {
        QUEUED -> next == DOWNLOADING || next == FAILED
        DOWNLOADING -> next == MUXING || next == FAILED || next == QUEUED
        MUXING -> next == READY || next == PAIRED || next == FAILED
        READY, PAIRED -> false
        // Yeniden deneme: hata kalıcı değil, aynı satır yeniden kuyruğa girebilir.
        FAILED -> next == QUEUED
    }

    /** Geçişi zorlar; izin verilmeyen geçiş **çalışma zamanı hatası**dır, sessiz kabul değil. */
    fun advance(next: DownloadState): DownloadState {
        check(canGoTo(next)) { "geçersiz indirme geçişi: $this → $next" }
        return next
    }
}

/** Mux sonucu: tek dosya mı, yoksa B planı çift mi? Kayda yazılır (teşhis + oynatma yolu). */
enum class MuxPath {
    /** `Transformer` transmux başarılı — tek oynatılabilir MP4. */
    MUXED,

    /** Mux başarısız; iki dosya `MergingMediaSource` ile çift olarak oynatılır. */
    PAIRED,
}
