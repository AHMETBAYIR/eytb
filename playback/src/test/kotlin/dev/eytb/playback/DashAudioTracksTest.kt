package dev.eytb.playback

import dev.eytb.gate.AudioKind
import dev.eytb.gate.AudioTrackStreams
import dev.eytb.gate.StreamTrack
import dev.eytb.gate.VideoStreams
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Dublaj izleri** (2026-12-16): `StreamSources.dash()` videoyu, tüm ses izlerinin
 * manifestlerini birleştirir. Saf liste kuralı burada; kablolama kaynak düzeyinde beklenir.
 */
class DashAudioTracksTest {

    private fun track(itag: Int, video: Boolean = false) =
        StreamTrack(
            url = "https://media.example/$itag",
            itag = itag,
            mimeType = if (video) "video/mp4" else "audio/mp4",
            codecs = if (video) "avc1.4D401F" else "mp4a.40.2",
            bitrate = 1_000_000,
            durationMs = 60_000,
            initRange = null,
            indexRange = null,
            isVideoOnly = video,
        )

    private fun streams(audioTracks: List<AudioTrackStreams> = emptyList()) =
        VideoStreams(
            videoId = VideoId("v1"),
            channelId = ChannelId("c1"),
            title = "başlık",
            durationSeconds = 60,
            audio = track(140),
            video = track(137, video = true),
            audioDashManifest = "<MPD>tek-ses</MPD>",
            videoDashManifest = "<MPD>video</MPD>",
            audioTracks = audioTracks,
        )

    private fun audio(id: String, itag: Int, lang: String, kind: AudioKind) =
        AudioTrackStreams(
            track = track(itag),
            dashManifest = "<MPD>$id</MPD>",
            language = lang,
            name = id,
            kind = kind,
            audioTrackId = id,
        )

    @Test
    fun `dublaj yoksa tek ses manifesti kullanilir - eski davranis`() {
        assertEquals(listOf("<MPD>tek-ses</MPD>"), dashAudioManifestTexts(streams()))
    }

    @Test
    fun `dublaj varsa her izin manifesti sirayla doner - ozgun ilk`() {
        val withDubs =
            streams(
                listOf(
                    audio("en.4", 140, "en", AudioKind.ORIGINAL),
                    audio("ar.3", 140, "ar", AudioKind.DUBBED),
                    audio("tr.3", 140, "tr", AudioKind.DUBBED),
                ),
            )
        assertEquals(
            listOf("<MPD>en.4</MPD>", "<MPD>ar.3</MPD>", "<MPD>tr.3</MPD>"),
            dashAudioManifestTexts(withDubs),
        )
    }

    @Test
    fun `dash kaynagi tum ses izlerini merge eder`() {
        val src = serviceSource("StreamSources.kt")
        assertTrue("dashAudioManifestTexts(streams)" in src, "ses manifestleri tek kaynaktan gelmeli")
        assertTrue("*audioSources.toTypedArray()" in src, "MergingMediaSource'a tüm ses izleri verilmeli")
        assertTrue("audio = factory.createMediaSource(audioManifest" !in src, "tek sesli eski yol kalmamalı")
    }

    private fun serviceSource(name: String): String =
        listOf(
            File("src/main/kotlin/dev/eytb/playback/$name"),
            File("playback/src/main/kotlin/dev/eytb/playback/$name"),
        ).firstOrNull { it.isFile }?.readText()
            ?: error("$name bulunamadı (çalışma dizini ${File(".").absolutePath})")
}
