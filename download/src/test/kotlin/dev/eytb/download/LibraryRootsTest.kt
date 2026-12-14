package dev.eytb.download

import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Profil kökü + tek seferlik devralma (ADR-0006).
 *
 * İddialar: iki profil **ayrı** defter/dosya görür; eski tek köklü indirmeler ilk açan
 * profile taşınır (kaybolmaz); devralma bir kez olur (ikinci profil boş başlar);
 * profil kimliği yol ayırıcısı taşıyamaz.
 */
class LibraryRootsTest {

    private val base: File = Files.createTempDirectory("eytb-roots").toFile()

    @AfterTest
    fun clean() {
        base.deleteRecursively()
    }

    private fun record(videoId: String) = DownloadRecord(
        videoId = VideoId(videoId),
        channelId = ChannelId("UC1"),
        title = "Başlık",
        durationSeconds = 60,
        quality = "720p",
        bytes = 1_024,
        state = DownloadState.READY,
        tracks = listOf(
            DownloadTrack(TrackKind.VIDEO, TrackContainer.MP4, "$videoId.mp4", 0),
        ),
        attempt = 1,
        createdAt = 1L,
        completedAt = 2L,
    )

    @Test
    fun `each profile reads only its own book`() {
        val a = LocalLibrary(LibraryRoots.profileDirectory(base, "profile-a"))
        val b = LocalLibrary(LibraryRoots.profileDirectory(base, "profile-b"))
        a.ensure()
        b.ensure()

        a.put(record("v1"))

        assertEquals(listOf(VideoId("v1")), a.all().map { it.videoId })
        // Aynı video başka profilde **yok**: "indirdim" bir profile ait.
        assertEquals(emptyList(), b.all())
    }

    @Test
    fun `legacy single root is adopted by the first profile`() {
        val legacy = LocalLibrary(base)
        legacy.ensure()
        legacy.put(record("legacy"))
        File(base, "legacy.mp4").writeText("x")

        val adopted = LocalLibrary(LibraryRoots.profileDirectory(base, "first"))

        assertEquals(listOf(VideoId("legacy")), adopted.all().map { it.videoId })
        assertTrue(File(base, "first/legacy.mp4").isFile)
        assertTrue(!File(base, "legacy.mp4").exists())
    }

    @Test
    fun `adoption happens once, the next profile starts empty`() {
        LocalLibrary(base).apply {
            ensure()
            put(record("legacy"))
        }

        LibraryRoots.profileDirectory(base, "first")
        val second = LocalLibrary(LibraryRoots.profileDirectory(base, "second"))

        assertEquals(emptyList(), second.all())
    }

    @Test
    fun `half downloaded parts move with their owner`() {
        val legacy = LocalLibrary(base)
        legacy.ensure()
        legacy.put(record("legacy"))
        val part = legacy.staging.part("legacy", TrackKind.VIDEO, 1)
        part.writeText("half")

        LibraryRoots.profileDirectory(base, "first")

        assertTrue(File(base, "first/.tmp/${part.name}").isFile)
    }

    @Test
    fun `profile id may not escape the root`() {
        val failed = runCatching { LibraryRoots.profileDirectory(base, "../evil") }
        assertTrue(failed.isFailure)
    }
}
