package dev.eytb.download

import java.io.File
import java.io.RandomAccessFile

/**
 * **Yarım dosya asla tamam görünmez.** İndirme hattının en küçük ve en önemli değişmezi.
 *
 * Uygulanışı tek cümle: geçici dosya `.tmp/` altında, adı `.part` ile biter; son ad
 * (`<videoId>.video.mp4` ya da `<videoId>.mp4`) yalnızca `fsync` + **atomik rename** ile,
 * tek bir sistem çağrısında doğar. Aynı dosya sisteminde `rename` atomiktir, yani okuyucu ya
 * eski (yok) hâli ya da tamamlanmış dosyayı görür — yarım dosyayı göremez.
 *
 * Ayrıntı kararları:
 *
 * - **`.tmp/` alt dizini** (araştırma §4.3 dosya düzeni). Kütüphane taraması `*.mp4`/`*.webm`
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
    fun part(videoId: String, kind: TrackKind, attempt: Int, sourceKey: String? = null): File =
        File(tmp, "$videoId.$attempt${sourceKey?.let { ".$it" }.orEmpty()}${kind.partSuffix}")

    /**
     * Eski (mux'lı) hattın yarım çıktısı: `<id>.<n>.mp4.part`.
     *
     * ADR-0010 mux'u kaldırdı; bu ad **yalnız** önceki sürümden kalan artığı tanımak ve
     * silmek için var ([LocalLibrary.recover]).
     */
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
     * **Tek** izli indirmenin son adı: `<videoId>.mp4`.
     *
     * Yalnız eski (mux'lı) kayıtların ve tek izli MP4 indirmenin adı: bir iz demetinde
     * dosyalar rol+konteyner taşır ([trackFile]).
     */
    fun final(videoId: String): File = File(root, "$videoId.mp4")

    /**
     * Eski B planının (mux başarısız) iki dosyası: `<id>.video.mp4` + `<id>.audio.mp4`.
     *
     * Adlar bugünkü [trackFile] ile **aynı**: eski kayıtlar bu yüzden hiç taşınmadan okunur.
     */
    fun pair(videoId: String, kind: TrackKind): File = File(root, "$videoId.${kind.name.lowercase()}.mp4")

    /**
     * Bir **iz**in son dosyası: `<id>.video.webm`, `<id>.audio.webm`, `<id>.video.mp4` …
     *
     * Uzantı **konteynerdir** (`mp4`/`webm`), çünkü diskte duran şey mux'lanmış bir film
     * değil, oynatıcının kendi ayrıştırıcısına verilecek ham bir iz parçasıdır (ADR-0010).
     */
    fun trackFile(videoId: String, role: TrackKind, container: TrackContainer): File =
        // Tek dosyalık (muxed) indirme: `<id>.mp4` — çift dosya adı/rol eki yok (ADR-0028).
        if (role == TrackKind.SINGLE) final(videoId) else File(root, "$videoId.${role.name.lowercase()}.${container.suffix}")

    /** Eski kayıtların dosya adları — `MuxPath` → ad eşlemesi (migration). */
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
     * 3. `.tmp/` içindeki diğer her şey (ör. eski mux artığı), aynı yaş kuralıyla.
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

/**
 * Bir izin **rolü**: ses ve video ayrımı.
 *
 * Ad, dosya adına ve iz demetinin sırasına giriyor. Video **her zaman birincil**:
 * oynatıcı birleştirirken birincil kaynağın künyesini görünür yüzey olarak kullanıyor
 * (`MergingMediaSource`).
 */
enum class TrackKind(val partSuffix: String) {
    VIDEO(".v.part"),
    AUDIO(".a.part"),

    /** Tek dosyalık (muxed) yedek akış — ses+görüntü aynı dosyada (ADR-0028). */
    SINGLE(".s.part"),
}

/** İz demetinin sırası: video önce. `MergingMediaSource` birincil kaynağı ilk sıradan alır. */
internal val TrackKind.playbackOrder: Int get() = if (this != TrackKind.AUDIO) 0 else 1

/**
 * İndirme kaydının durumu — **açık geçiş tablosu**, test edilebilir.
 *
 * ADR-0010'dan sonra akış kısaldı: `QUEUED → DOWNLOADING → READY`. `MUXING` ve `PAIRED`
 * **yalnız eski defter satırlarını** okumak için duruyor (mux kaldırıldı); yeni kayıtlar bu
 * değerleri hiç yazmaz. `READY` ve `PAIRED` terminal: dosyalar artık oynatılabilir, geri
 * dönüş yok (yeniden indirme yeni bir kayıt/deneme açar). `FAILED` terminal *değil*:
 * kullanıcı "yeniden dene" der ve `QUEUED`'a döner.
 *
 * Neden burada: durum makinesi, `DownloadPipeline`'ın içine gömülü `if`'ler olarak
 * yaşarsa "yarım dosya READY oldu" türü hatalar test edilemez. Tablo hâlinde, her
 * geçiş tek satırda okunur.
 */
enum class DownloadState {
    QUEUED,
    DOWNLOADING,

    /** **Yalnız eski kayıt**: mux aşamasındaydı (ADR-0010 mux'u kaldırdı). */
    MUXING,
    READY,

    /** **Yalnız eski kayıt**: mux başarısız olmuş, çift saklanmıştı. */
    PAIRED,
    FAILED;

    val isTerminal: Boolean get() = this == READY || this == PAIRED
    val isPlayable: Boolean get() = isTerminal

    fun canGoTo(next: DownloadState): Boolean = when (this) {
        QUEUED -> next == DOWNLOADING || next == FAILED
        // `READY` doğrudan: mux aşaması yok, son ad `.part` → rename ile doğuyor.
        DOWNLOADING -> next == READY || next == MUXING || next == FAILED || next == QUEUED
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

/**
 * **Eski** kayıtların dosya düzeni — mux'lı tek dosya mı, B planı çifti mi?
 *
 * ADR-0010 ile indirme bir **iz demeti** oldu ([DownloadTrack]): yeni satırlarda bu alan
 * yok. Bu enum yalnız eski defter satırını okurken dosya adlarını türetmek için duruyor;
 * kod onu **yazmaz**. Silinmediyse tek sebep: kullanıcının diskindeki eski indirmeler
 * kaybolmasın ("migration: tek elemanlı demet olarak okunur").
 */
enum class MuxPath {
    /** Eski `Transformer` transmux çıktısı: tek dosya `<id>.mp4`. */
    MUXED,

    /** Eski B planı: `<id>.video.mp4` + `<id>.audio.mp4`. */
    PAIRED,
}
