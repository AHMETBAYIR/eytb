package dev.eytb.download

import dev.eytb.policy.VideoId
import java.io.File

/**
 * Yerel **indirme** kütüphanesi: listeleme, silme, boyut muhasebesi.
 *
 * Kök dizin enjekte edilir (`File`), `Context` yok: böylece tamamı JVM testinde
 * çalışır ve "silinen dosya kütüphaneden de düşer" iddiası cihazsız kanıtlanır.
 * Android'e bakan tek şey kökün nerede olduğu ([AndroidDownloads]).
 *
 * ## Dosya düzeni
 *
 * ```
 * <kök>/<videoId>.mp4            muxlanmış, tek, oynatılabilir
 * <kök>/<videoId>.video.mp4      B planı: sessiz video
 * <kök>/<videoId>.audio.mp4      B planı: ses
 * <kök>/.kitap.tsv               kayıt defteri ([DownloadRecords])
 * <kök>/.tmp/<videoId>.<n>*.part yarım dosyalar — asla son ad almaz
 * ```
 *
 * Dosya adı **video kimliğidir**: başlık dosya adına yazılmaz (ebeveyn/çocuk dosya
 * adından içerik çıkaramaz; araştırma §4.3).
 */
class LocalLibrary(
    val root: File,
    private val records: DownloadRecords = DownloadRecords.defaultFile(root).let { DownloadRecords(it) },
    private val now: () -> Long = System::currentTimeMillis,
) {

    val staging: StagingArea = StagingArea(root)

    /** İlk açılış / dizin yoksa. Idempotent. */
    fun ensure() {
        staging.ensureDirs()
    }

    fun all(): List<DownloadRecord> = records.all().sortedByDescending { it.completedAt }

    fun get(videoId: VideoId): DownloadRecord? = records.get(videoId)

    fun put(record: DownloadRecord) {
        ensure()
        records.put(record)
    }

    /** Bir kaydın diskteki oynatılabilir dosyaları; `PAIRED` ise iki tane. */
    fun files(record: DownloadRecord): List<File> {
        val path = record.muxPath ?: return emptyList()
        return staging.playableFiles(record.videoId.value, path)
    }

    /** Kaydın oynatılabilir **tek** dosyası (yalnızca `MUXED` için); yoksa `null`. */
    fun muxedFile(record: DownloadRecord): File? =
        if (record.muxPath == MuxPath.MUXED) staging.final(record.videoId.value) else null

    /**
     * Dosyaları ve kaydı siler. **Yetki değil, yer politikası** (ADR-0001: silme bir
     * güvenlik kontrolü değildir; asıl güvence kapı).
     *
     * @return bir şey silindiyse `true`.
     */
    fun delete(videoId: VideoId): Boolean {
        val record = records.get(videoId)
        var deleted = false

        // Kayıt ne derse desin, bu videoya ait **bütün** adları dene: muxPath değişmiş
        // ya da yarım kalmış olabilir.
        staging.playableFiles(videoId.value, MuxPath.MUXED).forEach { if (it.delete()) deleted = true }
        TrackKind.entries.forEach { kind ->
            if (staging.pair(videoId.value, kind).delete()) deleted = true
            // Yarım dosyalar: `.part` ve mux artığı.
            staging.tmp.listFiles()
                ?.filter { it.name.startsWith("${videoId.value}.") }
                ?.forEach { if (it.delete()) deleted = true }
        }
        if (record != null && records.remove(videoId)) deleted = true
        return deleted
    }

    /**
     * Diskte **gerçekten** duran indirme boyutu.
     *
     * Kayıt defterindeki `bytes` alanına güvenmiyoruz: "dosya var" ile "kayıt var" iki ayrı
     * şeydir ve kullanıcıya "şu kadar yer kaplıyor" derken doğru olan diskteki gerçek.
     */
    fun usedBytes(): Long = all().sumOf { record ->
        files(record).sumOf { if (it.isFile) it.length() else 0L }
    }

    fun freeBytes(freeSpace: () -> Long): Long = freeSpace()

    /**
     * Toplam üst sınır (`maxBytes`) kontrolü — indirme **başlamadan** çağrılır.
     *
     * Üst sınır aşılırsa indirme başlamaz; **sessizce bir şey silinmez**. Araştırma §4.2:
     * otomatik tahliye yalnızca ebeveyn açıkça açtıysa yapılır; aksi hâlde çocuğun izlediği
     * içerik habersiz silinir.
     */
    fun hasRoomFor(requiredBytes: Long?, freeSpace: Long, maxBytes: Long): Boolean {
        if (requiredBytes == null) return false
        if (usedBytes() + requiredBytes > maxBytes) return false
        return DownloadBudget.fits(freeSpace, requiredBytes)
    }

    /**
     * Açılışta artık temizliği: sahibi ölmüş `.part` dosyaları.
     *
     * "Canlı" sayılan tek şey: kaydı **terminal olmayan** (kuyrukta / indiriyor / muxlıyor)
     * bir videoya ait `.part` dosyası. Onun dışındakiler 7 günden sonra silinir — süreç
     * öldürülüp yeniden başlatıldığında `DOWNLOADING` satırı `QUEUED`'a çekilir ve indirme
     * kaldığı yerden sürer (araştırma §"eytb için öneri", açılış davranışı).
     */
    fun sweep(maxAgeMs: Long = StagingArea.DEFAULT_MAX_AGE_MS): List<File> {
        ensure()
        val resumable = all()
            .filterNot { it.state.isTerminal || it.state == DownloadState.FAILED }
            .map { it.videoId.value }
            .toSet()

        return staging.sweep(
            now = now(),
            maxAgeMs = maxAgeMs,
            isLive = { file -> resumable.any { id -> file.name.startsWith("$id.") } },
        )
    }
}
