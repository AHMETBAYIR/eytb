package dev.eytb

import dev.eytb.playback.BudgetJournal
import dev.eytb.playback.BudgetPersister
import dev.eytb.playback.BudgetSnapshot
import dev.eytb.playback.PlaybackEnforcer
import dev.eytb.playback.SessionAccountant
import dev.eytb.playback.UsageMeter
import dev.eytb.policy.BudgetLedger
import dev.eytb.policy.ProfileId
import dev.eytb.policy.TrustedClock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * **Sıfırlama sonrası geç yazma** (denetim bulgusu): `SessionSupervisor.shutdown()`
 * durdurmayı bekletmediği ve `flushNow()` `running=false` diye senkron yazmaya düştüğü için
 * silinmiş bütçe defteri geri yaratılabiliyordu.
 *
 * Süpervizör JVM'de `start()` çağrılmadan kurulur: `HandlerThread`/`Log` stub'larına hiç
 * dokunulmaz. `shutdown()` ardından `flushNow()` **deftere hiç uzanmamalı** — `profiles`
 * hedef listesi bile istenmemeli.
 */
class ResetShutdownTest {

    private class RecordingJournal : BudgetJournal {
        val writes = AtomicInteger(0)

        override fun read(): List<BudgetSnapshot> = emptyList()

        override fun write(snapshot: BudgetSnapshot) {
            writes.incrementAndGet()
        }

        override fun delete(profile: ProfileId) = Unit
    }

    @Test
    fun `shutdown sonrasi flushNow deftere yazmaz`() {
        val now = Instant.parse("2026-12-15T09:20:00Z")
        val clock = TrustedClock.fresh(
            zone = ZoneId.of("UTC"),
            wallNow = { now },
            elapsedNow = { Duration.ZERO },
            bootNow = { 0 },
        )
        val journal = RecordingJournal()
        val flushTargets = AtomicInteger(0)
        val persister = BudgetPersister(
            journal = journal,
            ledger = BudgetLedger(),
            meter = UsageMeter(profileOf = { ProfileId("p") }, record = { _, _, _ -> }),
            anchorOf = { clock.anchor() },
            // Yazacak döngü yok: eski kodda flush denemesi `profiles()` çağırır, `write`
            // çağırmaz — testin kırmızısı Android `Log` stub'ına değil iddiaya düşer.
            cycleOf = { _, _ -> null },
            profiles = {
                flushTargets.incrementAndGet()
                listOf(ProfileId("p"))
            },
        )
        val supervisor = SessionSupervisor(
            accountant = SessionAccountant(elapsedNow = { 0L }, sink = { _, _ -> }),
            persister = persister,
            enforcer = PlaybackEnforcer(
                decide = { error("kullanılmadı") },
                decideSession = { error("kullanılmadı") },
            ),
            clock = clock,
            onLockChanged = {},
            countsAsChildForeground = { false },
            elapsedNow = { 0L },
        )

        supervisor.shutdown()
        supervisor.flushNow("sıfırlama sonrası")

        assertEquals(
            0,
            flushTargets.get(),
            "shutdown sonrası flushNow deftere uzanmamalı (silinmiş dosyayı geri yaratır)",
        )
        assertEquals(0, journal.writes.get(), "silinmiş deftere geç yazma olmamalı")
    }
}
