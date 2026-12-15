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
 * ## Dosya düzeni (ADR-0010: iz demeti, mux yok)
 *
 * ```
 * <kök>/<videoId>.video.webm     iz: video (kendi konteynerinde)
 * <kök>/<videoId>.audio.webm     iz: ses
 * <kök>/<videoId>.video.mp4      mp4 çifti hâli
 * <kök>/<videoId>.mp4            ESKİ tek dosya (mux'lı) — yalnız okunur, silinir
 * <kök>/.kitap.tsv               kayıt defteri ([DownloadRecords])
 * <kök>/.tmp/<videoId>.<n>*.part yarım dosyalar — asla son ad almaz
 * ```
 *
 * Dosya adları **kayıtta** (`DownloadTrack.path`); buradaki tek iş onları çözmek. Eski
 * kayıtların adları ([DownloadRecords] migration) bugünkü adlarla aynı çıktığı için dosya
 * hiç taşınmıyor.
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

    /** Terminal satırların kapısı ([DownloadRecords.finish]) — `fsync`'li aynı yol. */
    fun putTerminal(record: DownloadRecord) {
        ensure()
        records.finish(record)
    }

    /**
     * Bir kaydın diskteki oynatılabilir dosyaları — **video önce** (iz demetinin sırası).
     *
     * Sıra `MergingMediaSource` için anlamlı: birincil kaynağın künyesi görünür yüzey olur.
     * `tracks` boşsa (terminal olmayan satır) liste boş: oynatma yolu kurulmaz.
     */
    fun files(record: DownloadRecord): List<File> = record.tracks
        .sortedWith(compareBy { it.role.playbackOrder })
        .map { File(root, it.path) }

    /**
     * Dosyaları ve kaydı siler. **Yetki değil, yer politikası** (ADR-0001: silme bir
     * güvenlik kontrolü değildir; asıl güvence kapı).
     *
     * @return bir şey silindiyse `true`.
     */
    fun delete(videoId: VideoId): Boolean {
        val record = records.get(videoId)
        var deleted = false

        // 1) Kaydın **bütün** izleri: N dosya, tek tek (ADR-0010).
        record?.tracks?.forEach { track ->
            if (File(root, track.path).delete()) deleted = true
        }

        // 2) Kayıt ne derse desin, bu videoya ait bilinen **bütün** adları da dene: satır
        //    yarım kalmış, konteyner değişmiş ya da eski (mux'lı) düzen olabilir.
        legacyNames(videoId.value).forEach { if (it.delete()) deleted = true }
        TrackContainer.entries.forEach { container ->
            TrackKind.entries.forEach { kind ->
                if (staging.trackFile(videoId.value, kind, container).delete()) deleted = true
            }
        }

        // 3) Yarım dosyalar: `.part`, DVR devam dosyası, eski mux artığı.
        staging.tmp.listFiles()
            ?.filter { it.name.startsWith("${videoId.value}.") }
            ?.forEach { if (it.delete()) deleted = true }

        if (record != null && records.remove(videoId)) deleted = true
        return deleted
    }

    /** Eski düzenin adları — silme "kayıt ne derse desin" çalışsın diye. */
    private fun legacyNames(videoId: String): List<File> =
        staging.playableFiles(videoId, MuxPath.MUXED) +
            staging.playableFiles(videoId, MuxPath.PAIRED)


    /**
     * Diskte **gerçekten** duran indirme boyutu.
     *
     * Kayıt defterindeki `bytes` alanına güvenmiyoruz: "dosya var" ile "kayıt var" iki ayrı
     * şeydir ve kullanıcıya "şu kadar yer kaplıyor" derken doğru olan diskteki gerçek.
     */
    fun usedBytes(): Long =
        all().sumOf { record -> files(record).sumOf { if (it.isFile) it.length() else 0L } } +
            orphans().sumOf { it.length() }

    /**
     * Kayıtların **referans vermediği** iz dosyaları (`<id>.<rol>.<konteyner>`): iki iz
     * commit'i arasındaki çöküşün ya da yarı kalan bir demetin artığı. Silinmeleri
     * [recover]/[sweep] kararır; burada yalnız **sayılır**: diskte duran her bayt yer kaplıyor.
     */
    fun orphans(): List<File> {
        val referenced = all().flatMap { it.tracks }.map { it.path }.toSet()
        return root.listFiles().orEmpty().filter { it.isFile && isTrackName(it.name) && it.name !in referenced }
    }

    private fun isTrackName(name: String): Boolean =
        TrackKind.entries.any { kind ->
            TrackContainer.entries.any { container -> name.endsWith(".${kind.name.lowercase()}.${container.suffix}") }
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
     * **Açılış toparlaması** (parite planı P4, denetim `downloads.md` #3).
     *
     * Süreç ölürse satır `DOWNLOADING`/`MUXING` kalıyordu: terminal olmadığı için `.part`
     * "canlı" sayılıyor, 7 günlük yaş kuralı hiç işlemiyor ve satırda "Devam et" düğmesi
     * bile görünmüyordu (`DownloadRow.canStart` yalnız `FAILED`/kuyruktakine bakıyor).
     *
     * Karar saf: [DownloadRecovery]. Burada yalnız **uygulanıyor**: satır `FAILED` +
     * Kurtarılabilir hata metni olur, sonra ya `.part`'lar korunur (yeniden deneme kaldığı
     * yerden sürer) ya da **hemen** silinir — "yarım dosya + devam edilemez satır" yan yana
     * kalmaz (7 gün beklemek anlamsız: o satırı kimse sürdürmeyecek).
     *
     * **Eski** mux artığı (`.mp4.part`) her iki hâlde de silinir: ADR-0010'dan önceki
     * sürümden kalmış yarım bir çıktı hiçbir işe yaramaz (mux artık yok).
     *
     * @return kurtarılan satırlar (çağıran log'lar).
     */
    fun recover(): List<DownloadRecord> {
        ensure()
        val recovered = ArrayList<DownloadRecord>()
        all().forEach { record ->
            val id = record.videoId.value
            val parts = staging.partsOf(id)
            val resumable = parts.any { it.isFile && it.length() > 0L && !it.name.endsWith(MUX_PART_SUFFIX) }
            val plan = DownloadRecovery.plan(record, hasResumablePart = resumable, now = now())
                ?: return@forEach
            records.put(plan.record)
            runCatching { staging.muxPart(id, record.attempt).delete() }
            if (!plan.keepParts) parts.forEach { runCatching { it.delete() } }
            recovered += plan.record
        }

        // Terminal **olmayan** kaydın kökteki iz dosyası: kayıt referans vermiyor, yani bu bir
        // yarı commit artığı (süreç iki rename arasında öldü). Yeniden deneme zaten baştan
        // iniyor; dosya yalnız yer kaplıyor.
        val live = all().filterNot { it.state.isTerminal }.map { "${it.videoId.value}." }.toList()
        orphans().filter { file -> live.any { file.name.startsWith(it) } }
            .forEach { runCatching { it.delete() } }
        return recovered
    }

    /**
     * Açılışta artık temizliği: sahibi ölmüş `.part` dosyaları.
     *
     * "Canlı" sayılan tek şey: kaydı **terminal olmayan** (kuyrukta / indiriyor / muxlıyor)
     * bir videoya ait `.part` dosyası. Onun dışındakiler 7 günden sonra silinir. Süreç
     * ölümünden kalan satırlar önce [recover] ile `FAILED` + "kesintiye uğradı" hâline
     * getirilir; parçaları [DownloadRecovery] kararına göre ya korunur ya silinir.
     */
    fun sweep(maxAgeMs: Long = StagingArea.DEFAULT_MAX_AGE_MS): List<File> {
        ensure()
        val resumable = all()
            .filterNot { it.state.isTerminal || it.state == DownloadState.FAILED }
            .map { it.videoId.value }
            .toSet()

        val swept = staging.sweep(
            now = now(),
            maxAgeMs = maxAgeMs,
            isLive = { file -> resumable.any { id -> file.name.startsWith("$id.") } },
        )

        // Kaydı **hiç olmayan** yetim iz dosyası da yaş kuralıyla süpürülür.
        val known = all().map { "${it.videoId.value}." }.toList()
        val orphanSwept = orphans()
            .filter { file -> known.none { file.name.startsWith(it) } && now() - file.lastModified() > maxAgeMs }
            .filter { it.delete() }
        return swept + orphanSwept
    }

    private companion object {
        /** Eski mux artığının son eki — [StagingArea.muxPart] ile aynı (`<id>.<n>.mp4.part`). */
        const val MUX_PART_SUFFIX = ".mp4.part"
    }
}
