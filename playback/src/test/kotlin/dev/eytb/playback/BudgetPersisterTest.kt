package dev.eytb.playback

import dev.eytb.policy.BudgetKey
import dev.eytb.policy.BudgetLedger
import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import dev.eytb.policy.ProfileId
import dev.eytb.policy.TrustedClock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Kalıcılık sözleşmesi — emülatörsüz.
 *
 * Dört iddia, dördü de ürün iddiası:
 *
 * 1. **Force-stop hiçbir şeyi sıfırlamaz.** `BudgetLedger` bellekte ve `TrustedClock` süreç
 *    ömürlü olduğu için uygulamayı zorla durdurmak bütçeyi geri veriyordu — yani "bugün 40
 *    dakika" iddiası yalandı.
 * 2. **Flush'lar arası ölüm en fazla bir flush kaybettirir** (60 s), kırpıntı da diske
 *    yazıldığı için 2 dk değil.
 * 3. **Eski çıpa zaman affetmez**: uygulama 10 dakika kapalı kaldıysa saat 10 dakika
 *    ilerler, defter ise yerinde kalır — ne dakika uydurulur ne affedilir.
 * 4. **Profiller karışmaz** (ADR-0006): aynı flush iki profili yazar, geri yükleme ikisini
 *    de kendi anahtarına koyar; biri diğerinin dakikasını görmez.
 *
 * Depo burada sahte: kural SQLite'ta değil, **protokolde**. SQLite uyarlaması (`:app`) tek
 * `beginTransaction` kullanır; atomikliği ve `default` profiline göçü cihazda kanıtlanır.
 */
class BudgetPersisterTest {

    /** Diskte duran satırlar. Gerçek depo gibi **profil başına** yazar, parça parça değil. */
    private class FakeJournal : BudgetJournal {
        val stored = LinkedHashMap<ProfileId, BudgetSnapshot>()
        var writes = 0

        override fun read(): List<BudgetSnapshot> = stored.values.toList()

        override fun write(snapshot: BudgetSnapshot) {
            stored[snapshot.profile] = snapshot
            writes++
        }

        override fun delete(profile: ProfileId) {
            stored.remove(profile)
        }
    }

    private val jawed = ChannelId("UCjawed0000000000000000")
    private val diger = ChannelId("UCdiger00000000000000000")
    private val cycle: Instant = Instant.parse("2026-12-14T07:00:00Z")
    private val zone: ZoneId = ZoneId.of("Europe/Istanbul")

    private val ayse = ProfileId.DEFAULT
    private val deniz = ProfileId("p-deniz")

    private val journal = FakeJournal()

    /** Süreç: bir defter (bütün profiller), bir sayaç, bir flush. */
    private class Process(
        val journal: FakeJournal,
        val cycle: Instant,
        val profiles: List<ProfileId>,
    ) {
        val ledger = BudgetLedger()
        val emitted = mutableListOf<Pair<Minutes, ChannelId?>>()

        /** O anki profil — gerçek uygulamada `active_profile`. */
        var active: ProfileId = profiles.first()

        // Gerçek uygulamada bu bağ `engineFor(profil).recordWatch(...)`dır: sayaç dakikayı
        // **kaydedildiği andaki** profilin hanesine yazar.
        val meter = UsageMeter({ active }) { profile, minutes, channel ->
            emitted += minutes to channel
            ledger.record(BudgetKey(profile, cycle), minutes, channel)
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
            cycleOf = { _, _ -> cycle },
            profiles = { profiles },
        )

        fun record(millis: Long, channel: ChannelId?) = meter.recordMillis(millis, channel)

        fun flush() = persister.flush(cycle.plusSeconds(1_800))

        fun consumed(profile: ProfileId = active): Minutes =
            ledger.consumedIn(BudgetKey(profile, cycle))

        fun consumed(profile: ProfileId, channel: ChannelId): Minutes =
            ledger.consumedIn(BudgetKey(profile, cycle), channel)

        fun remaining(budget: Minutes, profile: ProfileId = active): Minutes =
            ledger.remaining(budget, BudgetKey(profile, cycle))
    }

    /** Yeni süreç: aynı diskten doğar — force-stop + yeniden açılış. */
    private fun restart(profiles: List<ProfileId> = listOf(ayse)): Process {
        val process = Process(journal, cycle, profiles)
        process.persister.restore(journal.read())
        return process
    }

    @Test
    fun `force-stop hicbir seyi sifirlamaz`() {
        val first = Process(journal, cycle, listOf(ayse))
        first.record(25L * 60_000L, jawed)   // 25 dk kanal X
        first.record(15L * 60_000L, null)    // 15 dk feed'de gezinme
        assertEquals(40L, first.consumed().value)
        assertTrue(first.flush())

        // --- süreç öldürüldü, uygulama yeniden açıldı ---
        val second = restart()

        assertEquals(Minutes(40), second.consumed(), "tüketilen süre yerinde olmalı")
        assertEquals(Minutes(25), second.consumed(ayse, jawed))
        assertEquals(Minutes(20), second.remaining(Minutes(60)), "force-stop bütçeyi geri vermemeli")
    }

    @Test
    fun `canli akista kalan butce her zaman defterle ayni`() {
        val process = Process(journal, cycle, listOf(ayse))
        process.record(40L * 60_000L, jawed)
        process.flush()

        val after = restart()

        assertEquals(process.remaining(Minutes(60)), after.remaining(Minutes(60)))
        assertEquals(Minutes(20), after.remaining(Minutes(60)))
    }

    @Test
    fun `flush arasinda olum en fazla bir flush kaybettirir`() {
        val process = Process(journal, cycle, listOf(ayse))

        process.record(30L * 60_000L, jawed)
        process.flush()                       // 30 dk diskte

        // Son flush'tan sonra 45 s geçti ve süreç öldü: bu 45 s diske hiç gitmedi.
        process.record(45_000L, jawed)

        val after = restart()

        assertEquals(Minutes(30), after.consumed())
        val lost = process.consumed().value - after.consumed().value
        assertTrue(lost <= 1L, "kayıp bir dakikayı aşmamalı, ölçülen: $lost")
    }

    @Test
    fun `dakika kirpintisi da kalicidir - her acilis 59 saniye affetmez`() {
        val process = Process(journal, cycle, listOf(ayse))

        // İki yarım dakika: 30 s + 30 s. Deftere henüz 1 dk yazılmadı.
        process.record(30_000L, jawed)
        process.flush()
        assertEquals(Minutes.ZERO, process.consumed())

        val second = restart()
        assertEquals(30_000L, second.meter.pendingMillis(ayse)[jawed], "kırpıntı geri gelmeli")

        second.record(30_000L, jawed)          // aynı kanaldan 30 s daha → 1 dk
        assertEquals(Minutes(1), second.consumed())
        assertEquals(Minutes(1), second.consumed(ayse, jawed))
    }

    @Test
    fun `kanal dagilimi geri yuklemede korunur`() {
        val process = Process(journal, cycle, listOf(ayse))
        process.record(12L * 60_000L, jawed)
        process.record(7L * 60_000L, diger)
        process.record(4L * 60_000L, null)
        process.flush()

        val after = restart()

        assertEquals(Minutes(12), after.consumed(ayse, jawed))
        assertEquals(Minutes(7), after.consumed(ayse, diger))
        assertEquals(Minutes(23), after.consumed())
        assertEquals(
            mapOf(jawed to Minutes(12), diger to Minutes(7)),
            after.ledger.perChannel(BudgetKey(ayse, cycle)),
        )
    }

    @Test
    fun `iki profil force-stop sonrasi da ayri kalir`() {
        val process = Process(journal, cycle, listOf(ayse, deniz))

        process.active = ayse
        process.record(40L * 60_000L, jawed)
        process.active = deniz
        process.record(12L * 60_000L, diger)
        assertTrue(process.flush())

        val after = restart(profiles = listOf(ayse, deniz))

        assertEquals(Minutes(40), after.consumed(ayse))
        assertEquals(Minutes(12), after.consumed(deniz))
        assertEquals(Minutes(20), after.remaining(Minutes(60), ayse))
        assertEquals(Minutes(48), after.remaining(Minutes(60), deniz))
        assertEquals(Minutes.ZERO, after.consumed(deniz, jawed), "Ayşe'nin kanalı Deniz'e yazılmaz")
    }

    @Test
    fun `flush butun profilleri yazar - pasif profilin dakikasi kaybolmaz`() {
        val process = Process(journal, cycle, listOf(ayse, deniz))

        // Ayşe 5 dk izledi, sonra Deniz'e geçildi; flush Deniz aktifken yapılıyor.
        process.active = ayse
        process.record(5L * 60_000L, jawed)
        process.active = deniz
        process.record(2L * 60_000L, jawed)
        process.flush()

        assertEquals(
            setOf(ayse, deniz),
            journal.read().map { it.profile }.toSet(),
            "pasif profilin satırı da diske gitmeli",
        )
    }

    @Test
    fun `profil silinince satirlari da silinir`() {
        val process = Process(journal, cycle, listOf(ayse, deniz))
        process.active = deniz
        process.record(9L * 60_000L, jawed)
        process.flush()

        journal.delete(deniz)
        process.ledger.clear(deniz)
        process.meter.forget(deniz)

        val after = restart(profiles = listOf(ayse))
        assertEquals(Minutes.ZERO, after.consumed(ayse))
        assertTrue(journal.read().none { it.profile == deniz })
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
        val first = Process(journal, cycle, listOf(ayse))
        first.record(40L * 60_000L, jawed)
        first.flush()

        val after = restart()
        assertEquals(Minutes(40), after.consumed())
        assertEquals(Minutes(20), after.remaining(Minutes(60)))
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
        assertTrue(journal.read().isEmpty())
        assertEquals(Minutes.ZERO, restart().consumed())
    }

    @Test
    fun `pencere yoksa yazma yapilmaz`() {
        val persister = BudgetPersister(
            journal = journal,
            ledger = BudgetLedger(),
            meter = UsageMeter({ ayse }) { _, _, _ -> },
            anchorOf = {
                TrustedClock.Anchor(cycle, Duration.ZERO, 1, Duration.ZERO)
            },
            cycleOf = { _, _ -> null },
            profiles = { listOf(ayse) },
        )

        assertEquals(false, persister.flush(cycle))
        assertEquals(0, journal.writes)
    }

    @Test
    fun `bozuk kayitta dakika uydurulmaz`() {
        // Σ kanal > toplam: kayıt bozuk. Kanal satırları durur, toplam **büyütülmez**.
        journal.write(
            BudgetSnapshot(
                profile = ayse,
                cycleStartMs = cycle.toEpochMilli(),
                totalMinutes = 5,
                channelMinutes = mapOf(jawed.value to 9),
                carryMillis = emptyMap(),
                anchor = AnchorRecord.from(TrustedClock.Anchor(cycle, Duration.ZERO, 1, Duration.ZERO)),
            ),
        )

        val after = restart()

        assertEquals(Minutes(9), after.consumed())
        assertTrue(journal.read().isNotEmpty())
    }
}
