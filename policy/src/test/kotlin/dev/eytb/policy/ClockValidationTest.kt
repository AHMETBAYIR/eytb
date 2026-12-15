package dev.eytb.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone

/**
 * Ticket 78 · 79 — **sabit cihaz saat dilimi** ve **sunucu zamanı üst sınırı**.
 *
 * ADR-0012: program penceresi cihazın Android saat diliminden değil, cihaz düzeyinde
 * sabitlenmiş tek dilimden hesaplanır; güvenilir saat doğrulanmış sunucu zamanını
 * geçemez; yeni gün yalnız doğrulanmış zamanla açılır; çevrimdışı evler için PIN
 * arkasında "Saati doğrulanmış say" vanası vardır.
 */
class ClockValidationTest {

    private val izinli = ChannelId("kanal-izinli")
    private val video = VideoId("video-1")
    private val aksam = Window(TimeOfDay(20, 0), TimeOfDay(22, 0))

    private fun profil(
        id: ProfileId = ProfileId.DEFAULT,
        budget: Minutes? = Minutes(30),
        window: Window? = aksam,
    ) = Profile(
        id = id,
        name = "Çocuk",
        position = 0,
        allowList = AllowList(setOf(izinli)),
        budget = budget,
        window = window,
    )

    private fun motor(
        time: FakeTime,
        ledger: BudgetLedger = BudgetLedger(),
        id: ProfileId = ProfileId.DEFAULT,
        budget: Minutes? = Minutes(30),
        window: Window? = aksam,
    ) = PolicyEngine(profil(id, budget, window), ledger, time.clock)

    private fun instant(local: java.time.LocalDateTime): Instant =
        local.atZone(TEST_ZONE).toInstant()

    @Test
    fun `saat dilimi degisikligi pencereyi kaydirmaz`() {
        val original = TimeZone.getDefault()
        try {
            val expected = instant(monday(20, 0))
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
            val first = motor(FakeTime(monday(20, 30))).usage().cycleStart

            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"))
            val second = motor(FakeTime(monday(20, 30))).usage().cycleStart

            // İki farklı cihaz dilimi, aynı sabit dilim (TEST_ZONE) → aynı pencere başlangıcı.
            assertEquals(expected, first)
            assertEquals(expected, second)
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun `sabit dilim profiller arasi ortaktir`() {
        val time = FakeTime(monday(20, 30))
        val ledger = BudgetLedger()
        val ayse = motor(time, ledger, id = ProfileId("p-ayse"))
        val deniz = motor(time, ledger, id = ProfileId("p-deniz"), budget = Minutes(60))

        // Aynı sabit dilim: iki profilin pencere çıpası aynı mutlak ana düşer.
        assertEquals(instant(monday(20, 0)), ayse.usage().cycleStart)
        assertEquals(ayse.usage().cycleStart, deniz.usage().cycleStart)
        assertEquals(TEST_ZONE, time.clock.zone)
    }

    @Test
    fun `varsayilan dilim pin kurulumundaki cihaz dilimidir`() {
        val setupZone = ZoneId.of("Europe/Berlin")

        // İlk kurulum: kayıt yok → o andaki cihaz dilimi kalıcı olur.
        val saved = DeviceTimeZones.resolveOnPinSetup(null, setupZone)
        assertEquals(setupZone, saved)

        // Sonradan cihaz dilimi değişse bile kayıtlı dilim kalıcıdır.
        assertEquals(
            setupZone,
            DeviceTimeZones.resolveOnPinSetup(saved.id, ZoneId.of("America/New_York")),
        )
        // Eski (dilimsiz) kayıttan geçiş: kayıt yoksa cihaz dilimi.
        assertEquals(setupZone, DeviceTimeZones.migrate(null, setupZone))
    }

    @Test
    fun `pin olmadan dilim degistirilemez`() {
        val current = TEST_ZONE

        val refused = DeviceTimeZones.change(current, "UTC", parentUnlocked = false)
        assertEquals(ZoneChange.NotParent, refused)

        val changed = DeviceTimeZones.change(current, "UTC", parentUnlocked = true)
        assertTrue(changed is ZoneChange.Changed)
        changed as ZoneChange.Changed
        assertEquals(current, changed.from)
        assertEquals(ZoneId.of("UTC"), changed.to)
        assertTrue(changed.auditEvent.contains("Saat dilimi değiştirildi"))

        assertEquals(ZoneChange.Unchanged, DeviceTimeZones.change(current, current.id, true))
        assertTrue(DeviceTimeZones.change(current, "gecersiz/yer", true) is ZoneChange.Invalid)
    }

    @Test
    fun `dilim degisince tuketilen sure tasinir`() {
        val ledger = BudgetLedger()
        val time = FakeTime(monday(20, 30))
        val engine = motor(time, ledger)
        engine.recordWatch(Minutes(12))

        val oldKey = BudgetKey(ProfileId.DEFAULT, instant(monday(20, 0)))
        assertEquals(Minutes(12), ledger.consumedIn(oldKey))

        // Sabit dilim İstanbul → UTC: aynı yerel pencere artık başka mutlak an.
        time.clock.setZone(ZoneId.of("UTC"))
        val newKey = BudgetKey(ProfileId.DEFAULT, instant(monday(20, 0)).minusSeconds(3 * 3600))
        ledger.carry(oldKey, newKey)

        assertEquals(Minutes.ZERO, ledger.consumedIn(oldKey))
        assertEquals(Minutes(12), ledger.consumedIn(newKey))
    }

    @Test
    fun `sunucu zamani guvenilir saatin ust siniri`() {
        val time = FakeTime(monday(20, 0))
        time.advance(Duration.ofMinutes(5))
        time.clock.tick()

        // Cihaz yeniden başladı, duvar saati iki gün ileri: köprü saati ileri taşıdı.
        time.reboot(wallAdvancedBy = Duration.ofDays(2))
        val future = time.clock.tick().instant
        assertEquals(instant(monday(20, 5).plusDays(2)), future)

        // Sunucu gerçek zamanı bildiriyor: güvenilir saat onu geçemez.
        val server = instant(monday(20, 10))
        val observation = time.clock.observeServerTime(server)
        assertEquals(server, observation.trusted)
        assertTrue(observation.anomaly is ClockAnomaly.ServerCorrection)

        val tick = time.clock.tick()
        assertEquals(server, tick.instant)
        assertTrue(!tick.instant.isAfter(server))
    }

    @Test
    fun `dogrulanmamis zamanda yeni gun acilmaz`() {
        val time = FakeTime(monday(20, 30))
        val engine = motor(time)
        time.clock.observeServerTime(instant(monday(20, 30)))

        engine.recordWatch(Minutes(30))
        assertTrue(engine.decide(video, izinli) is PolicyDecision.Denied)

        // Aynı boot, 24 saat ilerledi, sunucu yok: yeni gün açılmaz, bütçe yenilenmez.
        time.advance(Duration.ofDays(1))
        assertFalse(time.clock.tick().validated)
        assertEquals(
            PolicyDecision.Denied(DenyReason.BUDGET_EXHAUSTED),
            engine.decide(video, izinli),
        )
        assertEquals(Minutes(30), engine.usage().total)
    }

    @Test
    fun `dogrulanmamis zamanda pencere son dogrulanmis gune gore degerlendirilir`() {
        val time = FakeTime(monday(21, 0))
        val engine = motor(time)
        time.clock.observeServerTime(instant(monday(21, 0)))
        engine.recordWatch(Minutes(10))

        // Ertesi gün 20:30, çevrimdışı. Takvim günü salı ama değerlendirme pazartesi.
        time.advance(Duration.ofHours(23).plusMinutes(30))
        val tick = time.clock.tick()
        assertEquals(LocalDate.of(2026, 12, 15), tick.local.toLocalDate())
        assertEquals(LocalDate.of(2026, 12, 14), tick.policyLocal.toLocalDate())

        assertEquals(instant(monday(20, 0)), engine.usage().cycleStart)
        assertEquals(Minutes(10), engine.usage().total)
        assertTrue(engine.decide(video, izinli) is PolicyDecision.Allowed)
    }

    @Test
    fun `dogrulama tuketilmis sureyi iade etmez`() {
        val time = FakeTime(monday(20, 30))
        val engine = motor(time)
        time.clock.observeServerTime(instant(monday(20, 30)))

        engine.recordWatch(Minutes(30))
        assertTrue(engine.decide(video, izinli) is PolicyDecision.Denied)

        // Duvar saati bir gün ileri + yeniden başlatma; çevrimdışı olduğu için yeni gün yok.
        time.reboot(wallAdvancedBy = Duration.ofDays(1))
        assertTrue(engine.decide(video, izinli) is PolicyDecision.Denied)

        // Çevrimdışıyken geçen süre de son doğrulanmış günün döngüsüne yazılır.
        engine.recordWatch(Minutes(5))

        // Sunucu gerçek zamanı doğruluyor: saat pazartesiye geri kısılır, tüketim durur.
        val observation = time.clock.observeServerTime(instant(monday(21, 0)))
        assertTrue(observation.anomaly is ClockAnomaly.ServerCorrection)
        assertEquals(instant(monday(21, 0)), time.clock.tick().instant)
        assertEquals(Minutes(35), engine.usage().total)
        assertEquals(
            PolicyDecision.Denied(DenyReason.BUDGET_EXHAUSTED),
            engine.decide(video, izinli),
        )
    }

    @Test
    fun `vana yalniz dogrulanmamisken ve pin arkasinda gorunur`() {
        val time = FakeTime(monday(20, 30))
        val tick = time.clock.tick()
        assertFalse(tick.validated, "hiç sunucu doğrulaması yokken zaman doğrulanmış sayılmaz")

        assertTrue(ClockValve.visible(parentUnlocked = true, validated = tick.validated))
        assertFalse(ClockValve.visible(parentUnlocked = false, validated = tick.validated))

        assertEquals(ValveOutcome.NotParent, ClockValve.use(false, tick.validated, tick.instant))
        val accepted = ClockValve.use(true, tick.validated, tick.instant)
        assertTrue(accepted is ValveOutcome.Accepted)
        accepted as ValveOutcome.Accepted
        assertTrue(accepted.auditEvent.contains("Saat doğrulanmış sayıldı"))

        val validatedAt = time.clock.trustParentValidation()
        assertTrue(time.clock.tick().validated)
        assertFalse(ClockValve.visible(parentUnlocked = true, validated = time.clock.tick().validated))
        assertEquals(
            ValveOutcome.AlreadyValidated,
            ClockValve.use(true, true, validatedAt),
        )
    }

    @Test
    fun `yeni gun dogrulanmis zamanla acilir`() {
        val time = FakeTime(monday(20, 30))
        val engine = motor(time)
        var server: Instant? = instant(monday(20, 30))
        val source = ServerTimeSource { server }

        assertTrue(time.clock.observeFrom(source) != null)
        engine.recordWatch(Minutes(30))
        assertTrue(engine.decide(video, izinli) is PolicyDecision.Denied)

        // Çevrimdışı ertesi gün: kaynak yanıt vermiyor.
        server = null
        time.advance(Duration.ofDays(1))
        assertNull(time.clock.observeFrom(source))
        assertTrue(engine.decide(video, izinli) is PolicyDecision.Denied)

        // Çevrimiçi olunca sahte kaynak yeni günü doğruluyor: bütçe açılır.
        server = instant(monday(20, 30).plusDays(1))
        assertTrue(time.clock.observeFrom(source) != null)
        assertTrue(time.clock.tick().validated)
        assertEquals(Minutes.ZERO, engine.usage().total)
        assertEquals(
            PolicyDecision.Allowed(Minutes(30)),
            engine.decide(video, izinli),
        )
    }
}
