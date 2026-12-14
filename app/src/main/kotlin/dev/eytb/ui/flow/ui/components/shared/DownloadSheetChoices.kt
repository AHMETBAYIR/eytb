/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/DownloadSheetChoices.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.runtime.Immutable
import dev.eytb.gate.DownloadOption

/*
 * Özellik çıkarımı (ADR-0005 §1) — ticket 33'ten sonra bu dosyanın işi değişti:
 *
 * Eskiden popup **tek** satır gösteriyordu (kapı videoyu tek çift olarak veriyordu), yani
 * buradaki iş "o çifti etiketlemek"ti. Artık seçenek listesi kapıdan geliyor
 * (`VideoStreams.downloadOptions`) ve bu dosyanın işi onu **okunur satırlara** çevirmek:
 *
 * - `seed` çözünürlük satırı  → `720p` · `AV1 · ≈ 42 MB`
 * - yalnız ses satırı        → `Yalnız ses` · `AAC · ≈ 3 MB`
 *
 * Flow'un `DownloadStreamPolicy`'si (onlarca kombinasyon, dublaj dili, HDR) hâlâ **yok** ve
 * olmayacak: listeyi `:data-extractor/TrackSelector` üretiyor (kodek tercihi + cihaz
 * yeteneği), burada yalnız **gösterim** var. Sıra da burada değiştirilmiyor — kapının
 * verdiği sıra (çözünürlük azalan, sonra ses) korunuyor ki "menüde ilk satır" ile
 * "varsayılan seçim" aynı şeyi göstersin.
 */

/**
 * One row of the download sheet, ready to draw.
 *
 * [detail] kodek + tahmini boyut; boyut bilinmiyorsa **hiç yazılmaz** (uydurma `≈` yok).
 * [badge] yalnız çözünürlük rozeti (`HD`, `4K`); ses satırında `null`.
 */
@Immutable
internal data class DownloadChoice(
    val id: String,
    val audioOnly: Boolean,
    val title: String,
    val detail: String,
    val badge: String?,
)

/** What the download sheet offers and opens on, kept apart from the sheet so it can be tested. */
internal object DownloadSheetChoices {

    /**
     * Kapının listesi → satırlar. Sıra **korunur** (kimlikler `DownloadOption.id`): seçim
     * bu kimlikle servise gidiyor ve kimlik indirme anında kapıdan yeniden çözülüyor.
     *
     * @param sizeLabel bayt → `≈ 42 MB`; `Context` gerektirdiği için dışarıdan geliyor
     *   (`Formatter.formatShortFileSize`), böylece bu dosya Android'siz test edilebilir.
     */
    fun choices(
        options: List<DownloadOption>,
        sizeLabel: (Long?) -> String?,
    ): List<DownloadChoice> = options.map { option ->
        DownloadChoice(
            id = option.id,
            audioOnly = option.audioOnly,
            title = title(option),
            detail = detail(option, sizeLabel),
            badge = option.height?.let(::resolutionBadge),
        )
    }

    /** `720p` · `1080p` · `Yalnız ses`. Yükseklik bilinmiyorsa (ses) uydurma `0p` yazılmaz. */
    fun title(option: DownloadOption): String {
        // Yerel değer: `height` başka modülde tanımlı, akıllı tür daraltması oradan geçmiyor.
        val height = option.height
        return when {
            option.audioOnly -> "Yalnız ses"
            height != null && height > 0 -> "${height}p"
            else -> "Video"
        }
    }

    /** `AV1 · ≈ 42 MB` — parçalar `null` ise düşer, ayraç tek başına kalmaz. */
    fun detail(
        option: DownloadOption,
        sizeLabel: (Long?) -> String?,
    ): String = listOfNotNull(
        codecLabel(option.codec).takeIf { it.isNotBlank() },
        sizeLabel(option.approxBytes),
    ).joinToString(" · ")

    /**
     * Kodek ailesi → okunur ad. `avc1` → `H.264` (ebeveynin tanıdığı ad), `mp4a` → `AAC`.
     *
     * Bilinmeyen kodek **olduğu gibi** yazılır: tanımadığımız bir kodeki gizlemek, satırı
     * "kodeksiz" gösterip seçimi yanlış anlatırdı.
     */
    fun codecLabel(codec: String): String {
        val family = codec.substringBefore('.').lowercase()
        return when {
            family.isBlank() -> ""
            family.startsWith("av01") || family.startsWith("av1") -> "AV1"
            family.startsWith("vp9") || family.startsWith("vp09") -> "VP9"
            family.startsWith("avc1") || family.startsWith("avc3") -> "H.264"
            family.startsWith("mp4a") -> "AAC"
            family.startsWith("opus") -> "Opus"
            else -> codec.substringBefore('.').uppercase()
        }
    }

    /**
     * Popup açıldığında **işaretli** satır: cihazın çözebildiği en iyi video seçeneği.
     *
     * \"En iyi\" burada yeniden hesaplanmıyor — liste zaten `TrackSelector`'ın sırasıyla
     * geliyor (çözünürlük azalan, aynı çözünürlükte AV1 → VP9 → H.264) ve **yalnız cihazın
     * çözebildiği kodekler** listede var. Yani ilk video satırı, cihazın en iyi
     * çözebildiği temsildir: politika tek yerde (kapının verdiği sıra), burada kopyası yok.
     *
     * Ses satırı, video yoksa varsayılan olur: seçeneksiz bir popup açmaktan iyidir.
     */
    fun defaultId(options: List<DownloadOption>): String? =
        (options.firstOrNull { !it.audioOnly } ?: options.firstOrNull())?.id

    /**
     * Flow'un `MediaDownloadSheet.resolutionBadge`'i, eşikleri **birebir**: 2160 → `4K`,
     * 1440 → `2K`, 1080 → `HD`, altı rozetsiz. Eşleme olduğu gibi bırakıldı; indirme
     * listesi artık 1080p gösterebildiği için `HD` rozeti gerçekten çizilebiliyor.
     */
    fun resolutionBadge(height: Int): String? =
        when {
            height >= 2160 -> "4K"
            height >= 1440 -> "2K"
            height >= 1080 -> "HD"
            else -> null
        }
}
