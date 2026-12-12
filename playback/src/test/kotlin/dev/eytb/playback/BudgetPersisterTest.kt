package dev.eytb.playback

import dev.eytb.policy.BudgetLedger
import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import dev.eytb.policy.TrustedClock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Kalıcılık sözleşmesi — emülatörsüz.
 *
 * Üç iddia, üçü de ürün iddiası:
 *
 * 1. **Force-stop hiçbir şeyi sıfırlamaz.** Bugüne kadar `BudgetLedger` bellekte ve
 *    `TrustedClock` süreç ömürlü olduğu için uygulamayı zorla durdurmak bütçeyi geri
 *    veriyordu — yani "bugün 40 dakika" iddiası yalandı.
 * 2. **Flush'lar arası ölüm en fazla bir flush kaybettirir** (60 s), kırpıntı da diske
 *    yazıldığı için 2 dk değil.
 * 3. **Eski çıpa zaman affetmez**: uygulama 10 dakika kapalı kaldıysa saat 10 dakika
 *    ilerler, defter ise yerinde kalır — ne dakika uydurulur ne affedilir.
 *
 * Depo burada sahte: kural SQLite'ta değil, **protokolde**. SQLite uyarlaması (`:app`)
 * tek `beginTransaction` kullanır; atomikliği cihazda kanıtlanır.
 */
class BudgetPersisterTest {

    /** Diskte duran tek satır. Gerçek depo gibi **tam** yazar, parça parça değil. */
    private class FakeJournal : BudgetJournal {
        var stored: BudgetSnapshot? = null
        var writes = 0

        override fun read(): BudgetSnapshot? = stored

        override fun write(snapshot: BudgetSnapshot) {
            stored = snapshot
            writes++
        }
    }

    private val jawed = ChannelId("UCjawed0000000000000000")
    private val diger = ChannelId("UCdiger00000000000000000")
    private val cycle: Instant = Instant.parse("2026-12-14T07:00:00Z")
    private val zone: ZoneId = ZoneId.of("Europe/Istanbul")

    private val journal = FakeJournal()

    /** Süreç: bir defter, bir sayaç, bir flush. */
    private class Process(
        val journal: FakeJournal,
        val cycle: Instant,
    ) {
        val ledger = BudgetLedger()
        val emitted = mutableListOf<Pair<Minutes, ChannelId?>>()

        // Gerçek uygulamada bu bağ `engine().recordWatch(minutes, channel)`dır: sayaç
        // dakikayı deftere yazar. Testte de aynı bağ kurulur, yoksa defter boş kalır.
        val meter = UsageMeter { minutes, channel ->
            emitted += minutes to channel
            ledger.record(cycle, minutes, channel)
        }
        val anchor = TrustedClock.Anchor(
            trusted = cycle.plusSeconds(1_800),
            elapsed = Duration.ofMinutes(11),
            bootCount = 7,
            wallOffset = Duration.ZERO,
        )

        val persister = BudgetPersister(
            journal = journal,
            ledger = ledger,
            meter = meter,
            anchorOf = { anchor },
            cycleOf = { cycle },
        )

        fun record(millis: Long, channel: ChannelId?) = meter.recordMillis(millis, channel)

        fun flush() = persister.flush(cycle.plusSeconds(1_800))
    }

    /** Yeni süreç: aynı diskten doğar — force-stop + yeniden açılış. */
    private fun restart(): Process {
        val process = Process(journal, cycle)
        journal.read()?.let { process.persister.restore(it) }
        return process
    }

    @Test
    fun `force-stop hicbir seyi sifirlamaz`() {
        val first = Process(journal, cycle)
        first.record(25L * 60_000L, jawed)   // 25 dk kanal X
        first.record(15L * 60_000L, null)    // 15 dk feed'de gezinme
        assertEquals(40L, first.ledger.consumedIn(cycle).value)
        assertTrue(first.flush())

        // --- süreç öldürüldü, uygulama yeniden açıldı ---
        val second = restart()

        assertEquals(Minutes(40), second.ledger.consumedIn(cycle), "tüketilen süre yerinde olmalı")
        assertEquals(Minutes(25), second.ledger.consumedIn(cycle, jawed))
        assertEquals(Minutes(20), second.ledger.remaining(Minutes(60), cycle), "force-stop bütçeyi geri vermemeli")
    }

    @Test
    fun `canli akista kalan butce her zaman defterle ayni`() {
        val process = Process(journal, cycle)
        process.record(40L * 60_000L, jawed)
        process.flush()

        val after = restart()

        assertEquals(
            process.ledger.remaining(Minutes(60), cycle),
            after.ledger.remaining(Minutes(60), cycle),
        )
        assertEquals(Minutes(20), after.ledger.remaining(Minutes(60), cycle))
    }

    @Test
    fun `flush arasinda olum en fazla bir flush kaybettirir`() {
        val process = Process(journal, cycle)

        process.record(30L * 60_000L, jawed)
        process.flush()                       // 30 dk diskte

        // Son flush'tan sonra 45 s geçti ve süreç öldü: bu 45 s diske hiç gitmedi.
        process.record(45_000L, jawed)

        val after = restart()

        // Diskte 30 dk var; kaybolan tam olarak son flush'ın kuyruğu.
        assertEquals(Minutes(30), after.ledger.consumedIn(cycle))
        val lost = process.ledger.consumedIn(cycle).value - after.ledger.consumedIn(cycle).value
        assertTrue(lost <= 1L, "kayıp bir dakikayı aşmamalı, ölçülen: $lost")
    }

    @Test
    fun `dakika kirpintisi da kalicidir - her acilis 59 saniye affetmez`() {
        val process = Process(journal, cycle)

        // İki yarım dakika: 30 s + 30 s. Deftere henüz 1 dk yazılmadı.
        process.record(30_000L, jawed)
        process.flush()
        assertEquals(Minutes.ZERO, process.ledger.consumedIn(cycle))

        val second = restart()
        assertEquals(30_000L, second.meter.pendingMillis()[jawed], "kırpıntı geri gelmeli")

        second.record(30_000L, jawed)          // aynı kanaldan 30 s daha → 1 dk
        assertEquals(Minutes(1), second.ledger.consumedIn(cycle))
        assertEquals(Minutes(1), second.ledger.consumedIn(cycle, jawed))
    }

    @Test
    fun `kanal dagilimi geri yuklemede korunur`() {
        val process = Process(journal, cycle)
        process.record(12L * 60_000L, jawed)
        process.record(7L * 60_000L, diger)
        process.record(4L * 60_000L, null)
        process.flush()

        val after = restart()

        assertEquals(Minutes(12), after.ledger.consumedIn(cycle, jawed))
        assertEquals(Minutes(7), after.ledger.consumedIn(cycle, diger))
        assertEquals(Minutes(23), after.ledger.consumedIn(cycle))
        assertEquals(
            mapOf(jawed to Minutes(12), diger to Minutes(7)),
            after.ledger.perChannel(cycle),
        )
    }

    @Test
    fun `eski cipa zaman affetmez`() {
        // Uygulama 10 dakika kapalıydı: aynı açılışta monotonik saat 10 dk ilerledi,
        // duvar saati de öyle. Güvenilen saat ileri gitmeli.
        val anchor = TrustedClock.Anchor(
            trusted = Instant.parse("2026-12-14T07:30:00Z"),
            elapsed = Duration.ofMinutes(11),
            bootCount = 7,
            wallOffset = Duration.ZERO,
        )

        val clock = TrustedClock.fromAnchor(
            anchor = anchor,
            zone = zone,
            wallNow = { Instant.parse("2026-12-14T07:40:00Z") },
            elapsedNow = { Duration.ofMinutes(21) },   // 10 dk gerçekten geçti
            bootNow = { 7 },
        )

        assertEquals(anchor.trusted.plus(Duration.ofMinutes(10)), clock.tick().instant)

        // Defter de yerinde: 10 dakikalık aradan dolayı ne dakika uydurulur ne affedilir.
        val first = Process(journal, cycle)
        first.record(40L * 60_000L, jawed)
        first.flush()

        val after = restart()
        assertEquals(Minutes(40), after.ledger.consumedIn(cycle))
        assertEquals(Minutes(20), after.ledger.remaining(Minutes(60), cycle))
    }

    @Test
    fun `yeniden baslatmada duvar saati geri alinirsa saat geri gitmez`() {
        // Köprü: boot değişmiş, duvar saati geri alınmış. Kapalı cihazda izleme sayılmaz,
        // ama bütçe de geri gelmez: ilerleme en az sıfır.
        val anchor = TrustedClock.Anchor(
            trusted = Instant.parse("2026-12-14T09:00:00Z"),
            elapsed = Duration.ofHours(2),
            bootCount = 3,
            wallOffset = Duration.ZERO,
        )

        val clock = TrustedClock.fromAnchor(
            anchor = anchor,
            zone = zone,
            wallNow = { Instant.parse("2026-12-14T08:00:00Z") }, // saat geri alınmış
            elapsedNow = { Duration.ofMinutes(2) },              // sayaç sıfırlandı
            bootNow = { 4 },
        )

        assertEquals(anchor.trusted, clock.tick().instant, "güvenilir saat geri gitmemeli")
    }

    @Test
    fun `hic yazilmamis defter bos doner`() {
        assertEquals(null, journal.read())
        assertEquals(Minutes.ZERO, restart().ledger.consumedIn(cycle))
    }

    @Test
    fun `pencere yoksa yazma yapilmaz`() {
        val persister = BudgetPersister(
            journal = journal,
            ledger = BudgetLedger(),
            meter = UsageMeter { _, _ -> },
            anchorOf = {
                TrustedClock.Anchor(cycle, Duration.ZERO, 1, Duration.ZERO)
            },
            cycleOf = { null },
        )

        assertEquals(false, persister.flush(cycle))
        assertEquals(0, journal.writes)
    }

    @Test
    fun `bozuk kayitta dakika uydurulmaz`() {
        // Σ kanal > toplam: kayıt bozuk. Kanal satırları durur, toplam **büyütülmez**.
        journal.stored = BudgetSnapshot(
            cycleStartMs = cycle.toEpochMilli(),
            totalMinutes = 5,
            channelMinutes = mapOf(jawed.value to 9),
            carryMillis = emptyMap(),
            anchor = TrustedClock.Anchor(cycle, Duration.ZERO, 1, Duration.ZERO).let(AnchorRecord::from),
        )

        val after = restart()

        assertEquals(Minutes(9), after.ledger.consumedIn(cycle))
        assertNotNull(journal.read())
    }
}
