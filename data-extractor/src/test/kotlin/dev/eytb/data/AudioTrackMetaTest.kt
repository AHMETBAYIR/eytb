package dev.eytb.data

import dev.eytb.gate.AudioKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * **Ses izi künyesi** (2026-12-17): `tv_samsung` dublaj yolu. `audioTrack.id` → dil;
 * `xtags` protobuf `acont` → özgün/dublaj/betimleme. Extractor'ın
 * `YoutubeParsingHelper.extractAudioTrackType` kurallarıyla aynı.
 */
class AudioTrackMetaTest {

    @Test
    fun `audioTrack id oneki dil kodu olur - gecersiz onek yok sayilir`() {
        assertEquals("tr", AudioTrackMeta.languageOf("tr.4"))
        assertEquals("en-US", AudioTrackMeta.languageOf("en-US.10"))
        assertEquals("zh-Hans", AudioTrackMeta.languageOf("zh-Hans.3"))
        assertNull(AudioTrackMeta.languageOf(null))
        assertNull(AudioTrackMeta.languageOf(""))
        assertNull(AudioTrackMeta.languageOf("bad key.1"))
        assertNull(AudioTrackMeta.languageOf("123.1"))
    }

    @Test
    fun `xtags acont degeri turu verir`() {
        // Gerçek protobuf: XTags{xtags:{key:"acont", value:…}} (base64url, dolgusuz).
        assertEquals(AudioKind.ORIGINAL, AudioTrackMeta.kindFromXtags("ChEKBWFjb250EghvcmlnaW5hbA"))
        assertEquals(AudioKind.DUBBED, AudioTrackMeta.kindFromXtags("Cg8KBWFjb250EgZkdWJiZWQ"))
        assertEquals(AudioKind.DUBBED, AudioTrackMeta.kindFromXtags("ChQKBWFjb250EgtkdWJiZWQtYXV0bw"))
        assertEquals(AudioKind.DESCRIPTIVE, AudioTrackMeta.kindFromXtags("ChQKBWFjb250EgtkZXNjcmlwdGl2ZQ"))
        assertEquals(AudioKind.SECONDARY, AudioTrackMeta.kindFromXtags("ChIKBWFjb250EglzZWNvbmRhcnk"))
    }

    @Test
    fun `bozuk veya bilinmeyen xtags patlatmaz - UNKNOWN doner`() {
        assertEquals(AudioKind.UNKNOWN, AudioTrackMeta.kindFromXtags(null))
        assertEquals(AudioKind.UNKNOWN, AudioTrackMeta.kindFromXtags(""))
        assertEquals(AudioKind.UNKNOWN, AudioTrackMeta.kindFromXtags("!!!bozuk"))
        assertEquals(AudioKind.UNKNOWN, AudioTrackMeta.kindFromXtags("Cg8KBWFjb250EgZiaWxtZXk"))
    }
}
