package dev.eytb

import dev.eytb.download.DownloadProgress
import dev.eytb.download.DownloadRecord
import dev.eytb.download.DownloadState
import kotlin.math.roundToInt

/**
 * **İndirilenler** sayfasının gördüğü tek satır (ticket 27).
 *
 * Neden ayrı bir tür: defterdeki kayıt (`DownloadRecord`) diskin hâli, ilerleme
 * (`DownloadProgress`) sürecin hâli, `DownloadStatus` ise arayüzün üç hâli. Sayfa üçünü de
 * aynı satırda göstermek zorunda; birleştirme [DownloadRowText] ile birlikte burada
 * duruyor ki etiketler Android'siz test edilsin (`DownloadRowTextTest`).
 *
 * ## Neden kapının kararı satırda **yok**
 *
 * Oynatılabilirlik burada taşınmıyor: izni geri alınan kanalın satırı **listeye hiç
 * girmiyor** (`AppContainer.downloadRows`), yani `null`. Satıra bir `playable` bayrağı
 * koyup arayüzde "gri göster" demek, ADR-0001'in "liste render'ında karar verilmez"
 * kuralının indirme kopyası olurdu.
 */
internal data class DownloadRow(
    val videoId: String,
    val title: String,
    val channelName: String?,
    val durationSeconds: Long,
    /** Bitti: diskteki gerçek boyut. Sürüyor: şu ana kadar inen bayt. */
    val bytes: Long,
    /** İndirmenin bittiği (ya da son denendiği) an — sıralama da buna göre. */
    val dateMillis: Long,
    val quality: String,
    val status: DownloadStatus,
    val state: DownloadState,
    /** Canlı ilerleme; süreç ölürse `null`. Uydurulmuş `%0` **yok**. */
    val progress: DownloadProgress?,
    val error: String?,
) {

    /**
     * Şu anda **gerçekten** iniyor mu?
     *
     * Yalnız `DOWNLOADING`/`MUXING` sayılıyor: `QUEUED` bir kayıt ya iptal edilmiştir ya da
     * hiç başlamamıştır — ikisinde de süren bir iş yok. Bu ayrım olmadan iptal edilmiş bir
     * satır "İndiriliyor" yazmaya devam ederdi.
     */
    val running: Boolean
        get() = progress != null && progress.state != DownloadState.QUEUED

    /** İptal edilebilir mi: yalnız gerçekten süren bir iş. */
    val canCancel: Boolean get() = status == DownloadStatus.ACTIVE && running

    /** "Devam et" / "Yeniden dene" gösterilsin mi? */
    val canStart: Boolean get() = status == DownloadStatus.FAILED || (status == DownloadStatus.ACTIVE && !running)

    /** Silinebilir mi: süren bir indirmenin altından dosya çekmek yarış üretir. */
    val canDelete: Boolean get() = !running
}

/**
 * Satır metinleri — tek yer, Android'siz test edilebilir.
 *
 * Metinler `@StringRes` değil düz metin: bu projede string kaynak katmanı yok (bkz.
 * `EytbRoot.kt`, `ParentScreen.kt`).
 */
internal object DownloadRowText {

    /**
     * Durum satırı: `İndirildi` · `İndiriliyor %42` · `Hata`.
     *
     * Yüzde **canlı ilerlemeden** gelir; ilerleme yoksa yüzde uydurulmaz. `%100` de
     * yazılmaz: kayıt bitene kadar satır "iniyor" demeye devam eder, ve "%100 · iniyor"
     * kendi kendisiyle çelişirdi.
     */
    fun stateText(row: DownloadRow): String =
        when (row.status) {
            DownloadStatus.READY -> "İndirildi"
            DownloadStatus.FAILED -> row.error?.let { "Hata · $it" } ?: "Hata"
            DownloadStatus.NONE -> "Sırada"
            DownloadStatus.ACTIVE -> when {
                // Yalnız eski (mux'lı) satırlar; ADR-0010'dan sonra mux aşaması yok.
                row.progress?.state == DownloadState.MUXING -> "Birleştiriliyor…"
                row.running -> {
                    val fraction = row.progress?.fraction
                    if (fraction == null) {
                        "İndiriliyor…"
                    } else {
                        val percent = (fraction * 100f).roundToInt().coerceIn(0, 99)
                        val left = remainingText(row.progress)
                        if (left == null) "İndiriliyor %$percent" else "İndiriliyor %$percent · $left"
                    }
                }
                // Kuyrukta: ya hiç başlamamış ya da iptal edilmiş. Süren bir iş yok.
                else -> "Sırada"
            }
        }

    /**
     * Alt satır: `Kanal · 720p · 12,4 MB · 12.12 14:32`.
     *
     * Boyut **diskteki** boyuttur ([DownloadRow.bytes]) — defterdeki `bytes` alanına değil
     * dosyanın kendisine dayanıyor (`LocalLibrary` KDoc'u). Tarih, indirmenin bitişi; süren
     * bir satırda son deneme anı.
     *
     * Kalite etiketi **kısaltılıyor**: kayıtta `720p avc1.4d401f` yazıyor (ebeveyne "ne
     * indirildi"yi söyleyen biçim, `DownloadRecord` KDoc'u), ama satırda kodek gürültü — ve
     * cihazda ölçüldü: tam etiketle tarih satırdan taşıp kırpılıyordu. Kodek kayıtta kalır.
     */
    fun detailText(
        row: DownloadRow,
        dateLabel: String,
    ): String =
        listOfNotNull(
            row.channelName?.takeIf { it.isNotBlank() },
            row.quality.substringBefore(' ').takeIf { it.isNotBlank() },
            row.bytes.takeIf { it > 0L }?.let { formatBytes(it) },
            dateLabel.takeIf { it.isNotBlank() },
        ).joinToString(DOT)

    /** Kalan bayt: `3,1 MB kaldı`. Toplam bilinmiyorsa `null` (yüzde de yok). */
    fun remainingText(progress: DownloadProgress?): String? {
        if (progress == null) return null
        if (progress.bytesTotal <= 0L) return null
        val left = (progress.bytesTotal - progress.bytesDone).coerceAtLeast(0L)
        return "${formatBytes(left)} kaldı"
    }

    /**
     * Bayt → okunur boyut. Türkçe ondalık **virgül**: `12,4 MB`.
     *
     * `Formatter.formatShortFileSize` (Android) yerine saf fonksiyon: satır metni
     * emülatörsüz test edilsin. Ayrıca Android'in biçimi cihaz diline göre değişiyor;
     * uygulamanın arayüz dili tek (Türkçe) ve `ParentScreen`'deki sayılar da öyle yazılıyor.
     */
    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return "${oneDecimal(kb)} kB"
        val mb = kb / 1024.0
        if (mb < 1024.0) return "${oneDecimal(mb)} MB"
        return "${oneDecimal(mb / 1024.0)} GB"
    }

    /** Tek ondalık, virgüllü; tam sayıda ondalık yazılmaz (`12 MB`, `3,4 MB`). */
    private fun oneDecimal(value: Double): String {
        val rounded = (value * 10).roundToInt()
        val whole = rounded / 10
        val rest = rounded % 10
        return if (rest == 0) "$whole" else "$whole,$rest"
    }
}

/** Diskteki kaydı arayüz satırına çevirir; ilerleme tahtadan gelir (yoksa `null`). */
internal fun downloadRowOf(
    record: DownloadRecord,
    channelName: String?,
    progress: DownloadProgress?,
): DownloadRow =
    DownloadRow(
        videoId = record.videoId.value,
        title = record.title.ifBlank { record.videoId.value },
        channelName = channelName,
        durationSeconds = record.durationSeconds,
        // Bitti: kaydın baytı değil **diskteki** dosya (`LocalLibrary.usedBytes` aynı
        // gerekçeyle dosyaya bakıyor). Süren satırda inen bayt daha anlamlı.
        bytes = if (record.state.isTerminal) record.bytes else (progress?.bytesDone ?: record.bytes),
        dateMillis = record.completedAt.takeIf { it > 0L } ?: record.createdAt,
        quality = record.quality,
        status = DownloadStatus.of(record),
        state = record.state,
        progress = progress,
        error = record.error,
    )
