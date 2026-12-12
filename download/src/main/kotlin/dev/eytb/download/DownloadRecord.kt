package dev.eytb.download

import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import java.io.File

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
 * ## `state` / `muxPath` / `conversion`
 *
 * `muxPath` hangi yolun kullanıldığını söyler ([MuxPath.MUXED] tek MP4, [MuxPath.PAIRED]
 * iki dosya). `conversion` Media3'ün kendi raporudur (`ExportResult.videoConversionProcess`
 * / `audioConversionProcess`): `2` = transmux, `1` = transcode. Cihaz doğrulamasında
 * "transmux oldu, yeniden kodlanmadı" iddiasının kanıtı budur — log değil, kayıt.
 */
data class DownloadRecord(
    val videoId: VideoId,
    val channelId: ChannelId,
    val title: String,
    val durationSeconds: Long,
    /** Ör. `"720p avc1.4d401f"`; ebeveyne ne indirildiğini söyler. */
    val quality: String,
    val bytes: Long,
    val state: DownloadState,
    /** Terminal olmayan durumlarda `null`. */
    val muxPath: MuxPath?,
    val attempt: Int,
    val createdAt: Long,
    val completedAt: Long,
    val error: String? = null,
    val conversion: String? = null,
) {

    /** Oynatılabilir mi? `READY`/`PAIRED` **ve** dosyası var — burada yalnızca durum kısmı. */
    val playableByState: Boolean get() = state.isPlayable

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
 * ## Biçim
 *
 * Sekmeyle ayrılmış satırlar, ilk satır sürüm. Başlık ve hata metinleri YouTube'dan
 * geliyor; sekmeye/satır sonuna dönüşen karakterler boşluğa çevriliyor, aksi hâlde tek bir
 * başlık dosyayı bozardı. Her yazma **tüm dosyayı yeniden yazar** (indirme sayısı onlarca,
 * binlerce değil); bu, yarım yazma riskini geçici dosya + rename ile kapatmayı kolaylaştırır.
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

    private fun read(): List<DownloadRecord> {
        if (!file.isFile) return emptyList()
        return file.readLines()
            .filter { it.isNotBlank() }
            .filterNot { it.startsWith(HEADER) }
            .mapNotNull { decode(it) }
    }

    private fun write(records: List<DownloadRecord>) {
        file.parentFile?.let { if (!it.isDirectory) check(it.mkdirs() || it.isDirectory) }
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(buildString {
            appendLine(HEADER)
            records.forEach { appendLine(encode(it)) }
        })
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
        record.muxPath?.name ?: "",
        record.attempt.toString(),
        record.createdAt.toString(),
        record.completedAt.toString(),
        record.error ?: "",
        record.conversion ?: "",
    ).joinToString(SEPARATOR) { it.sanitize() }

    private fun decode(line: String): DownloadRecord? {
        val parts = line.split(SEPARATOR)
        if (parts.size < FIELDS) return null
        return runCatching {
            DownloadRecord(
                videoId = VideoId(parts[0]),
                channelId = ChannelId(parts[1]),
                title = parts[2],
                durationSeconds = parts[3].toLong(),
                quality = parts[4],
                bytes = parts[5].toLong(),
                state = DownloadState.valueOf(parts[6]),
                muxPath = parts[7].takeIf { it.isNotEmpty() }?.let { MuxPath.valueOf(it) },
                attempt = parts[8].toInt(),
                createdAt = parts[9].toLong(),
                completedAt = parts[10].toLong(),
                error = parts[11].takeIf { it.isNotEmpty() },
                conversion = parts[12].takeIf { it.isNotEmpty() },
            )
        }.getOrNull()
    }

    private fun String.sanitize(): String =
        replace(SEPARATOR, " ").replace("\n", " ").replace("\r", " ").trim()

    companion object {
        /** Depo kökünde yaşayan tek meta dosya. `.` ile başlıyor: video sanılmasın. */
        const val FILE_NAME = ".kitap.tsv"

        private const val HEADER = "#eytb-download-v1"
        private const val SEPARATOR = "\t"
        private const val FIELDS = 13

        fun defaultFile(root: File): File = File(root, FILE_NAME)
    }
}
