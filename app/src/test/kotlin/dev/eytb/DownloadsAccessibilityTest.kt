package dev.eytb

import dev.eytb.download.DownloadProgress
import dev.eytb.download.DownloadState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * İndirilenler satırlarının **TalkBack metinleri** (denetim #26).
 *
 * Ölçülen hata: hazır olmayan satırlarda başlık ve künye `cardContentHidden()` ile
 * susturuluyordu ama satıra künye verilmiyordu — TalkBack "İndiriliyor" dışında hiçbir şey
 * söylemiyordu. Eylem düğmeleri de yalnız "Sil"/"İptal" diyordu, hangi satır olduğu belirsizdi.
 * Burada saf fonksiyonların ürettiği cümleler kilitleniyor.
 */
class DownloadsAccessibilityTest {

    private fun row(
        status: DownloadStatus,
        state: DownloadState,
        progress: DownloadProgress? = null,
    ): DownloadRow =
        DownloadRow(
            videoId = "v1",
            title = "Kedi videosu",
            channelName = "Kanal",
            durationSeconds = 60L,
            bytes = 1_024L,
            dateMillis = 0L,
            quality = "720p",
            status = status,
            state = state,
            progress = progress,
            error = null,
        )

    @Test
    fun `satir kunyesi baslik kanal tarih sure ve durumu tek kez soyler`() {
        val text = downloadRowDescription(row(DownloadStatus.READY, DownloadState.READY), "12.12 14:32")

        assertEquals("Kedi videosu, Kanal, 12.12 14:32, 1:00, İndirildi", text)
        assertEquals(1, text.split("Kedi videosu").size - 1, "başlık iki kez okunmaz")
        assertEquals(1, text.split("Kanal").size - 1, "kanal iki kez okunmaz")
    }

    @Test
    fun `suren ve hatali satirlar baslik ve durumu yitirmez`() {
        val running = row(
            DownloadStatus.ACTIVE,
            DownloadState.DOWNLOADING,
            DownloadProgress(DownloadState.DOWNLOADING, bytesDone = 420, bytesTotal = 1_000),
        )
        val runningText = downloadRowDescription(running, "12.12 14:32")
        assertTrue(
            runningText.startsWith("Kedi videosu, Kanal, 12.12 14:32, 1:00, İndiriliyor %42"),
            runningText,
        )

        val failed = row(DownloadStatus.FAILED, DownloadState.FAILED).copy(error = "NETWORK: timeout")
        val failedText = downloadRowDescription(failed, "12.12 14:32")
        assertTrue(failedText.endsWith("Hata · NETWORK: timeout"), failedText)
    }

    @Test
    fun `satir eylemleri hangi indirmeye dokundugunu soyler`() {
        assertEquals(
            "\"Kedi videosu\" indirmesini iptal et",
            downloadActionDescription("Kedi videosu", "İptal"),
        )
        assertEquals(
            "\"Kedi videosu\" indirmesini yeniden dene",
            downloadActionDescription("Kedi videosu", "Yeniden dene"),
        )
        assertEquals(
            "\"Kedi videosu\" indirmesini devam ettir",
            downloadActionDescription("Kedi videosu", "Devam et"),
        )
        assertEquals(
            "\"Kedi videosu\" indirmesini sil",
            downloadActionDescription("Kedi videosu", "Sil"),
        )
    }
}
