package dev.eytb.download

import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import java.io.File
import java.io.FileOutputStream

/**
 * Konteyner — **dosya uzantısının** da kaynağı.
 *
 * ADR-0010: mux yok, yani diskte duran şey bir "film" değil, oynatıcının ayrıştırıcısına
 * verilecek ham bir iz. Uzantı bu yüzden gerçek konteyner olmak zorunda: `webm` bir dosyaya
 * `.mp4` demek, oynatıcıyı yanıltan sessiz bir hata sınıfıdır.
 */
enum class TrackContainer(val suffix: String) {
    MP4("mp4"),
    WEBM("webm"),
    ;

    companion object {
        /**
         * `video/webm` → [WEBM], `audio/mp4` → [MP4].
         *
         * Bilinmeyen bir mime'ı **fail-closed** reddetmiyoruz: indirici onu yine de
         * indirebilir ve Media3 uzantıya değil içeriğe bakar. Konteyner burada yalnız dosya
         * adı ve ebeveyne gösterilen etiket için; oynatma kararı değil.
         */
        fun ofMimeType(mimeType: String): TrackContainer {
            val subtype = mimeType.substringAfter('/', "").substringBefore(';').trim()
            return if (subtype.equals("webm", ignoreCase = true)) WEBM else MP4
        }
    }
}

/**
 * Bir indirmenin **izi** — video ya da ses, kendi dosyasında (ADR-0010).
 *
 * @property role `VIDEO` ya da `AUDIO` ([TrackKind]).
 * @property container dosya uzantısını belirleyen gerçek konteyner.
 * @property path **kütüphane köküne göre** dosya adı (`<videoId>.video.webm`). Mutlak yol
 *   değil: kütüphane kökü profille birlikte taşınabilir, ve bozuk bir defter satırı kökün
 *   dışına işaret edemez.
 * @property bytes `commit` sonrası ölçülen gerçek boyut.
 */
data class DownloadTrack(
    val role: TrackKind,
    val container: TrackContainer,
    val path: String,
    val bytes: Long,
) {
    init {
        require(path.isNotBlank()) { "iz yolu boş olamaz" }
        require(!path.contains('/') && !path.contains('\\')) {
            "iz yolu dosya adı olmalı (kütüphane kökünün dışına çıkamaz): $path"
        }
        require(bytes >= 0) { "iz boyutu negatif olamaz: $bytes" }
    }
}

/**
 * Diskteki bir **indirme**nin kaydı.
 *
 * ## `channelId` neden burada ve neden `NOT NULL`
 *
 * Bu satır, ADR-0001'in indirme ayağının taşıyıcısı: dosyanın **sahibi olan kanal**
 * indirme anında yazılır ve oynatma anında **kapıya** verilir. Ağdan yeniden türetilmez —
 * çevrimdışıyken kanal kimliğini "doğrulamaya" çalışmak, fail-closed gereği her şeyi
 * reddetmek olurdu (araştırma §5.1/1). İndirme anındaki kimlik, o an kapıdan geçmiş
 * kimliktir.
 *
 * Sonuç: `channelId` **alanı olmayan** bir kayıt olamaz. Olsaydı o dosya oynatılabilir
 * sayılırdı ve "indirme = muafiyet" olurdu.
 *
 * ## `tracks` — indirme bir **iz demetidir** (ADR-0010)
 *
 * Kayıt tek bir dosya değil, **1..N iz** ve onları anlatan bu liste. Bugün N=2
 * (video + ses): YouTube muxed akış sunmuyor. Tek izli (ses-only) indirme de aynı modelle
 * ifade edilir — `tracks.size == 1` → oynatıcı dosyayı **doğrudan** açar, `> 1` → yerel
 * dosyalar `MergingMediaSource` ile birleştirilir (`LocalPlaybackDecision.Playable`).
 *
 * Eski satırlar (tek MP4) okunurken **tek elemanlı demet** olarak çözülür
 * ([DownloadRecords.decode]): migration dosya taşımaz, kullanıcının indirmeleri silinmez.
 *
 * ## `optionId`
 *
 * İndirme anında seçilmiş kalite seçeneğinin kimliği (`video-137`). Kapıdan geçmiş
 * `VideoStreams.selectedVideoOption`'dan gelir; ebeveyne "ne indirildi" der ve sonraki
 * sürümlerde "aynı seçenekle yeniden indir" için tutulur.
 *
 * ## `conversion`
 *
 * **Yalnız eski kayıtlar**: mux'lu hattın `ExportResult` kanıtı (`video=2 audio=2`).
 * ADR-0010 mux'u kaldırdığı için yeni satırlar `null` yazar; alan, eski satırın teşhis
 * bilgisi kaybolmasın diye duruyor.
 */
data class DownloadRecord(
    val videoId: VideoId,
    val channelId: ChannelId,
    val title: String,
    val durationSeconds: Long,
    /** Ör. `"720p avc1.4d401f"`; ebeveyne ne indirildiğini söyler. */
    val quality: String,
    /** İzlerin **toplamı**. Tek dosya varsayımı yok (ADR-0010). */
    val bytes: Long,
    val state: DownloadState,
    /** İz demeti: 1..N. Terminal olmayan durumlarda boş. */
    val tracks: List<DownloadTrack> = emptyList(),
    /** Seçilen kalite seçeneğinin kimliği; `null` = kaynak seçenek bildirmedi. */
    val optionId: String? = null,
    val attempt: Int,
    val createdAt: Long,
    val completedAt: Long,
    val error: String? = null,
    val conversion: String? = null,
) {

    /** Oynatılabilir mi? `READY`/`PAIRED` **ve** dosyası var — burada yalnızca durum kısmı. */
    val playableByState: Boolean get() = state.isPlayable

    /** Oynatma için birden fazla dosya birleştirilecek mi? (`N > 1` → `MergingMediaSource`) */
    val needsMerge: Boolean get() = tracks.size > 1

    fun withState(next: DownloadState, at: Long): DownloadRecord {
        val advanced = state.advance(next)
        return copy(
            state = advanced,
            completedAt = if (advanced.isTerminal) at else completedAt,
        )
    }

    fun failed(reason: String, at: Long): DownloadRecord =
        copy(state = state.advance(DownloadState.FAILED), error = reason, completedAt = at)
}

/**
 * Kayıt defteri — küçük, dosya tabanlı, bağımlılıksız.
 *
 * ## Neden Room değil (şimdilik)
 *
 * Araştırma §"eytb için öneri" Room satırı öngörüyor (`video_id, channel_id NOT NULL,
 * …`). Ama `:index-room` başka bir ticket'ın modülü ve **bu modülün derleme zamanı
 * bağımlılığı olması**, indirme hattını o modülün şemasına bağlar. Burada tek dosyalık bir
 * tablo var ([DownloadRecords]) ve arayüzü sabit: `Room`'a geçiş, bu sınıfın
 * değiştirilmesiyle sınırlı kalır — hattın geri kalanı `DownloadRecords` tipini görüyor.
 *
 * ## Biçim ve sürümler
 *
 * Sekmeyle ayrılmış satırlar, ilk satır sürüm. Başlık ve hata metinleri YouTube'dan
 * geliyor; sekmeye/satır sonuna dönüşen karakterler boşluğa çevriliyor, aksi hâlde tek bir
 * başlık dosyayı bozardı. Her yazma **tüm dosyayı yeniden yazar** (indirme sayısı onlarca,
 * binlerce değil); bu, yarım yazma riskini geçici dosya + rename ile kapatmayı kolaylaştırır.
 *
 * | Sürüm | Ne taşır |
 * |---|---|
 * | `v1` (eski) | 13 alan, 7. alan `MuxPath` (`MUXED`/`PAIRED`) |
 * | `v2` (bugün) | `MuxPath` yerine `optionId` + `tracks` (iz demeti) |
 *
 * **v1 satırı okunmaya devam eder** ve `tracks`'e çevrilir ([legacyTracks]): kullanıcının
 * diskindeki tek MP4'lük indirme, tek elemanlı demettir. Yazma v2'dir; yani defter bir kez
 * yazıldığında migration kendiliğinden tamamlanır — dosya **taşınmaz**, hiçbir indirme
 * silinmez.
 */
class DownloadRecords(private val file: File) {

    private val lock = Any()

    fun all(): List<DownloadRecord> = synchronized(lock) { read() }

    fun get(videoId: VideoId): DownloadRecord? = synchronized(lock) {
        read().firstOrNull { it.videoId == videoId }
    }

    fun put(record: DownloadRecord) {
        synchronized(lock) {
            val current = read().filterNot { it.videoId == record.videoId }
            write(current + record)
        }
    }

    fun remove(videoId: VideoId): Boolean = synchronized(lock) {
        val current = read()
        val next = current.filterNot { it.videoId == videoId }
        if (next.size == current.size) return false
        write(next)
        true
    }

    /**
     * **Terminal yazımların tek kapısı.**
     *
     * Bir indirmenin bitişi dört ayrı yerde (iptal → `QUEUED`, izin geri alındı → `FAILED`,
     * kalıcı hata → `FAILED`, tamam → `READY`) yazılıyordu. Dört ayrı `put` demek, birinin
     * `fsync`/karantina yolundan sapması demek; ve "bitti" diyen satır, deftere **tek**
     * biçimde girmeli. Bu yüzden biten satırlar buradan geçer.
     *
     * Sözleşme: yalnız **bitmiş** durumlar (`READY`/`PAIRED`/`FAILED`) ve yeniden
     * başlatılabilir `QUEUED`. `DOWNLOADING` yazan bir yer, süreç ölürse "sonsuza kadar
     * iniyor" diyen bir satır bırakırdı.
     */
    fun finish(record: DownloadRecord) {
        val allowed = record.state.isTerminal ||
            record.state == DownloadState.FAILED ||
            record.state == DownloadState.QUEUED
        require(allowed) { "deftere yalnız biten satır yazılır, ${record.state} değil" }
        put(record)
    }

    /**
     * Defteri okur; **bozuk satır çökertmez, karantinaya alınır**.
     *
     * Eskiden bozuk satır `mapNotNull` ile sessizce düşürülüyordu: kullanıcı "indirdiğim
     * video kayboldu" görüyor, sebep hiçbir yerde durmuyordu. Şimdi satır
     * [QUARANTINE_NAME] dosyasına **aynen** yazılıyor (teşhis için) ve defter kendi kendini
     * onarıyor. Karantina yazımı başarısız olsa bile (salt okunur dizin) okuma devam eder:
     * bir teşhis dosyası yüzünden uygulamayı çökertmek, veri kaybından daha kötü olurdu.
     */
    private fun read(): List<DownloadRecord> {
        if (!file.isFile) return emptyList()
        val lines = file.readLines()
        // Sürüm dosya düzeyinde: yazma her zaman tüm dosyayı tek sürümde yeniden yazar.
        val legacy = lines.any { it.startsWith(V1_HEADER) } && !lines.any { it.startsWith(V2_HEADER) }

        val kept = ArrayList<DownloadRecord>(lines.size)
        val broken = ArrayList<String>()
        for (line in lines) {
            if (line.isBlank() || line.startsWith(HEADER_PREFIX)) continue
            val record = decode(line, legacy)
            if (record == null) broken += line else kept += record
        }

        if (broken.isNotEmpty()) {
            quarantine(broken)
            // Kendini onaran defter: bozuk satır her okumada yeniden karantinaya yazılmasın.
            runCatching { write(kept) }
        }
        return kept
    }

    /** Bozuk satırları **silmez**, yan dosyaya taşır (ekleme: önceki kanıt kaybolmaz). */
    private fun quarantine(lines: List<String>) {
        val target = File(file.parentFile, QUARANTINE_NAME)
        runCatching {
            target.parentFile?.let { if (!it.isDirectory) it.mkdirs() }
            target.appendText(lines.joinToString("\n", postfix = "\n"))
        }
    }

    private fun write(records: List<DownloadRecord>) {
        file.parentFile?.let { if (!it.isDirectory) check(it.mkdirs() || it.isDirectory) }
        val temp = File(file.parentFile, "${file.name}.tmp")
        val bytes = buildString {
            appendLine(V2_HEADER)
            records.forEach { appendLine(encode(it)) }
        }.toByteArray()

        // `fsync` + rename: rename atomiktir ama **yalnız metadata**yı taşır. `fd.sync()`
        // olmadan güç kesintisi, yeni adı boş/kısa bir dosyayla bırakabilir — yani tüm
        // indirme defteri. Bu, LibreTube `DownloadService.kt:506-535` ve Android
        // `DownloadManagerService.java:337-343`'ün aynı sırası: yaz → `sync` → rename.
        FileOutputStream(temp).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
        check(temp.renameTo(file)) { "indirme defteri yazılamadı: $file" }
    }

    private fun encode(record: DownloadRecord): String = listOf(
        record.videoId.value,
        record.channelId.value,
        record.title,
        record.durationSeconds.toString(),
        record.quality,
        record.bytes.toString(),
        record.state.name,
        record.optionId ?: "",
        record.attempt.toString(),
        record.createdAt.toString(),
        record.completedAt.toString(),
        record.error ?: "",
        record.conversion ?: "",
        record.tracks.joinToString(TRACK_SEPARATOR) { it.encode() },
    ).joinToString(SEPARATOR) { it.sanitize() }

    private fun DownloadTrack.encode(): String =
        listOf(role.name, container.name, path, bytes.toString()).joinToString(TRACK_FIELD)

    private fun decode(line: String, legacy: Boolean): DownloadRecord? {
        val parts = line.split(SEPARATOR)
        return if (legacy) decodeV1(parts) else decodeV2(parts)
    }

    /** v1: 7. alan `MuxPath`; iz demeti dosya adlarından **türetilir**. */
    private fun decodeV1(parts: List<String>): DownloadRecord? {
        if (parts.size < V1_FIELDS) return null
        return runCatching {
            val videoId = VideoId(parts[0])
            val muxPath = parts[7].takeIf { it.isNotEmpty() }?.let { MuxPath.valueOf(it) }
            DownloadRecord(
                videoId = videoId,
                channelId = ChannelId(parts[1]),
                title = parts[2],
                durationSeconds = parts[3].toLong(),
                quality = parts[4],
                bytes = parts[5].toLong(),
                state = DownloadState.valueOf(parts[6]),
                tracks = legacyTracks(videoId, muxPath),
                optionId = null,
                attempt = parts[8].toInt(),
                createdAt = parts[9].toLong(),
                completedAt = parts[10].toLong(),
                error = parts[11].takeIf { it.isNotEmpty() },
                conversion = parts[12].takeIf { it.isNotEmpty() },
            )
        }.getOrNull()
    }

    private fun decodeV2(parts: List<String>): DownloadRecord? {
        if (parts.size < V2_FIELDS) return null
        return runCatching {
            // Rol sırası kayıtta korunur; sıralama `LocalLibrary.files`'ta yapılıyor.
            val tracks = parts[13].takeIf { it.isNotEmpty() }
                ?.split(TRACK_SEPARATOR)
                ?.mapNotNull { it.decodeTrack() }
                .orEmpty()
            DownloadRecord(
                videoId = VideoId(parts[0]),
                channelId = ChannelId(parts[1]),
                title = parts[2],
                durationSeconds = parts[3].toLong(),
                quality = parts[4],
                bytes = parts[5].toLong(),
                state = DownloadState.valueOf(parts[6]),
                tracks = tracks,
                optionId = parts[7].takeIf { it.isNotEmpty() },
                attempt = parts[8].toInt(),
                createdAt = parts[9].toLong(),
                completedAt = parts[10].toLong(),
                error = parts[11].takeIf { it.isNotEmpty() },
                conversion = parts[12].takeIf { it.isNotEmpty() },
            )
        }.getOrNull()
    }

    private fun String.decodeTrack(): DownloadTrack? {
        val fields = split(TRACK_FIELD)
        if (fields.size != TRACK_FIELDS) return null
        return runCatching {
            DownloadTrack(
                role = TrackKind.valueOf(fields[0]),
                container = TrackContainer.valueOf(fields[1]),
                path = fields[2],
                bytes = fields[3].toLong(),
            )
        }.getOrNull()
    }

    private fun String.sanitize(): String =
        replace(SEPARATOR, " ").replace("\n", " ").replace("\r", " ").trim()

    companion object {
        /** Depo kökünde yaşayan tek meta dosya. `.` ile başlıyor: video sanılmasın. */
        const val FILE_NAME = ".kitap.tsv"

        /**
         * Bozuk satırların karantinası — aynı kökte, `.` ile başlayan yan dosya.
         *
         * Silinmiyor: "hangi satır bozuktu" sorusunun cevabı burada durur. Defter onarılır,
         * kanıt kalır.
         */
        const val QUARANTINE_NAME = ".kitap.tsv.bozuk"

        private const val HEADER_PREFIX = "#eytb-download-v"
        private const val V1_HEADER = "#eytb-download-v1"
        private const val V2_HEADER = "#eytb-download-v2"

        private const val SEPARATOR = "\t"
        private const val V1_FIELDS = 13
        private const val V2_FIELDS = 14

        private const val TRACK_SEPARATOR = "|"
        private const val TRACK_FIELD = ":"
        private const val TRACK_FIELDS = 4

        fun defaultFile(root: File): File = File(root, FILE_NAME)

        /**
         * Eski satırın dosya düzeni → iz demeti. **Dosya taşımaz**, yalnız adları söyler:
         * `<id>.mp4` (mux'lı) ya da `<id>.video.mp4` + `<id>.audio.mp4` (B planı).
         *
         * `muxPath` boşsa (yarım kalmış eski satır) en olası tek dosya varsayılır: kayıt
         * zaten oynatılamaz durumda ve `LocalPlaybackGate` dosyayı bulamayınca reddediyor.
         */
        private fun legacyTracks(videoId: VideoId, muxPath: MuxPath?): List<DownloadTrack> =
            when (muxPath) {
                MuxPath.PAIRED -> listOf(
                    DownloadTrack(TrackKind.VIDEO, TrackContainer.MP4, "${videoId.value}.video.mp4", 0),
                    DownloadTrack(TrackKind.AUDIO, TrackContainer.MP4, "${videoId.value}.audio.mp4", 0),
                )

                MuxPath.MUXED, null -> listOf(
                    DownloadTrack(TrackKind.VIDEO, TrackContainer.MP4, "${videoId.value}.mp4", 0),
                )
            }
    }
}
