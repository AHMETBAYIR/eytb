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

    @Test
    fun `es zamanli okumalar zaman kaybetmez`() {
        // Gerçek uygulamada saat hem oynatma servisinden hem arayüz geri sayımından
        // okunuyor. Her okuma 1 ms ilerleyen bir sayaçla, 4 iş parçacığı x 500 okuma:
        // senkronizasyon yoksa iki okuma aynı `lastElapsed`'i görür ve ilerleme kaybolur.
        val atom = java.util.concurrent.atomic.AtomicLong(0)
        val base = monday(20, 0)
        val clock = TrustedClock.fresh(
            zone = TEST_ZONE,
            wallNow = { base.atZone(TEST_ZONE).toInstant() },
            elapsedNow = { Duration.ofMillis(atom.incrementAndGet()) },
        )
        val threads = 4
        val perThread = 500
        val workers = (1..threads).map {
            Thread {
                repeat(perThread) { clock.tick() }
            }
        }
        workers.forEach { it.start() }
        workers.forEach { it.join() }

        val expected = Duration.ofMillis((threads * perThread).toLong())
        val elapsed = clock.anchor().trusted.toEpochMilli() - base.atZone(TEST_ZONE).toInstant().toEpochMilli()

        // `fresh()` sayacı bir kez okur; sonrasındaki her okuma 1 ms ilerletir,
        // dolayısıyla toplam ilerleme tam olarak okuma sayısı kadar olmalı.
        assertEquals(expected.toMillis(), elapsed, "eş zamanlı okumalarda zaman kaybı var")
    }

    /**
     * **Boot sayacı bilinmiyorken yeniden başlatma.** Bazı cihazlarda `Settings.Global.BOOT_COUNT`
     * okunamaz; uygulama o zaman `bootNow = -1` verir. Eski kod yeniden başlatma dalına girmiyor,
     * sıfırlanan sayaç yüzünden ilerleme **negatif** oluyor ve güvenilir saat geri gidiyordu —
     * geri giden saat bütçeyi geri verir. Kural: monotonik sayaç tek bir boot içinde asla
     * gerilemez; gerilemişse cihaz yeniden başlamıştır, köprü kurulur.
     */
    @Test
    fun `boot sayaci bilinmiyorken yeniden baslatma kopru kurar saati geri goturmez`() {
        val time = FakeTime(monday(20, 0))
        val clock = TrustedClock.fresh(
            zone = TEST_ZONE,
            wallNow = { time.wall },
            elapsedNow = { time.elapsed },
            bootNow = { -1 }, // BOOT_COUNT okunamıyor
        )
        time.advance(Duration.ofHours(1))
        clock.tick()

        time.reboot(wallAdvancedBy = Duration.ofHours(2))
        val tick = clock.tick()

        assertTrue(tick.suspicious is ClockAnomaly.RebootBridge, "geri giden sayaç = yeniden başlatma")
        assertEquals(monday(23, 0), tick.local)
    }

    @Test
    fun `tek tarafin boot sayaci bilinmiyorsa da kopru kurulur`() {
        // Çıpa boot sayacını biliyordu (86), şimdi okunamıyor (-1); tersi de aynı yol.
        val time = FakeTime(monday(20, 0))
        var boot = 86
        val clock = TrustedClock.fresh(
            zone = TEST_ZONE,
            wallNow = { time.wall },
            elapsedNow = { time.elapsed },
            bootNow = { boot },
        )
        time.advance(Duration.ofMinutes(30))
        clock.tick()

        boot = -1
        time.reboot(wallAdvancedBy = Duration.ofHours(1))
        val tick = clock.tick()

        assertTrue(tick.suspicious is ClockAnomaly.RebootBridge)
        assertEquals(monday(21, 30), tick.local)
    }

    @Test
    fun `boot sayaci bilinmiyorken yeniden baslatmada kopru asla geri gitmez`() {
        val time = FakeTime(monday(20, 0))
        val clock = TrustedClock.fresh(
            zone = TEST_ZONE,
            wallNow = { time.wall },
            elapsedNow = { time.elapsed },
            bootNow = { -1 },
        )
        time.advance(Duration.ofMinutes(10))
        clock.tick()

        // Yeniden başlatma + duvar saatini geri alma: köprü sıfırdan küçük olamaz.
        time.reboot(wallAdvancedBy = Duration.ofHours(-2))
        assertEquals(monday(20, 10), clock.tick().local)
    }
}
