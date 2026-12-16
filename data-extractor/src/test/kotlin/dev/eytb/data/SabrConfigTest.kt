package dev.eytb.data

import com.grack.nanojson.JsonParser
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SabrConfigTest {

    @Test
    fun `parses server abr url ustreamer config and adaptive formats`() {
        val json = JsonParser.`object`().from(
            """
            {
              "streamingData": {
                "serverAbrStreamingUrl": "https://rr7---sn-test.googlevideo.com/videoplayback?sabr=1&n=raw",
                "adaptiveFormats": [
                  {
                    "itag": 243,
                    "mimeType": "video/webm; codecs=\"vp9\"",
                    "width": 640,
                    "height": 360,
                    "fps": 30,
                    "bitrate": 235790,
                    "url": "https://rr1---sn-test.googlevideo.com/videoplayback?itag=243&n=raw",
                    "lastModified": "1652616514065371",
                    "initRange": {"start": "0", "end": "219"},
                    "indexRange": {"start": "220", "end": "1196"}
                  },
                  {
                    "itag": 251,
                    "mimeType": "audio/webm; codecs=\"opus\"",
                    "bitrate": 138052,
                    "lastModified": "1652616485380067",
                    "initRange": {"start": "0", "end": "258"},
                    "indexRange": {"start": "259", "end": "748"},
                    "audioChannels": 2,
                    "audioSampleRate": "48000"
                  }
                ]
              },
              "playerConfig": {
                "mediaCommonConfig": {
                  "mediaUstreamerRequestConfig": {
                    "videoPlaybackUstreamerConfig": "AQIDBAU"
                  }
                }
              }
            }
            """.trimIndent(),
        )
        val config = SabrConfig.fromPlayerResponse(json)
        assertEquals(
            "https://rr7---sn-test.googlevideo.com/videoplayback?sabr=1&n=raw",
            config?.serverAbrStreamingUrl,
        )
        // Base64url, eksik '=' dolgusu tamamlanarak çözülür: AQIDBAU → [1,2,3,4,5]
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), config?.videoPlaybackUstreamerConfig)

        val formats = config?.formats.orEmpty()
        assertEquals(listOf(243, 251), formats.map { it.itag })

        val video = formats[0]
        assertEquals("video/webm; codecs=\"vp9\"", video.mimeType)
        assertEquals("vp9", video.codecs)
        assertEquals(640, video.width)
        assertEquals(360, video.height)
        assertEquals(235_790, video.bitrate)
        assertEquals(30, video.fps)
        assertEquals("https://rr1---sn-test.googlevideo.com/videoplayback?itag=243&n=raw", video.url)
        assertEquals(1_652_616_514_065_371L, video.lastModified)
        assertEquals(SabrByteRange(0, 219), video.initRange)
        assertEquals(SabrByteRange(220, 1196), video.indexRange)

        val audio = formats[1]
        assertEquals("opus", audio.codecs)
        assertEquals(2, audio.audioChannels)
        assertEquals(48_000, audio.audioSampleRate)
        assertEquals(SabrByteRange(0, 258), audio.initRange)
        assertEquals(SabrByteRange(259, 748), audio.indexRange)
    }

    @Test
    fun `base64url with url safe characters decodes without padding`() {
        val json = JsonParser.`object`().from(
            """
            {
              "streamingData": {
                "serverAbrStreamingUrl": "https://rr1.example.invalid/videoplayback?sabr=1",
                "adaptiveFormats": []
              },
              "playerConfig": {
                "mediaCommonConfig": {
                  "mediaUstreamerRequestConfig": {
                    "videoPlaybackUstreamerConfig": "__8"
                  }
                }
              }
            }
            """.trimIndent(),
        )
        val config = SabrConfig.fromPlayerResponse(json)
        assertArrayEquals(byteArrayOf(0xff.toByte(), 0xff.toByte()), config?.videoPlaybackUstreamerConfig)
        assertTrue(config?.formats?.isEmpty() == true)
    }

    @Test
    fun `returns null when required fields are missing`() {
        val noUrl = JsonParser.`object`().from(
            """
            {
              "streamingData": {"adaptiveFormats": []},
              "playerConfig": {"mediaCommonConfig": {"mediaUstreamerRequestConfig":
                {"videoPlaybackUstreamerConfig": "AQID"}}}
            }
            """.trimIndent(),
        )
        assertNull(SabrConfig.fromPlayerResponse(noUrl))

        val blankUrl = JsonParser.`object`().from(
            """
            {
              "streamingData": {"serverAbrStreamingUrl": "  ", "adaptiveFormats": []},
              "playerConfig": {"mediaCommonConfig": {"mediaUstreamerRequestConfig":
                {"videoPlaybackUstreamerConfig": "AQID"}}}
            }
            """.trimIndent(),
        )
        assertNull(SabrConfig.fromPlayerResponse(blankUrl))

        val noConfig = JsonParser.`object`().from(
            """
            {
              "streamingData": {
                "serverAbrStreamingUrl": "https://rr1.example.invalid/videoplayback",
                "adaptiveFormats": []
              }
            }
            """.trimIndent(),
        )
        assertNull(SabrConfig.fromPlayerResponse(noConfig))

        val badConfig = JsonParser.`object`().from(
            """
            {
              "streamingData": {
                "serverAbrStreamingUrl": "https://rr1.example.invalid/videoplayback",
                "adaptiveFormats": []
              },
              "playerConfig": {"mediaCommonConfig": {"mediaUstreamerRequestConfig":
                {"videoPlaybackUstreamerConfig": "!!!not-base64!!!"}}}
            }
            """.trimIndent(),
        )
        assertNull(SabrConfig.fromPlayerResponse(badConfig))
    }
}
