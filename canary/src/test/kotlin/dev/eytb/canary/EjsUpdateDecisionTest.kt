package dev.eytb.canary

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** yt-dlp-ejs güncelleme eşiği kararı (ADR-0022) — saf kural. */
class EjsUpdateDecisionTest {

    private val released = LocalDate.of(2026, 12, 5).toEpochDay()

    @Test
    fun `son surum gomuluyle ayniysa guncel`() {
        assertEquals(
            EjsUpdate.UpToDate,
            ejsUpdateDecision(released, todayEpochDay = released + 100, latestIsNewer = false),
        )
    }

    @Test
    fun `yeni surum var ve gomulu 30 gunden eskiyse kirimizi`() {
        assertEquals(
            EjsUpdate.UpdateOverdue,
            ejsUpdateDecision(released, todayEpochDay = released + 30, latestIsNewer = true),
        )
        assertEquals(
            EjsUpdate.UpdateOverdue,
            ejsUpdateDecision(released, todayEpochDay = released + 45, latestIsNewer = true),
        )
    }

    @Test
    fun `yeni surum var ama gomulu 30 gunden gencse yalniz uyari`() {
        assertEquals(
            EjsUpdate.UpdateSoon,
            ejsUpdateDecision(released, todayEpochDay = released + 29, latestIsNewer = true),
        )
        assertEquals(
            EjsUpdate.UpdateSoon,
            ejsUpdateDecision(released, todayEpochDay = released, latestIsNewer = true),
        )
    }

    @Test
    fun `yayin tarihi bilinmiyorsa kirimizi degil uyari`() {
        assertEquals(
            EjsUpdate.UpdateSoon,
            ejsUpdateDecision(null, todayEpochDay = released + 999, latestIsNewer = true),
        )
    }
}
