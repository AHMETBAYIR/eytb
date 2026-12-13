/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/DownloadSheetChoices.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.runtime.Immutable
import dev.eytb.download.DownloadSpec

/*
 * Özellik çıkarımı (ADR-0005 §1) — ve neden bu dosya Flow'unkinden **kısa**:
 *
 * Flow burada bir **kalite kataloğu** işliyor: `DownloadStreamPolicy` ile onlarca
 * çözünürlük/kodek/HDR kombinasyonu, "bu cihazda akıcı oynar mı" filtresi, ses parçası
 * seçimi, dublaj dili tercihi. eytb'de bu katalog **yok** ve olamaz:
 *
 * `GatedContentSource.streams()` bir video için **tek** video ve **tek** ses parçası
 * döndürüyor (`:gate/VideoStreams`, dondurulmuş arayüz); hangi itag'ın seçileceğine
 * `:data-extractor/TrackSelector` karar veriyor (H.264 → 720p tavanı → en yüksek bit hızı,
 * AAC → en yüksek bit hızı). Kaliteyi indirme anında değiştirmek, ya kapıyı genişletmek
 * (ADR-0001) ya da `:gate` DTO'sunu değiştirmek olurdu; ikisi de yasak. Profil "yüksek
 * kalite" anahtarı (ticket 28) tavanı **genel olarak** değiştirir, indirme başına değil.
 *
 * Yani "seçim" tek: kapının verdiği çift. Kalan iş, o çifti **etiketlemek** ve **boyutunu
 * tahmin etmek** — bu dosya tam olarak bunu yapıyor, sheet'ten ayrı ki okunur ve test
 * edilebilir kalsın (Flow'un aynı gerekçesi).
 */

/**
 * One row of the download sheet: the quality the pipeline will write, and its estimated size.
 *
 * [label] Flow'un `qualityLabelWithFrameRate`'ının karşılığı: `720p`, `720p60`. [estimatedBytes]
 * tepe bit hızından hesaplanan bir **üst sınır** ([DownloadSheetChoices.estimatedBytes]).
 */
@Immutable
internal data class DownloadQuality(
    val height: Int,
    val fps: Int,
    val label: String,
    val estimatedBytes: Long,
)

/** What the download sheet offers and opens on, kept apart from the sheet so it can be tested. */
internal object DownloadSheetChoices {

    /** The single quality a gated video downloads in. */
    fun quality(spec: DownloadSpec): DownloadQuality =
        DownloadQuality(
            height = spec.video.height,
            fps = spec.video.fps,
            label = qualityLabel(spec.video.height, spec.video.fps),
            estimatedBytes = estimatedBytes(spec),
        )

    /**
     * `(video + audio) × süre / 8`.
     *
     * `StreamTrack.bitrate` **tepe** bit hızıdır (`:gate/ContentSource.kt`), dolayısıyla bu sayı
     * gerçek dosyadan büyüktür — popup `≈` ile gösteriyor. Alt sınır uydurmak yerine üst sınır
     * vermek bilinçli: "sığar" dedikten sonra yer bitmesi, `LocalLibrary.hasRoomFor`'un
     * engellemek için var olduğu durumdur (ticket 27: başlamadan uyar).
     */
    fun estimatedBytes(spec: DownloadSpec): Long {
        if (spec.durationSeconds <= 0L) return 0L
        val bitsPerSecond = spec.video.bitrate.toLong() + spec.audio.bitrate.toLong()
        return bitsPerSecond * spec.durationSeconds / 8L
    }

    /** Flow: `VideoCodecUtils.qualityLabelWithFrameRate`. */
    fun qualityLabel(height: Int, fps: Int): String =
        when {
            height <= 0 -> "bilinmeyen"
            fps > 30 -> "${height}p$fps"
            else -> "${height}p"
        }

    /**
     * Flow'un `MediaDownloadSheet.resolutionBadge`'i, eşikleri **birebir**: 2160 → `4K`,
     * 1440 → `2K`, 1080 → `HD`, altı rozetsiz. 720p tavanı yüzünden bizde pratikte hep
     * `null` çıkar — rozet uydurmak yerine eşlemeyi olduğu gibi bıraktık.
     */
    fun resolutionBadge(height: Int): String? =
        when {
            height >= 2160 -> "4K"
            height >= 1440 -> "2K"
            height >= 1080 -> "HD"
            else -> null
        }
}
