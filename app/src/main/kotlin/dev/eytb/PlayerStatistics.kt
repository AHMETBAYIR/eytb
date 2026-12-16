/*
 * eytb — GPL-3.0. Oynatıcı ayarlarındaki **"İstatistikler"** sayfası (2026-12-16).
 *
 * "Meraklısı için" teknik döküm: akış yolu, seçili kalite, video/ses kodek ve MIME türü,
 * bit hızları, kod çözücü adları, çerçeve sayaçları, bant genişliği tahmini, konum/tampon.
 * URL, imza veya video kimliği **yoktur** (ADR-0001: adres arayüze gelmez; içerik sırrı yok).
 * Bu dosya Android tipi içermez; biçimlendirme saf fonksiyonlarla JVM'de test edilir.
 */

package dev.eytb

import dev.eytb.playback.SourcePath
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** İstatistik sayfasının tek satırı: etiket + biçimlenmiş değer. */
data class StatRow(val label: String, val value: String)

/** İstatistik sayfasının bölümü (başlık + satırlar). */
data class StatsSection(val title: String, val rows: List<StatRow>)

/**
 * İstatistik sayfasının anlık görüntüsü — `EytbPlayerScreen` her 250 ms'lik yoklamada
 * tazeler. Saf veri: Media3/Android tipi yok.
 */
data class PlayerStatsSnapshot(
    val sourcePath: SourcePath? = null,
    val qualityOption: String? = null,
    val qualityOptionsCount: Int = 0,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val videoFps: Float = 0f,
    val videoCodec: String? = null,
    /** Örnek MIME türü (`Format.sampleMimeType`; ör. `video/x-vnd.on2.vp9`), yoksa konteyner MIME'ı. */
    val videoMime: String? = null,
    val videoBitrate: Int = 0,
    val videoDecoder: String? = null,
    val videoRenderedFrames: Int = 0,
    val videoDroppedFrames: Int = 0,
    val audioCodec: String? = null,
    /** Örnek MIME türü (ör. `audio/opus`), yoksa konteyner MIME'ı. */
    val audioMime: String? = null,
    val audioBitrate: Int = 0,
    val audioSampleRate: Int = 0,
    val audioChannels: Int = 0,
    val audioLanguage: String? = null,
    val audioDecoder: String? = null,
    val bandwidthEstimateBps: Long = 0L,
    val stateLabel: String? = null,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val isLive: Boolean = false,
    /** Canlı yayın uçtan gecikme; bilinmiyorsa negatif (`C.TIME_UNSET`). */
    val liveOffsetMs: Long = -1L,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val bufferAheadMs: Long = 0L,
    val playbackSpeed: Float = 1f,
)

/** İstatistik sayfasının bölümleri (saf; biçimlendirme burada). */
internal fun playerStatsSections(s: PlayerStatsSnapshot): List<StatsSection> {
    val sections = ArrayList<StatsSection>()

    sections +=
        StatsSection(
            title = "Akış",
            rows =
                listOf(
                    StatRow("Yol", sourcePathLabel(s.sourcePath)),
                    StatRow("Seçili kalite", s.qualityOption?.takeIf { it.isNotBlank() } ?: "—"),
                    StatRow(
                        "Kalite seçeneği",
                        if (s.qualityOptionsCount > 0) "${s.qualityOptionsCount}" else "—",
                    ),
                    StatRow("Canlı", if (s.isLive) "Evet" else "Hayır"),
                ),
        )

    sections +=
        StatsSection(
            title = "Video",
            rows =
                listOf(
                    StatRow("Çözünürlük", resolutionLabel(s.videoWidth, s.videoHeight)),
                    StatRow("Kare hızı", formatFps(s.videoFps)),
                    StatRow("Kodek", s.videoCodec?.takeIf { it.isNotBlank() } ?: "—"),
                    StatRow("MIME türü", s.videoMime?.takeIf { it.isNotBlank() } ?: "—"),
                    StatRow("Bit hızı", formatBitrate(s.videoBitrate.toLong())),
                    StatRow("Kod çözücü", s.videoDecoder?.takeIf { it.isNotBlank() } ?: "—"),
                    StatRow(
                        "Çerçeve",
                        if (s.videoRenderedFrames == 0 && s.videoDroppedFrames == 0) {
                            "—"
                        } else {
                            "${s.videoRenderedFrames} çizildi · ${s.videoDroppedFrames} düşürüldü"
                        },
                    ),
                ),
        )

    sections +=
        StatsSection(
            title = "Ses",
            rows =
                listOf(
                    StatRow("Kodek", s.audioCodec?.takeIf { it.isNotBlank() } ?: "—"),
                    StatRow("MIME türü", s.audioMime?.takeIf { it.isNotBlank() } ?: "—"),
                    StatRow("Bit hızı", formatBitrate(s.audioBitrate.toLong())),
                    StatRow("Örnekleme", formatSampleRate(s.audioSampleRate)),
                    StatRow(
                        "Kanal",
                        if (s.audioChannels > 0) "${s.audioChannels} kanal" else "—",
                    ),
                    StatRow("Dil", s.audioLanguage?.takeIf { it.isNotBlank() } ?: "—"),
                    StatRow("Kod çözücü", s.audioDecoder?.takeIf { it.isNotBlank() } ?: "—"),
                ),
        )

    val playbackRows =
        ArrayList<StatRow>().apply {
            add(StatRow("Durum", s.stateLabel?.takeIf { it.isNotBlank() } ?: "—"))
            add(
                StatRow(
                    "Konum",
                    if (s.durationMs > 0L) {
                        "${formatClock(s.positionMs)} / ${formatClock(s.durationMs)}"
                    } else {
                        formatClock(s.positionMs)
                    },
                ),
            )
            add(
                StatRow(
                    "Tampon",
                    if (s.positionMs == 0L && s.bufferedPositionMs == 0L && s.bufferAheadMs == 0L) {
                        "—"
                    } else {
                        "${formatSeconds(s.bufferAheadMs)} önde" +
                            if (s.bufferedPositionMs > 0L) {
                                " (${formatClock(s.bufferedPositionMs)})"
                            } else {
                                ""
                            }
                    },
                ),
            )
            add(StatRow("Hız", formatSpeed(s.playbackSpeed)))
            if (s.isLive) {
                add(
                    StatRow(
                        "Canlı gecikme",
                        if (s.liveOffsetMs >= 0L) formatSeconds(s.liveOffsetMs) else "—",
                    ),
                )
            }
            add(StatRow("Bant genişliği tahmini", formatBitrate(s.bandwidthEstimateBps)))
        }
    sections += StatsSection(title = "Oynatma", rows = playbackRows)

    return sections
}

/** Akış yolu adı — enum sabitleri kullanıcıya teknik adıyla değil açık etiketle yazılır. */
internal fun sourcePathLabel(path: SourcePath?): String = when (path) {
    SourcePath.DASH_MERGED -> "DASH (birleşik)"
    SourcePath.PROGRESSIVE_MERGED -> "Progressive (birleşik)"
    SourcePath.PROGRESSIVE_SINGLE -> "Progressive (tek dosya)"
    SourcePath.HLS_VOD -> "HLS (kayıt)"
    SourcePath.HLS_LIVE -> "HLS (canlı)"
    SourcePath.SABR_VOD -> "SABR (UMP)"
    null -> "—"
}

private fun resolutionLabel(width: Int, height: Int): String =
    if (width > 0 && height > 0) "$width×$height" else "—"

internal fun formatBitrate(bps: Long): String = when {
    bps <= 0L -> "—"
    bps >= 1_000_000L -> "${oneDecimal(bps / 1_000_000.0)} Mbps"
    else -> "${(bps + 500L) / 1000L} kbps"
}

internal fun formatFps(fps: Float): String = when {
    fps <= 0f -> "—"
    abs(fps - fps.roundToInt()) < 0.01f -> "${fps.roundToInt()} fps"
    else -> "${oneDecimal(fps.toDouble())} fps"
}

internal fun formatSpeed(speed: Float): String = "${oneDecimal(speed.toDouble())}×"

internal fun formatClock(ms: Long): String {
    if (ms < 0L) return "—"
    val totalSeconds = ms / 1000L
    val h = totalSeconds / 3600L
    val m = (totalSeconds % 3600L) / 60L
    val s = totalSeconds % 60L
    return if (h > 0L) "$h:${m.two()}:${s.two()}" else "$m:${s.two()}"
}

internal fun formatSeconds(ms: Long): String =
    if (ms < 0L) "—" else "${oneDecimal(ms / 1000.0)} sn"

private fun formatSampleRate(rate: Int): String = when {
    rate <= 0 -> "—"
    rate % 1000 == 0 -> "${rate / 1000} kHz"
    else -> "${oneDecimal(rate / 1000.0)} kHz"
}

private fun oneDecimal(value: Double): String =
    String.format(Locale.US, "%.1f", value).replace('.', ',')

private fun Long.two(): String = if (this < 10L) "0$this" else toString()
