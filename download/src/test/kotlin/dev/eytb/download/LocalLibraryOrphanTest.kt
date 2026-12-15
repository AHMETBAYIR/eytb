package dev.eytb.download

import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Kütüphanenin disk muhasebesi: kayıtsız iz dosyaları (yetimler) sayılır ve toplanır. */
class LocalLibraryOrphanTest {

    @TempDir
    lateinit var root: File

    private fun library() = LocalLibrary(root).apply { ensure() }

    private fun record(id: String, state: DownloadState, tracks: List<DownloadTrack> = emptyList()) = DownloadRecord(
        videoId = VideoId(id),
        channelId = ChannelId("UC4QobU6STFB0P71PMvOGN5A"),
        title = id,
        durationSeconds = 19,
        quality = "720p",
        bytes = tracks.sumOf { it.bytes },
        state = state,
        tracks = tracks,
        attempt = 1,
        createdAt = 1,
        completedAt = 0,
        error = null,
        conversion = null,
    )

    @Test
    fun `usedBytes kayitsiz iz dosyalarini sayar`() {
        val library = library()
        File(root, "orphan1.video.mp4").writeBytes(ByteArray(1234))
        File(root, "notes.txt").writeBytes(ByteArray(99))

        assertEquals(1234L, library.usedBytes(), "yetim iz dosyası diskte yer kaplıyor")
    }

    @Test
    fun `recover terminal olmayan kaydın yetim izlerini siler`() {
        val library = library()
        library.put(record("jNQXAC9IVRw", DownloadState.DOWNLOADING))
        val orphan = File(root, "jNQXAC9IVRw.video.mp4").apply { writeBytes(ByteArray(500)) }

        library.recover()

        assertFalse(orphan.exists(), "kayıt referans vermiyor: yarım commit artığı süpürülmeli")
        assertEquals(0L, library.usedBytes())
    }

    @Test
    fun `recover READY kaydın izlerini korur`() {
        val library = library()
        val track = DownloadTrack(TrackKind.VIDEO, TrackContainer.MP4, "jNQXAC9IVRw.video.mp4", 500)
        library.putTerminal(record("jNQXAC9IVRw", DownloadState.READY, tracks = listOf(track)))
        val kept = File(root, "jNQXAC9IVRw.video.mp4").apply { writeBytes(ByteArray(500)) }

        library.recover()

        assertTrue(kept.exists())
        assertEquals(500L, library.usedBytes())
    }
}
