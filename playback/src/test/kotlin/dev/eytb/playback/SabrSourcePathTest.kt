package dev.eytb.playback

import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** SABR yolu ayrı bir `SourcePath` değeri: log/rapor ayrımı ve yedek kararı bunu görür. */
class SabrSourcePathTest {

    @Test
    fun `SABR_VOD ayri bir kaynak yolu olarak listelenir`() {
        assertTrue(SourcePath.entries.contains(SourcePath.SABR_VOD))
        assertNotEquals(SourcePath.HLS_VOD, SourcePath.SABR_VOD)
        assertNotEquals(SourcePath.PROGRESSIVE_SINGLE, SourcePath.SABR_VOD)
        assertNotEquals(SourcePath.DASH_MERGED, SourcePath.SABR_VOD)
    }
}
