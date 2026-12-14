package dev.eytb.download

import dev.eytb.gate.ByteRange
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Kuyruk: **tek işçi, sıralı başlama** — ikinci istek kaybolmaz ([DownloadQueue]). */
class DownloadQueueTest {

    private val a = VideoId("aaaaaaaaaaa")
    private val b = VideoId("bbbbbbbbbbb")
    private val c = VideoId("ccccccccccc")

    /**
     * Ölçülen şey: ikinci istek **kuyruğa girer**, süren iş bitince **sırayla** başlar ve
     * aynı anda iki iş asla "süren" sayılmaz (`active()` tek).
     */
    @Test
    fun `ikinci indirme kuyruga girer ve sirayla baslar`() {
        val queue = DownloadQueue()

        assertEquals(SubmitResult.Started, queue.submit(DownloadJob(a, "video-136")))
        assertEquals(a, queue.active()?.video)

        val second = queue.submit(DownloadJob(b))
        assertTrue(second is SubmitResult.Queued, "ikinci istek sıraya girmeli: $second")
        assertEquals(1, (second as SubmitResult.Queued).position)
        // Kuyrukta beklerken **süren iş değişmez**: paralel indirme yok.
        assertEquals(a, queue.active()?.video, "sıraya girmek süren işi değiştirmemeli")
        assertEquals(listOf(b), queue.pending().map { it.video })

        // Aynı video ikinci kez: kuyrukta iki kez durmaz, hata da değil.
        assertEquals(SubmitResult.AlreadyWaiting, queue.submit(DownloadJob(b)))
        assertEquals(1, queue.size())

        // Birinci bitti: sıradaki **devralır**.
        assertEquals(b, queue.finished()?.video)
        assertEquals(b, queue.active()?.video)
        assertEquals(SubmitResult.AlreadyRunning, queue.submit(DownloadJob(b)))
        assertNull(queue.finished())
        assertEquals(SubmitResult.Started, queue.submit(DownloadJob(c)))
        assertEquals(c, queue.active()?.video)
    }

    /** İptal: süren iş **ve** sıra düşer — iptalden sonra arkadan gelen başlamaz. */
    @Test
    fun `iptal kuyrugu de temizler`() {
        val queue = DownloadQueue()
        queue.submit(DownloadJob(a))
        queue.submit(DownloadJob(b))

        assertEquals(a, queue.cancel()?.video)
        assertNull(queue.active())
        assertTrue(queue.pending().isEmpty(), "iptalden sonra bekleyen kalmamalı")
        assertNull(queue.finished())
    }
}
