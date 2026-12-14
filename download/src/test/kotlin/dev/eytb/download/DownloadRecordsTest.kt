package dev.eytb.download

import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Defter (`.kitap.tsv`): **bozuk satır çökertmez**, terminal yazım **tek huniden** geçer.
 */
class DownloadRecordsTest {

    @TempDir
    lateinit var root: File

    private val videoId = VideoId("jNQXAC9IVRw")

    private fun record() = DownloadRecord(
        videoId = videoId,
        channelId = ChannelId("UC4QobU6STFB0P71PMvOGN5A"),
        title = "Me at the zoo",
        durationSeconds = 19,
        quality = "720p avc1.4d401f",
        bytes = 1024,
        state = DownloadState.READY,
        attempt = 1,
        createdAt = 1_000,
        completedAt = 2_000,
    )

    /**
     * Bozuk satır **silinmez, karantinaya alınır**; defter kendi kendini onarır.
     *
     * Eski davranış `mapNotNull` ile sessizce düşürmekti: indirme kaybolur, sebep hiçbir
     * yerde durmazdı. Yeni davranış: satır `.kitap.tsv.bozuk`'a aynen yazılır, geçerli
     * satırlar korunur, okuma **istisna fırlatmaz**.
     */
    @Test
    fun `bozuk defter satiri karantinaya alinir`() {
        val file = File(root, DownloadRecords.FILE_NAME)
        val records = DownloadRecords(file)
        records.put(record())

        // Bozuk satır: eksik alanlı (v2'de 14 alan bekleniyor) ve bozuk sayı.
        file.appendText("bozuk-satir\tsadece-iki-alan\n")

        val all = records.all()
        assertEquals(1, all.size, "geçerli satır korunmalı")
        assertEquals(videoId, all.single().videoId)

        val quarantine = File(root, DownloadRecords.QUARANTINE_NAME)
        assertTrue(quarantine.isFile, "karantina dosyası yazılmalı: ${quarantine.name}")
        assertTrue(
            quarantine.readText().contains("bozuk-satir"),
            "bozuk satır kanıtı karantinada durmalı: ${quarantine.readText()}",
        )
        assertFalse(
            file.readText().contains("bozuk-satir"),
            "defter onarılmalı, bozuk satır içinde kalmamalı",
        )
    }

    /** Terminal satırlar [DownloadRecords.finish]'ten geçer; `DOWNLOADING` deftere yazılmaz. */
    @Test
    fun `terminal satir tek huniden gecer`() {
        val records = DownloadRecords(File(root, DownloadRecords.FILE_NAME))

        records.finish(record())
        assertEquals(DownloadState.READY, records.get(videoId)?.state)

        val failed = record().copy(state = DownloadState.FAILED, error = "yer yok: 0 B")
        records.finish(failed)
        assertEquals("yer yok: 0 B", records.get(videoId)?.error)

        assertTrue(
            runCatching { records.finish(record().copy(state = DownloadState.DOWNLOADING)) }
                .isFailure,
            "süren satır deftere yazılmamalı (süreç ölürse 'sonsuza kadar iniyor' kalırdı)",
        )
    }
}
