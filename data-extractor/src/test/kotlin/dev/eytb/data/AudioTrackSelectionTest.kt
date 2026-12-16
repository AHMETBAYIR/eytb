package dev.eytb.data

import dev.eytb.gate.AudioKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * **Dublaj gruplaması** (2026-12-16): extractor dublajlı videoda her dil için ayrı ses akışları
 * verir (ölçüm: 23 dil × 5 itag = 115 akış, `audioTrackId` "tr.3" gibi). Gruplama, varsayılan
 * (özgün) seçim ve menü sırası burada pinlenir; dublajsız videoda davranış değişmez.
 */
class AudioTrackSelectionTest {

    private fun info(
        index: Int,
        itag: Int,
        trackId: String?,
        lang: String?,
        kind: AudioKind,
        codec: String = "mp4a.40.2",
        bitrate: Int = 128_000,
        name: String? = null,
        auto: Boolean = false,
    ) = AudioStreamInfo(
        index = index,
        itag = itag,
        codec = codec,
        bitrate = bitrate,
        audioTrackId = trackId,
        language = lang,
        name = name,
        kind = kind,
        isAutoDubbed = auto,
    )

    private fun pick(group: AudioTrackGroup): AudioStreamInfo? =
        group.members.getOrNull(
            TrackSelector.pickAudioIndex(
                group.members.map { TrackSelector.Candidate(it.itag, it.codec, 0, it.bitrate) },
            ) ?: -1,
        )

    @Test
    fun `diller iz kimligine gore gruplanir ve ozgun ilk sirada olur`() {
        val streams = listOf(
            info(0, 139, "ar.3", "ar", AudioKind.DUBBED, "mp4a.40.5", 48_000, "Arabic"),
            info(1, 140, "ar.3", "ar", AudioKind.DUBBED, "mp4a.40.2", 128_000, "Arabic"),
            info(2, 139, "tr.3", "tr", AudioKind.DUBBED, "mp4a.40.5", 48_000, "Turkish"),
            info(3, 140, "tr.3", "tr", AudioKind.DUBBED, "mp4a.40.2", 128_000, "Turkish"),
            info(4, 139, "en.4", "en", AudioKind.ORIGINAL, "mp4a.40.5", 48_000, "English original"),
            info(5, 140, "en.4", "en", AudioKind.ORIGINAL, "mp4a.40.2", 128_000, "English original"),
            info(6, 251, "en.4", "en", AudioKind.ORIGINAL, "opus", 160_000, "English original"),
        )

        val groups = AudioTrackSelection.groups(streams)

        // Sıra: özgün önce, kalanlar dil koduna göre; her izin tüm itag'leri tek grupta.
        assertEquals(listOf("en.4", "ar.3", "tr.3"), groups.map { it.key })
        assertEquals(listOf(139, 140, 251), groups[0].members.map { it.itag })
        assertEquals("en", groups[0].language)
        assertEquals(AudioKind.ORIGINAL, groups[0].kind)
        assertEquals("English original", groups[0].name)
        assertEquals(AudioKind.DUBBED, groups[1].kind)
        assertEquals("ar", groups[1].language)
        // Grup içi format: Opus 160 kbps varken bile AAC (140) seçilir (uyumluluk kuralı).
        assertEquals(140, pick(groups[0])?.itag)
        assertEquals(140, pick(groups[2])?.itag)
    }

    @Test
    fun `dublajsiz videoda tek grup - davranis degismez`() {
        val streams = listOf(
            info(0, 139, null, null, AudioKind.UNKNOWN, "mp4a.40.5", 48_000),
            info(1, 140, null, null, AudioKind.UNKNOWN, "mp4a.40.2", 128_000),
            info(2, 251, null, null, AudioKind.UNKNOWN, "opus", 160_000),
        )

        val groups = AudioTrackSelection.groups(streams)

        assertEquals(1, groups.size)
        assertEquals("default", groups.single().key)
        assertEquals(AudioKind.UNKNOWN, groups.single().kind)
        assertEquals(null, groups.single().language)
        assertEquals(140, pick(groups.single())?.itag)
    }

    @Test
    fun `iz kimligi yoksa dil kodu anahtar olur ve bilinmeyen dil sonda kalir`() {
        val streams = listOf(
            info(0, 140, null, null, AudioKind.UNKNOWN),
            info(1, 140, null, "tr", AudioKind.DUBBED),
            info(2, 140, null, "en", AudioKind.ORIGINAL),
        )

        val groups = AudioTrackSelection.groups(streams)

        assertEquals(listOf("lang:en", "lang:tr", "default"), groups.map { it.key })
    }

    @Test
    fun `otomatik dublaj ve betimleme turu aktarilir`() {
        val streams = listOf(
            info(0, 140, "en.4", "en", AudioKind.ORIGINAL),
            info(1, 140, "en.5", "en", AudioKind.DESCRIPTIVE, name = "English descriptive"),
            info(2, 140, "tr.3", "tr", AudioKind.DUBBED, auto = true, name = "Turkish"),
        )

        val groups = AudioTrackSelection.groups(streams)

        // Özgün önce; kalanlar dil koduna göre (en sonra tr).
        assertEquals(listOf("en.4", "en.5", "tr.3"), groups.map { it.key })
        assertEquals(true, groups.single { it.key == "tr.3" }.isAutoDubbed)
        assertEquals(false, groups.single { it.key == "en.4" }.isAutoDubbed)
        assertEquals(AudioKind.DESCRIPTIVE, groups.single { it.key == "en.5" }.kind)
    }

    @Test
    fun `bos liste bos grup doner`() {
        assertEquals(emptyList<AudioTrackGroup>(), AudioTrackSelection.groups(emptyList()))
    }
}
