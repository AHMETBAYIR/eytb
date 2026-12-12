package dev.eytb.auth

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class RelockPolicyTest {

    private val away = Instant.parse("2026-12-14T20:30:00Z")

    @Test
    fun `arka planda elli dokuz saniye kalmak kilitlemez`() {
        assertFalse(RelockPolicy.shouldRelock(away, away.plus(Duration.ofSeconds(59))))
    }

    @Test
    fun `arka planda altmis saniye kalmak kilitler`() {
        assertTrue(RelockPolicy.shouldRelock(away, away.plus(Duration.ofSeconds(60))))
        assertTrue(RelockPolicy.shouldRelock(away, away.plus(Duration.ofMinutes(30))))
    }

    @Test
    fun `hic arka plana dusmediyse kilitlemez`() {
        assertFalse(RelockPolicy.shouldRelock(awaySince = null, now = away))
    }

    @Test
    fun `sure siniri ayarlanabilir`() {
        val timeout = Duration.ofMinutes(5)

        assertFalse(RelockPolicy.shouldRelock(away, away.plus(Duration.ofMinutes(4)), timeout))
        assertTrue(RelockPolicy.shouldRelock(away, away.plus(Duration.ofMinutes(5)), timeout))
    }
}
