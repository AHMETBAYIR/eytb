package dev.eytb

import dev.eytb.playback.SourcePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * "İstatistikler" sayfasının saf biçimlendirme kuralları (2026-12-16). URL/adres alanı
 * modelde yoktur — istatistik sayfası içerik sırrı taşımaz (ADR-0001).
 */
class PlayerStatisticsTest {

    private fun row(s: PlayerStatsSnapshot, section: String, label: String): String =
        playerStatsSections(s)
            .first { it.title == section }
            .rows
            .first { it.label == label }
            .value

    private fun labels(s: PlayerStatsSnapshot): List<Pair<String, String>> =
        playerStatsSections(s).flatMap { section -> section.rows.map { section.title to it.label } }

    private fun full() =
        PlayerStatsSnapshot(
            sourcePath = SourcePath.SABR_VOD,
            qualityOption = "video-243 · 360p · vp9 · 235 kbps",
            qualityOptionsCount = 4,
            videoWidth = 640,
            videoHeight = 360,
            videoFps = 30f,
            videoCodec = "vp09.00.21.08",
            videoMime = "video/x-vnd.on2.vp9",
            videoBitrate = 235_000,
            videoDecoder = "c2.qti.vp9.decoder",
            videoRenderedFrames = 1200,
            videoDroppedFrames = 3,
            audioCodec = "opus",
            audioMime = "audio/opus",
            audioBitrate = 128_000,
            audioSampleRate = 48_000,
            audioChannels = 2,
            audioLanguage = "tr",
            audioDecoder = "c2.android.opus.decoder",
            bandwidthEstimateBps = 9_300_000L,
            stateLabel = "Oynatılıyor",
            isPlaying = true,
            isLoading = false,
            isLive = false,
            positionMs = 75_000L,
            durationMs = 522_000L,
            bufferedPositionMs = 108_000L,
            bufferAheadMs = 33_000L,
            playbackSpeed = 1f,
        )

    @Test
    fun `tam anlik goruntude bolumler ve teknik degerler uretilir`() {
        val s = full()
        val sections = playerStatsSections(s)
        assertEquals(listOf("Akış", "Video", "Ses", "Oynatma"), sections.map { it.title })
        assertEquals("SABR (UMP)", row(s, "Akış", "Yol"))
        assertEquals("video-243 · 360p · vp9 · 235 kbps", row(s, "Akış", "Seçili kalite"))
        assertEquals("4", row(s, "Akış", "Kalite seçeneği"))
        assertEquals("Hayır", row(s, "Akış", "Canlı"))
        assertEquals("640×360", row(s, "Video", "Çözünürlük"))
        assertEquals("30 fps", row(s, "Video", "Kare hızı"))
        assertEquals("vp09.00.21.08", row(s, "Video", "Kodek"))
        // Etiket "MIME türü": ExoPlayer `sampleMimeType`'ı örnek türünü verir (`video/webm` gibi
        // konteyner değil) — etiket yanlış olmasın diye konteyner denmez.
        assertEquals("video/x-vnd.on2.vp9", row(s, "Video", "MIME türü"))
        assertEquals("235 kbps", row(s, "Video", "Bit hızı"))
        assertEquals("c2.qti.vp9.decoder", row(s, "Video", "Kod çözücü"))
        assertEquals("1200 çizildi · 3 düşürüldü", row(s, "Video", "Çerçeve"))
        assertEquals("opus", row(s, "Ses", "Kodek"))
        assertEquals("audio/opus", row(s, "Ses", "MIME türü"))
        assertEquals("128 kbps", row(s, "Ses", "Bit hızı"))
        assertEquals("48 kHz", row(s, "Ses", "Örnekleme"))
        assertEquals("2 kanal", row(s, "Ses", "Kanal"))
        assertEquals("tr", row(s, "Ses", "Dil"))
        assertEquals("c2.android.opus.decoder", row(s, "Ses", "Kod çözücü"))
        assertEquals("Oynatılıyor", row(s, "Oynatma", "Durum"))
        assertEquals("1:15 / 8:42", row(s, "Oynatma", "Konum"))
        assertEquals("33,0 sn önde (1:48)", row(s, "Oynatma", "Tampon"))
        assertEquals("1,0×", row(s, "Oynatma", "Hız"))
        assertEquals("9,3 Mbps", row(s, "Oynatma", "Bant genişliği tahmini"))
        // Canlı olmayan videoda canlı gecikme satırı yok.
        assertTrue(labels(s).none { it.second == "Canlı gecikme" })
    }

    @Test
    fun `bos anlik goruntude degerler tire olur - uydurma yok`() {
        val s = PlayerStatsSnapshot()
        assertEquals("—", row(s, "Akış", "Yol"))
        assertEquals("—", row(s, "Akış", "Seçili kalite"))
        assertEquals("—", row(s, "Video", "Çözünürlük"))
        assertEquals("—", row(s, "Video", "Kare hızı"))
        assertEquals("—", row(s, "Video", "Çerçeve"))
        assertEquals("—", row(s, "Ses", "Örnekleme"))
        assertEquals("—", row(s, "Oynatma", "Tampon"))
        assertEquals("0:00", row(s, "Oynatma", "Konum"))
        assertEquals("—", row(s, "Oynatma", "Bant genişliği tahmini"))
        assertTrue(labels(s).none { it.second == "Canlı gecikme" })
    }

    @Test
    fun `canli yayinda gecikme satiri ve saat bicimi`() {
        val live =
            full().copy(
                isLive = true,
                liveOffsetMs = 4_500L,
                durationMs = 0L,
                positionMs = 3_723_000L,
                bufferAheadMs = 0L,
                bufferedPositionMs = 0L,
            )
        assertEquals("Evet", row(live, "Akış", "Canlı"))
        assertEquals("4,5 sn", row(live, "Oynatma", "Canlı gecikme"))
        assertEquals("1:02:03", row(live, "Oynatma", "Konum"))
        assertEquals("0,0 sn önde", row(live, "Oynatma", "Tampon"))
    }

    @Test
    fun `akis yolu etiketleri ve ornekleme bicimi`() {
        assertEquals("DASH (birleşik)", sourcePathLabel(SourcePath.DASH_MERGED))
        assertEquals("HLS (kayıt)", sourcePathLabel(SourcePath.HLS_VOD))
        assertEquals("HLS (canlı)", sourcePathLabel(SourcePath.HLS_LIVE))
        assertEquals("Progressive (tek dosya)", sourcePathLabel(SourcePath.PROGRESSIVE_SINGLE))
        assertEquals("Progressive (birleşik)", sourcePathLabel(SourcePath.PROGRESSIVE_MERGED))
        assertEquals("SABR (UMP)", sourcePathLabel(SourcePath.SABR_VOD))
        assertEquals("—", sourcePathLabel(null))

        assertEquals("1,5 Mbps", formatBitrate(1_500_000L))
        assertEquals("128 kbps", formatBitrate(128_400L))
        assertEquals("—", formatBitrate(0L))
        assertEquals("60 fps", formatFps(60f))
        assertEquals("30,0 fps", formatFps(29.97f))
        assertEquals("—", formatFps(0f))
        assertEquals("1:02:03", formatClock(3_723_000L))
        assertEquals("0:05", formatClock(5_000L))
        assertEquals("1,5×", formatSpeed(1.5f))

        val r = full().copy(audioSampleRate = 44_100)
        assertEquals("44,1 kHz", row(r, "Ses", "Örnekleme"))
    }

    @Test
    fun `model adres veya video kimligi tasimaz`() {
        val fields = PlayerStatsSnapshot::class.java.declaredFields.map { it.name.lowercase() }
        listOf("url", "uri", "signature", "token").forEach { forbidden ->
            assertTrue(
                fields.none { it.contains(forbidden) },
                "PlayerStatsSnapshot içinde '$forbidden' alanı olmamalı: $fields",
            )
        }
        listOf("videoid", "channelid", "mediaid").forEach { forbidden ->
            assertTrue(forbidden !in fields, "PlayerStatsSnapshot içinde '$forbidden' olmamalı: $fields")
        }
    }
}
