package dev.eytb.download

import dev.eytb.policy.VideoId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * İlerleme tahtası — arayüzün `%42` ve "kalan MB"yı okuduğu tek yer.
 *
 * Üç iddia: raporlanan ilerleme okunur, **kayıt yoksa `null`** (fail-closed: uydurulmuş
 * `%0` yok), ve kayıt bitince ilerleme düşer.
 */
class DownloadProgressBoardTest {

    private val video = VideoId("abc123")

    @Test
    fun `reported progress is readable`() {
        val board = DownloadProgressBoard()
        board.update(video, DownloadProgress(DownloadState.DOWNLOADING, bytesDone = 42, bytesTotal = 100))

        val progress = board.get(video)
        assertEquals(0.42f, progress?.fraction)
        assertEquals(42L, progress?.bytesDone)
    }

    @Test
    fun `unknown total has no fraction`() {
        // Content-Range gelmedi: yüzde **yok**. Arayüz "İndiriliyor…" yazar, "%0" değil.
        val board = DownloadProgressBoard()
        board.update(video, DownloadProgress(DownloadState.DOWNLOADING, bytesDone = 42, bytesTotal = -1))

        assertNull(board.get(video)?.fraction)
    }

    @Test
    fun `no report reads as null`() {
        assertNull(DownloadProgressBoard().get(video))
    }

    @Test
    fun `finished download drops its progress`() {
        val board = DownloadProgressBoard()
        board.update(video, DownloadProgress(DownloadState.DOWNLOADING, 90, 100))
        board.clear(video)

        assertNull(board.get(video))
        assertEquals(0, board.size)
    }

    @Test
    fun `cancel clears every live row`() {
        val board = DownloadProgressBoard()
        board.update(video, DownloadProgress(DownloadState.DOWNLOADING, 1, 2))
        board.update(VideoId("other"), DownloadProgress(DownloadState.MUXING, 0, -1))

        board.clearAll()

        assertEquals(0, board.size)
    }
}
