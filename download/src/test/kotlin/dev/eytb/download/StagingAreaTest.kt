package dev.eytb.download

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * **Yarım dosya asla tamam görünmez** — dosya adı/adım makinesi.
 *
 * Bu testlerin tamamı gerçek dosya sisteminde çalışır (`@TempDir`): "rename atomiktir"
 * iddiası ancak gerçek bir `rename(2)` ile kanıtlanır.
 */
class StagingAreaTest {

    @TempDir
    lateinit var root: File

    private fun staging() = StagingArea(root).also { it.ensureDirs() }

    @Test
    fun `gecici dosyalar tmp altinda ve part uzantili`() {
        val area = staging()

        val video = area.part("vid1", TrackKind.VIDEO, attempt = 1)
        val audio = area.part("vid1", TrackKind.AUDIO, attempt = 1)
        val mux = area.muxPart("vid1", attempt = 1)

        assertEquals(File(area.tmp, "vid1.1.v.part"), video)
        assertEquals(File(area.tmp, "vid1.1.a.part"), audio)
        assertEquals(File(area.tmp, "vid1.1.mp4.part"), mux)
        assertTrue(video.path.contains("/.tmp/"), "geçici dosya .tmp altında olmalı")
    }

    @Test
    fun `son ad yalnizca commit ile dogar`() {
        val area = staging()
        val part = area.part("vid1", TrackKind.VIDEO, 1).apply { writeBytes(ByteArray(1024) { 7 }) }
        val final = area.final("vid1")

        assertFalse(final.exists(), "commit öncesi son ad yok")

        val bytes = area.commit(part, final)

        assertEquals(1024L, bytes)
        assertTrue(final.exists())
        assertFalse(part.exists(), "geçici dosya son adı aldıktan sonra kalmaz")
    }

    @Test
    fun `bos dosya tamamlanmis sayilmaz`() {
        val area = staging()
        val part = area.part("vid1", TrackKind.VIDEO, 1).apply { createNewFile() }

        val error = assertThrows(IllegalStateException::class.java) {
            area.commit(part, area.final("vid1"))
        }

        assertTrue(error.message!!.contains("boş"))
        assertFalse(area.final("vid1").exists())
    }

    @Test
    fun `olmayan gecici dosya commit edilemez`() {
        val area = staging()

        assertThrows(IllegalStateException::class.java) {
            area.commit(File(area.tmp, "yok.part"), area.final("vid1"))
        }
    }

    @Test
    fun `ayni ada commit eski dosyayi atomik olarak degistirir`() {
        val area = staging()
        val final = area.final("vid1").apply { writeText("eski") }
        val part = area.part("vid1", TrackKind.VIDEO, 2).apply { writeText("yeni") }

        area.commit(part, final)

        assertEquals("yeni", final.readText())
    }

    @Test
    fun `sweep bos part dosyalarini her yasta siler`() {
        val area = staging()
        val empty = area.part("vid1", TrackKind.VIDEO, 1).apply { createNewFile() }
        val filled = area.part("vid2", TrackKind.VIDEO, 1).apply { writeBytes(ByteArray(16)) }

        val deleted = area.sweep(now = System.currentTimeMillis(), maxAgeMs = 7 * 24 * 3600_000L)

        assertTrue(deleted.contains(empty))
        assertTrue(filled.exists(), "dolu ve taze dosya silinmez")
    }

    @Test
    fun `sweep canli olmayan eski dosyayi siler canliyi korur`() {
        val area = staging()
        val stale = area.part("vid1", TrackKind.VIDEO, 1).apply {
            writeBytes(ByteArray(16))
            setLastModified(1_000L)
        }
        val live = area.part("vid2", TrackKind.VIDEO, 1).apply {
            writeBytes(ByteArray(16))
            setLastModified(1_000L)
        }

        val deleted = area.sweep(
            now = System.currentTimeMillis(),
            maxAgeMs = 1000,
            isLive = { it.name.startsWith("vid2.") },
        )

        assertTrue(deleted.contains(stale))
        assertFalse(deleted.contains(live))
        assertTrue(live.exists())
    }

    @Test
    fun `cift yolunda iki dosya ayri adlar alir`() {
        val area = staging()
        val video = area.part("vid1", TrackKind.VIDEO, 1).apply { writeBytes(ByteArray(8) { 1 }) }
        val audio = area.part("vid1", TrackKind.AUDIO, 1).apply { writeBytes(ByteArray(4) { 2 }) }

        area.commit(video, area.pair("vid1", TrackKind.VIDEO))
        area.commit(audio, area.pair("vid1", TrackKind.AUDIO))

        assertEquals(2, area.playableFiles("vid1", MuxPath.PAIRED).count { it.isFile })
        assertNotNull(area.playableFiles("vid1", MuxPath.MUXED).firstOrNull())
        assertFalse(area.final("vid1").exists())
    }
}

/**
 * Durum makinesi: geçişler açık ve test edilebilir.
 *
 * `READY`'den geri dönüş olmaması bilinçli: "indirilmiş dosya yeniden indiriliyor" durumu
 * ayrı bir denemedir, oynatılabilir dosyanın durumunu bozamaz.
 */
class DownloadStateTest {

    @Test
    fun `mutlu yol`() {
        assertEquals(DownloadState.DOWNLOADING, DownloadState.QUEUED.advance(DownloadState.DOWNLOADING))
        assertEquals(DownloadState.MUXING, DownloadState.DOWNLOADING.advance(DownloadState.MUXING))
        assertEquals(DownloadState.READY, DownloadState.MUXING.advance(DownloadState.READY))
        assertTrue(DownloadState.READY.isPlayable)
    }

    @Test
    fun `mux basarisizsa cift terminali`() {
        assertTrue(DownloadState.MUXING.canGoTo(DownloadState.PAIRED))
        assertTrue(DownloadState.PAIRED.isPlayable)
    }

    @Test
    fun `indirme iptal edilirse kuyruga doner`() {
        assertTrue(DownloadState.DOWNLOADING.canGoTo(DownloadState.QUEUED))
    }

    @Test
    fun `terminal durumdan geri donus yok`() {
        assertFalse(DownloadState.READY.canGoTo(DownloadState.DOWNLOADING))
        assertFalse(DownloadState.PAIRED.canGoTo(DownloadState.QUEUED))
        assertThrows(IllegalStateException::class.java) {
            DownloadState.READY.advance(DownloadState.DOWNLOADING)
        }
    }

    @Test
    fun `basarisizlik yeniden denenebilir`() {
        assertTrue(DownloadState.FAILED.canGoTo(DownloadState.QUEUED))
        assertFalse(DownloadState.FAILED.canGoTo(DownloadState.MUXING))
    }

    @Test
    fun `kuyruktan dogrudan ready olamaz`() {
        assertFalse(DownloadState.QUEUED.canGoTo(DownloadState.READY))
        assertFalse(DownloadState.QUEUED.canGoTo(DownloadState.PAIRED))
    }
}

class DownloadBudgetTest {

    @Test
    fun `gereken yer izlerin toplamidir`() {
        // ADR-0010: mux kaldırıldı, ikinci kopya yok → 250 000 + 50 000 (2× değil).
        assertEquals(300_000L, DownloadBudget.required(250_000, 50_000))
    }

    @Test
    fun `iz demetinin toplami`() {
        assertEquals(300_000L, DownloadBudget.total(listOf(250_000L, 50_000L)))
        assertNull(DownloadBudget.total(emptyList()))
        assertNull(DownloadBudget.total(listOf(0L, 0L)))
    }

    @Test
    fun `olculemeyen boyut baslatmaz`() {
        assertNull(DownloadBudget.required(0, 1000))
        assertFalse(DownloadBudget.fits(Long.MAX_VALUE, null))
    }

    @Test
    fun `alt sinir tek basina yetmez`() {
        // 1 MB gerekli ama 32 MB alt sınır: mux ve sistem için pay yok.
        assertFalse(DownloadBudget.fits(10L * 1024 * 1024, DownloadBudget.required(512_000, 512_000)))
        assertTrue(DownloadBudget.fits(DownloadBudget.MIN_FREE_BYTES + 2_000_000L, DownloadBudget.required(1_000_000, 0)))
    }
}
