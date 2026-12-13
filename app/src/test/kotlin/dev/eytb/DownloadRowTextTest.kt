package dev.eytb

import dev.eytb.download.DownloadProgress
import dev.eytb.download.DownloadState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * İndirilenler satırının metinleri ve eylem kuralları (ticket 27).
 *
 * Android'siz: bu yüzden biçimlendirme `Formatter`'a değil saf fonksiyonlara dayanıyor.
 * İddialar ticket'ın üç durumu (`İndirildi` / `İndiriliyor %42` / `Hata`), kalan MB, boyut
 * biçimi ve "hangi eylem görünür" kuralları.
 */
class DownloadRowTextTest {

    private fun row(
        status: DownloadStatus,
        state: DownloadState,
        progress: DownloadProgress? = null,
        bytes: Long = 0L,
        error: String? = null,
        error1: String? = null,
    ) = DownloadRow(
        videoId = "v1",
        title = "Başlık",
        channelName = "Kanal",
        durationSeconds = 60,
        bytes = bytes,
        dateMillis = 0L,
        quality = "720p",
        status = status,
        state = state,
        progress = progress,
        error = error ?: error1,
    )

    @Test
    fun `finished download reads Indirildi`() {
        val text = DownloadRowText.stateText(row(DownloadStatus.READY, DownloadState.READY))

        assertEquals("İndirildi", text)
    }

    @Test
    fun `running download shows percent and remaining`() {
        val progress = DownloadProgress(DownloadState.DOWNLOADING, bytesDone = 420, bytesTotal = 1000)
        val text = DownloadRowText.stateText(row(DownloadStatus.ACTIVE, DownloadState.DOWNLOADING, progress))

        assertEquals("İndiriliyor %42 · 580 B kaldı", text)
    }

    @Test
    fun `unknown total drops the percentage instead of inventing one`() {
        // Content-Range gelmedi: yüzde **yok**. "%0" yazmak, ölçülmemiş bir sayıyı
        // ölçülmüş gibi göstermek olurdu.
        val progress = DownloadProgress(DownloadState.DOWNLOADING, bytesDone = 420, bytesTotal = -1)
        val text = DownloadRowText.stateText(row(DownloadStatus.ACTIVE, DownloadState.DOWNLOADING, progress))

        assertEquals("İndiriliyor…", text)
    }

    @Test
    fun `a running download never claims one hundred percent`() {
        val progress = DownloadProgress(DownloadState.DOWNLOADING, bytesDone = 1000, bytesTotal = 1000)
        val text = DownloadRowText.stateText(row(DownloadStatus.ACTIVE, DownloadState.DOWNLOADING, progress))

        // %100 · iniyor kendi kendisiyle çelişirdi.
        assertTrue(text.startsWith("İndiriliyor %99"), text)
    }

    @Test
    fun `a queued record is not shown as downloading`() {
        // İptal edilen indirme `QUEUED`'a döner; "İndiriliyor" yazmak **yalan** olurdu.
        assertEquals("Sırada", DownloadRowText.stateText(row(DownloadStatus.ACTIVE, DownloadState.QUEUED)))
        val queued = DownloadProgress(DownloadState.QUEUED, 0, -1)
        assertEquals(
            "Sırada",
            DownloadRowText.stateText(row(DownloadStatus.ACTIVE, DownloadState.QUEUED, queued)),
        )
    }

    @Test
    fun `muxing has its own label`() {
        val muxing = DownloadProgress(DownloadState.MUXING, 1000, 1000)
        assertEquals(
            "Birleştiriliyor…",
            DownloadRowText.stateText(row(DownloadStatus.ACTIVE, DownloadState.MUXING, muxing)),
        )
    }

    @Test
    fun `failed download shows the reason`() {
        val text = DownloadRowText.stateText(
            row(DownloadStatus.FAILED, DownloadState.FAILED, error = "NETWORK: timeout"),
        )

        assertEquals("Hata · NETWORK: timeout", text)
    }

    @Test
    fun `detail line joins channel quality size and date`() {
        val detail = DownloadRowText.detailText(
            row(DownloadStatus.READY, DownloadState.READY, bytes = 12_400_000L),
            dateLabel = "12.12 14:32",
        )

        assertEquals("Kanal · 720p · 11,8 MB · 12.12 14:32", detail)
    }

    @Test
    fun `detail line drops empty parts`() {
        val detail = DownloadRowText.detailText(
            row(DownloadStatus.FAILED, DownloadState.FAILED).copy(channelName = null, quality = "", bytes = 0L),
            dateLabel = "",
        )

        assertEquals("", detail)
    }

    @Test
    fun `detail line keeps the codec out of the row`() {
        // Kayıtta `720p avc1.4d401f` yazıyor; satırda yalnız `720p` — cihazda ölçüldü:
        // tam etiketle tarih satırdan taşıyordu.
        val detail = DownloadRowText.detailText(
            row(DownloadStatus.READY, DownloadState.READY, bytes = 1_024L).copy(
                quality = "720p avc1.4d401f",
                channelName = "Kanal",
            ),
            dateLabel = "13:39",
        )

        assertEquals("Kanal · 720p · 1 kB · 13:39", detail)
    }

    @Test
    fun `sizes use turkish decimal comma`() {
        assertEquals("0 B", DownloadRowText.formatBytes(0))
        assertEquals("512 B", DownloadRowText.formatBytes(512))
        assertEquals("2 kB", DownloadRowText.formatBytes(2_048))
        assertEquals("11,8 MB", DownloadRowText.formatBytes(12_400_000))
        assertEquals("1,5 GB", DownloadRowText.formatBytes(1_610_612_736))
    }

    /** Hangi eylemin görüneceği: süren iş **iptal**, duran iş **yeniden**, süren iş **silinemez**. */
    @Test
    fun `actions follow the live state`() {
        val running = row(
            DownloadStatus.ACTIVE,
            DownloadState.DOWNLOADING,
            DownloadProgress(DownloadState.DOWNLOADING, 10, 100),
        )
        assertTrue(running.running)
        assertTrue(running.canCancel)
        assertFalse(running.canStart)
        assertFalse(running.canDelete, "süren indirmenin altından dosya çekilmez")

        val queued = row(DownloadStatus.ACTIVE, DownloadState.QUEUED)
        assertFalse(queued.running)
        assertFalse(queued.canCancel)
        assertTrue(queued.canStart, "iptal edilmiş indirme 'devam et' ile sürer")
        assertTrue(queued.canDelete)

        val failed = row(DownloadStatus.FAILED, DownloadState.FAILED)
        assertTrue(failed.canStart)
        assertTrue(failed.canDelete)

        val done = row(DownloadStatus.READY, DownloadState.READY)
        assertFalse(done.canCancel)
        assertFalse(done.canStart)
        assertTrue(done.canDelete)
    }
}
