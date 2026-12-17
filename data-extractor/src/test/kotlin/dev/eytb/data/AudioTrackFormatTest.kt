package dev.eytb.data

import com.grack.nanojson.JsonParser
import dev.eytb.gate.AudioKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** `adaptiveFormats[]` → ses izi künyesi (audioTrack + xtags) ayrıştırması. */
class AudioTrackFormatTest {

    @Test
    fun `ses formatinda audioTrack ve xtags okunur - video formatinda bos`() {
        val streaming = JsonParser.`object`().from(
            """
            {"adaptiveFormats":[
              {"itag":140,"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":128000,
               "url":"https://x/a",
               "audioTrack":{"id":"tr.4","displayName":"Turkish original","isAutoDubbed":false},
               "xtags":"ChEKBWFjb250EghvcmlnaW5hbA"},
              {"itag":140,"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":128000,
               "url":"https://x/b",
               "audioTrack":{"id":"en-US.10","displayName":"English (US)","isAutoDubbed":true},
               "xtags":"Cg8KBWFjb250EgZkdWJiZWQ"},
              {"itag":398,"mimeType":"video/mp4; codecs=\"av01.0.05M.08\"","bitrate":900000,
               "url":"https://x/v","width":1280,"height":720,"fps":30}
            ]}
            """.trimIndent(),
        )
        val formats = SabrConfig.adaptiveFormatsOf(streaming)
        assertEquals(3, formats.size)

        val tr = formats[0]
        assertEquals("tr.4", tr.audioTrackId)
        assertEquals("Turkish original", tr.audioTrackName)
        assertEquals(AudioKind.ORIGINAL, tr.audioKind)
        assertEquals("tr", tr.language)
        assertEquals(false, tr.isAutoDubbed)

        val en = formats[1]
        assertEquals("en-US.10", en.audioTrackId)
        assertEquals("English (US)", en.audioTrackName)
        assertEquals(AudioKind.DUBBED, en.audioKind)
        assertEquals("en-US", en.language)
        assertEquals(true, en.isAutoDubbed)

        val video = formats[2]
        assertNull(video.audioTrackId)
        assertEquals(AudioKind.UNKNOWN, video.audioKind)
        assertNull(video.language)
    }
}
