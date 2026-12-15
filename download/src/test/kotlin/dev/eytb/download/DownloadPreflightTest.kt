package dev.eytb.download

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Ön kontrol — **ilk bayttan önce** verilen karar.
 *
 * İddia: sığmayan bir indirme hiç başlamaz, ve reddin gerekçesi kullanıcının anlayacağı
 * dilde, **sayıyla** yazılır (ADR-0006: "ne kaybedileceğini sayıyla söyler"in yer karşılığı).
 * Karar saf olduğu için burada ne ağ ne dosya sistemi var — bu, `downloads.md` #2'nin
 * "kontrol başlamadan önce olmalı" maddesinin emülatörsüz kanıtı.
 */
class DownloadPreflightTest {

    private val mb = 1024L * 1024L

    private fun known(bytes: Long) = TrackProbe.Known(bytes)

    private fun decide(
        video: Long? = 300 * mb,
        audio: Long? = 10 * mb,
        free: Long = 4_000 * mb,
        used: Long = 0L,
        max: Long = DownloadPipeline.DEFAULT_MAX_BYTES,
    ) = DownloadPreflight.decide(
        video = video?.let { known(it) } ?: TrackProbe.Unknown,
        audio = audio?.let { known(it) } ?: TrackProbe.Unknown,
        freeBytes = free,
        usedBytes = used,
        maxBytes = max,
    )

    @Test
    fun `yer varsa baslar`() {
        assertEquals(DownloadPreflight.Verdict.Proceed, decide())
    }

    @Test
    fun `dvr tahmini boyut on kontrolden gecer`() {
        // Ticket 43: DVR'da toplam boyut sunucuda yok (parçalar ayrı kaynak), `bitrate × süre`
        // tahmini kullanılıyor. Karar **atlanmıyor**: tahmin sığmıyorsa indirme başlamaz.
        val fits = DownloadPreflight.decide(
            video = TrackProbe.Estimated(300 * mb),
            audio = TrackProbe.Estimated(10 * mb),
            freeBytes = 4_000 * mb,
            usedBytes = 0L,
            maxBytes = DownloadPipeline.DEFAULT_MAX_BYTES,
        )
        assertEquals(DownloadPreflight.Verdict.Proceed, fits)

        val refused = DownloadPreflight.decide(
            video = TrackProbe.Estimated(300 * mb),
            audio = TrackProbe.Estimated(10 * mb),
            freeBytes = 100 * mb,
            usedBytes = 0L,
            maxBytes = DownloadPipeline.DEFAULT_MAX_BYTES,
        )
        assertTrue(
            (refused as? DownloadPreflight.Verdict.Refused)?.error?.contains("yer yok") == true,
            "tahmin de olsa yer yoksa reddedilmeli: $refused",
        )
    }

    @Test
    fun `bos alan yetmezse ilk bayttan once reddeder`() {
        val verdict = decide(video = 300 * mb, audio = 10 * mb, free = 100 * mb)

        assertTrue(verdict is DownloadPreflight.Verdict.Refused)
        val error = (verdict as DownloadPreflight.Verdict.Refused).error
        assertTrue(error.contains("yer yok"), "reddin adı 'yer yok' olmalı: $error")
        assertTrue(error.contains("MB"), "gerekçe sayı taşımalı: $error")
        assertTrue(error.contains("310"), "gereken = izlerin toplamı (300 + 10 MB) yazılmalı: $error")
    }

    @Test
    fun `on kontrol izlerin toplamini kullanir`() {
        // ADR-0010: mux kaldırıldı, ikinci kopya yok → gereken = 300 + 10 = 310 MB (2× değil).
        assertEquals(310 * mb, DownloadBudget.required(300 * mb, 10 * mb)!!)

        // Toplamın bir bayt altı → reddet (mux payı uydurulmuyor, tam sınır).
        val tight = decide(video = 300 * mb, audio = 10 * mb, free = 310 * mb - 1)
        assertTrue(tight is DownloadPreflight.Verdict.Refused, "toplam tam sınır olmalı: $tight")

        // Tam gereken + rezerv kadar boş alan → geç. (2× istenseydi 310 MB'lık bir indirme reddedilirdi.)
        // Rezerv şart: indirici ([RangeDownloader.reserveBytes]) her parçadan önce aynı 32 MB'ı sorar.
        val exact = decide(video = 300 * mb, audio = 10 * mb, free = 310 * mb + DownloadBudget.MIN_FREE_BYTES)
        assertEquals(DownloadPreflight.Verdict.Proceed, exact)

        // Rezervin bir bayt altı → reddet: eskiden `max(required, 32 MB)` geçiyordu ve indirme
        // son parçada "yer yok" diye düşüyordu (ön kontrol ile indirici aynı kuralı söylemeli).
        val noReserve = decide(video = 300 * mb, audio = 10 * mb, free = 310 * mb + DownloadBudget.MIN_FREE_BYTES - 1)
        assertTrue(noReserve is DownloadPreflight.Verdict.Refused, "rezerv şart: $noReserve")
    }

    @Test
    fun `alt sinir altinda bos alan reddedilir`() {
        // Küçük video: gereken 1 MB + 1 MB = 2 MB, ama alt sınır 32 MB.
        val verdict = decide(
            video = 1 * mb,
            audio = 1 * mb,
            free = DownloadBudget.MIN_FREE_BYTES - 1,
        )

        assertTrue(verdict is DownloadPreflight.Verdict.Refused)
        assertTrue((verdict as DownloadPreflight.Verdict.Refused).error.contains("yer yok"))
    }

    @Test
    fun `uygulama ust siniri asilirsa reddedilir ve gerekce siniri soyler`() {
        val verdict = decide(
            video = 2_000 * mb,
            audio = 100 * mb,
            free = 100_000 * mb,
            used = 3_000 * mb,
            max = DownloadPipeline.DEFAULT_MAX_BYTES / mb / 1024 * mb, // 5 GB
        )

        assertTrue(verdict is DownloadPreflight.Verdict.Refused)
        val error = (verdict as DownloadPreflight.Verdict.Refused).error
        assertTrue(error.contains("sınır"), "red üst sınırı adıyla söylemeli: $error")
    }

    @Test
    fun `boyut bilinmiyorsa baslatmaz`() {
        val verdict = DownloadPreflight.decide(
            video = known(300 * mb),
            audio = TrackProbe.Unknown,
            freeBytes = 100_000 * mb,
            usedBytes = 0,
            maxBytes = DownloadPipeline.DEFAULT_MAX_BYTES,
        )

        assertTrue(verdict is DownloadPreflight.Verdict.Refused)
        assertTrue((verdict as DownloadPreflight.Verdict.Refused).error.contains("boyut"))
    }

    @Test
    fun `olcum dustuyse hata sinifi korunur`() {
        val verdict = DownloadPreflight.decide(
            video = TrackProbe.Failed(DownloadFailure.HTTP_PERMANENT, "HTTP 404"),
            audio = known(10 * mb),
            freeBytes = 100_000 * mb,
            usedBytes = 0,
            maxBytes = DownloadPipeline.DEFAULT_MAX_BYTES,
        )

        val error = (verdict as DownloadPreflight.Verdict.Refused).error
        assertTrue(error.contains("HTTP_PERMANENT"), "sınıf kayda geçmeli: $error")
        assertTrue(error.contains("404"), "ayrıntı kayda geçmeli: $error")
    }

    @Test
    fun `okunur boyut turkce ondalik kullanir`() {
        assertEquals("0 B", DownloadPreflight.formatBytes(0))
        assertEquals("512 B", DownloadPreflight.formatBytes(512))
        assertEquals("1 kB", DownloadPreflight.formatBytes(1024))
        assertEquals("1,5 kB", DownloadPreflight.formatBytes(1536))
        assertEquals("612,5 MB", DownloadPreflight.formatBytes(642_252_800))
        assertEquals("5 GB", DownloadPreflight.formatBytes(5L * 1024 * 1024 * 1024))
    }
}
