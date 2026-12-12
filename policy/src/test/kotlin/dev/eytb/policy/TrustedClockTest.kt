package dev.eytb.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class TrustedClockTest {

    @Test
    fun `normal ilerlemede suphe yok`() {
        val time = FakeTime(monday(20, 0))

        time.advance(Duration.ofMinutes(5))
        val tick = time.clock.tick()

        assertNull(tick.suspicious)
        assertEquals(monday(20, 5), tick.local)
    }

    @Test
    fun `duvar saati ileri giderse ileri sicrama kaydedilir ve guvenilen zaman ilerlemez`() {
        val time = FakeTime(monday(20, 0))

        time.moveWallOnly(Duration.ofHours(2))
        val tick = time.clock.tick()

        assertTrue(tick.suspicious is ClockAnomaly.ForwardJump)
        assertEquals(monday(20, 0), tick.local)
    }

    @Test
    fun `duvar saati geri giderse geri sicrama kaydedilir`() {
        val time = FakeTime(monday(20, 0))

        time.moveWallOnly(Duration.ofMinutes(-30))
        val tick = time.clock.tick()

        assertTrue(tick.suspicious is ClockAnomaly.BackwardJump)
        assertEquals(monday(20, 0), tick.local)
    }

    @Test
    fun `sicrama tek seferliktir ikinci okuma temiz doner`() {
        val time = FakeTime(monday(20, 0))

        time.moveWallOnly(Duration.ofHours(2))
        time.clock.tick()

        assertNull(time.clock.tick().suspicious)
    }

    @Test
    fun `cihaz yeniden basladiginda kopru kurulur ve saat geri gitmez`() {
        val time = FakeTime(monday(20, 0))
        time.clock.tick()

        // Cihaz yeniden başladı, duvar saati 2 saat ilerlemiş (kapalıydı).
        time.reboot(wallAdvancedBy = Duration.ofHours(2))
        val tick = time.clock.tick()

        assertTrue(tick.suspicious is ClockAnomaly.RebootBridge)
        assertEquals(monday(22, 0), tick.local)

        // Duvar saati geri gitti: köprü sıfırdan küçük olamaz, saat ilerlemez.
        time.reboot(wallAdvancedBy = Duration.ofHours(-3))
        assertEquals(monday(22, 0), time.clock.tick().local)
    }

    @Test
    fun `kalici cipadan dogan saat kaldigi yerden devam eder`() {
        val time = FakeTime(monday(20, 0))
        time.advance(Duration.ofMinutes(10))
        time.clock.tick()

        val anchor = time.clock.anchor()

        // Süreç öldü, sayaç 5 dakika daha ilerledi, boot aynı.
        time.advance(Duration.ofMinutes(5))
        val reborn = TrustedClock.fromAnchor(
            anchor = anchor,
            zone = TEST_ZONE,
            wallNow = { time.wall },
            elapsedNow = { time.elapsed },
            bootNow = { time.bootCount },
        )

        assertEquals(monday(20, 15), reborn.tick().local)
    }
}
