package dev.eytb.download

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue

/**
 * `startForeground` sayacı: **yalnız durum geçişinde** ön plana geçilir.
 *
 * Servisin kendisi (`DownloadService`) Android'e bağlı olduğu için JVM'de koşmaz; karar
 * [ForegroundTransitions] içinde, servis de o sınıfı çağırıyor
 * (`DownloadService.postProgress`). Yani buradaki sayaç, üretimdeki çağrı sayısının
 * kendisidir.
 */
class ForegroundTransitionsTest {

    @Test
    fun `startForeground yalniz durum gecisinde cagrilir`() {
        val transitions = ForegroundTransitions()

        // Üretimdeki çağrı noktası: karar `true` ise `startForeground`, değilse `notify`.
        var starts = 0
        fun update(state: DownloadState) {
            if (transitions.shouldEnter(state)) starts++
        }

        update(DownloadState.QUEUED)
        // Aynı durumda 50 ilerleme güncellemesi: sayaç **artmamalı**.
        repeat(50) { update(DownloadState.QUEUED) }
        assertEquals(1, starts, "aynı durumda ön plana geçilmez")

        update(DownloadState.DOWNLOADING)
        repeat(50) { update(DownloadState.DOWNLOADING) }
        assertEquals(2, starts, "geçiş bir kez ön plana geçirir")

        update(DownloadState.READY)
        update(DownloadState.READY)
        assertEquals(3, starts)

        // Ön plandan çıkış (stopForeground) sonrası aynı durum yine bir **geçiş**tir:
        // yoksa ikinci indirme ön plana hiç geçmez ve servis öldürülür.
        transitions.reset()
        update(DownloadState.READY)
        assertEquals(4, starts)
        assertEquals(4, transitions.entered)
    }
}
