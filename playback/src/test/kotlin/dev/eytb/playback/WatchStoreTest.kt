package dev.eytb.playback

import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Bellek kopyası + yazma-geçiş (write-through) depo.
 *
 * Sınanan değişmezler:
 * - yazma **hemen** okunur (write-through) — arayüz diske hiç gitmiyor,
 * - açılışta diskten hidratlanır (süreç ölümünde konum kaybolmaz),
 * - iki profil birbirinin konumunu görmez (ADR-0006),
 * - **bitirme satırı silmez**, konumu süreye çeker (geçmişte kalır),
 * - depo okunamazsa **boş** kabul edilir (fail-closed),
 * - video başına tek satır (birincil anahtarın bellek karşılığı).
 */
class WatchStoreTest {

    private val kanal = ChannelId("UCkanal")
    private val profilA = ProfileId.DEFAULT
    private val profilB = ProfileId("p-kardes")
    private val video = VideoId("vid-1")
    private var simdi = 1_000L

    /** Sahte depo: gerçek SQLite'ın yerine geçen tek arayüz. */
    private class FakeJournal(initial: List<WatchRow> = emptyList()) : WatchJournal {

        val stored = LinkedHashMap<Pair<ProfileId, VideoId>, WatchRow>()
        var reads = 0
        var writes = 0
        var failReads = false
        var failWrites = false

        init {
            initial.forEach { stored[it.profile to it.video] = it }
        }

        override fun page(profile: ProfileId, after: WatchCursor?, limit: Int): List<WatchRow> {
            reads++
            if (failReads) error("disk okunamadı")
            // Sözleşme (`WatchJournal.page`): yalnız bu profil, en yeni önce, imleç kesin ilerler.
            val ordered = stored.values
                .filter { it.profile == profile }
                .sortedWith(
                    compareByDescending<WatchRow> { it.updatedAtMs }.thenBy { it.video.value },
                )
            val rest =
                if (after == null) {
                    ordered
                } else {
                    ordered.filter {
                        it.updatedAtMs < after.updatedAtMs ||
                            (it.updatedAtMs == after.updatedAtMs && it.video.value > after.videoId)
                    }
                }
            return rest.take(limit)
        }

        override fun write(row: WatchRow) {
            if (failWrites) error("disk dolu")
            writes++
            stored[row.profile to row.video] = row
        }

        override fun count(profile: ProfileId): Int = stored.keys.count { it.first == profile }

        override fun deleteProfile(profile: ProfileId) {
            stored.keys.removeAll { it.first == profile }
        }

        override fun delete(profile: ProfileId, video: VideoId) {
            stored.remove(profile to video)
        }

        override fun clear(profile: ProfileId) {
            stored.keys.removeAll { it.first == profile }
        }
    }

    private fun store(journal: WatchJournal): WatchStore =
        WatchStore().apply {
            install(journal, nowMs = { simdi })
            hydrate(profilA)
        }

    private fun WatchStore.recordAt(positionMs: Long, profile: ProfileId = profilA) = record(
        profile = profile,
        video = video,
        channel = kanal,
        title = "Bir video",
        durationMs = 60_000L,
        positionMs = positionMs,
    )

    @Test
    fun `yazma_bellekve_diske_ayni_anda_gecer`() {
        val journal = FakeJournal()
        val store = store(journal)

        store.recordAt(12_000L)

        assertEquals(12_000L, store.positionOf(video), "bellek yazılanı hemen görür")
        assertEquals(12_000L, journal.stored[profilA to video]?.positionMs, "disk de aynı anda yazar")
        assertEquals(1_000L, journal.stored[profilA to video]?.updatedAtMs)
        assertEquals(1, journal.writes)
    }

    @Test
    fun `acilista_diskten_hydrate_edilir`() {
        val onceki = FakeJournal(
            listOf(
                WatchRow(
                    profile = profilA,
                    video = video,
                    channel = kanal,
                    title = "Bir video",
                    durationMs = 60_000L,
                    positionMs = 42_000L,
                    updatedAtMs = 500L,
                ),
            ),
        )

        // Yeni süreç: aynı disk, boş bellek.
        val store = store(onceki)

        assertEquals(42_000L, store.positionOf(video))
        assertEquals(1, store.rows().size)
    }

    @Test
    fun `hidrate_edilen_profil_kardesin_diskteki_satirlarini_bellege_almaz`() {
        val kardesVideo = VideoId("vid-kardes")
        val onceki = FakeJournal(
            listOf(
                WatchRow(
                    profile = profilA,
                    video = video,
                    channel = kanal,
                    title = "Bir video",
                    durationMs = 60_000L,
                    positionMs = 42_000L,
                    updatedAtMs = 500L,
                ),
                WatchRow(
                    profile = profilB,
                    video = kardesVideo,
                    channel = kanal,
                    title = "Kardeşin videosu",
                    durationMs = 60_000L,
                    positionMs = 12_000L,
                    updatedAtMs = 900L,
                ),
            ),
        )

        // Yeni süreç: aktif profil A hidratlanırken diskte kardeşin satırı da duruyor.
        val store = store(onceki)

        assertEquals(listOf(video), store.rows().map { it.video })
        assertTrue(store.rows(profilB).isEmpty(), "kardeşin satırı belleğe alınmamalı")
        assertNull(store.row(profilB, kardesVideo), "kardeşin satırı adreslenebilir olmamalı")
        assertEquals(0L, store.positionOf(profilB, kardesVideo))
    }

    @Test
    fun `iki_profil_birbirinin_konumunu_gormez`() {
        val journal = FakeJournal()
        val store = store(journal)

        store.recordAt(20_000L, profile = profilA)

        assertEquals(20_000L, store.positionOf(profilA, video))
        assertEquals(0L, store.positionOf(profilB, video), "kardeş diğerinin konumunu görmez")
        assertTrue(store.rows(profilB).isEmpty())
    }

    @Test
    fun `markFinished_satiri_silmez_konumu_sure_yapar`() {
        val journal = FakeJournal()
        val store = store(journal)
        store.recordAt(59_000L)

        simdi = 2_000L
        store.markFinished(profilA, video)

        val satir = store.row(profilA, video)
        assertEquals(60_000L, satir?.positionMs, "konum süreye çekilir")
        assertTrue(satir?.isFinished == true)
        assertEquals(60_000L, journal.stored[profilA to video]?.positionMs, "bitirme de diske yazılır")
        assertEquals(1, store.rows().size, "satır silinmez")
        assertEquals(0L, store.positionOf(profilA, video), "bitmiş video baştan başlar")
    }

    @Test
    fun `journal_hatasi_okumayi_sifir_dondurur`() {
        val journal = FakeJournal().apply { failReads = true }
        val store = WatchStore().apply {
            install(journal, nowMs = { simdi })
            hydrate(profilA)
        }

        assertEquals(0L, store.positionOf(video))
        assertTrue(store.rows().isEmpty())
    }

    @Test
    fun `yazma_hatasi_bellegi_dusurmez`() {
        val journal = FakeJournal().apply { failWrites = true }
        val store = store(journal)

        store.recordAt(15_000L)

        // Kalıcılık kayboldu ama oynatma durmaz: karar `PolicyEngine`'de, depo değil.
        assertEquals(15_000L, store.positionOf(video))
        assertNull(journal.stored[profilA to video])
    }

    @Test
    fun `sure_sifir_gelirse_kayitli_sure_korunur`() {
        val journal = FakeJournal()
        val store = store(journal)
        store.recordAt(20_000L) // süre 60 sn, gerçek bir oynatmadan

        // Canlı yayın / henüz çözülmemiş akış: süre 0 gelir (denetim `library.md` #3).
        simdi = 2_000L
        val satir = store.record(
            profile = profilA,
            video = video,
            channel = kanal,
            title = "Bir video",
            durationMs = 0L,
            positionMs = 25_000L,
        )

        assertEquals(60_000L, satir.durationMs, "süre 0 ile silinmez")
        assertEquals(25_000L, satir.positionMs, "konum yine de ilerler")
        assertEquals(
            60_000L,
            journal.stored[profilA to video]?.durationMs,
            "disk de korunmuş süreyi görür, yoksa satır şeritten düşer",
        )
    }

    @Test
    fun `sure_sifir_gelirse_konum_korunan_sureye_kirpilir`() {
        val journal = FakeJournal()
        val store = store(journal)
        store.recordAt(20_000L)

        val satir = store.record(
            profile = profilA,
            video = video,
            channel = kanal,
            title = "Bir video",
            durationMs = 0L,
            positionMs = 90_000L, // süre bilinmiyordu, konum aşmış
        )

        assertEquals(60_000L, satir.positionMs)
        assertTrue(satir.isFinished, "aşan konum bitmiş sayılır")
        assertEquals(0L, store.positionOf(profilA, video))
    }

    @Test
    fun `bitise_yakin_satir_bastan_baslar`() {
        // Bu satır politikadan **önce** yazılmış olabilir: bitmeye 1 sn kala bırakılmış
        // (98.3%). Yazma tarafı düzeltilse de diskteki eski satırlar okuma toleransı ister.
        val journal = FakeJournal(
            listOf(
                WatchRow(
                    profile = profilA,
                    video = video,
                    channel = kanal,
                    title = "Bir video",
                    durationMs = 60_000L,
                    positionMs = 59_000L,
                    updatedAtMs = 500L,
                ),
            ),
        )

        val store = store(journal)

        assertEquals(0L, store.positionOf(video), "yoksa açılır açılmaz 1 saniyede bitiyordu")
        assertEquals(59_000L, store.row(video)?.positionMs, "okuma satırı değiştirmez")
    }

    @Test
    fun `video_basina_tek_satir`() {
        val journal = FakeJournal()
        val store = store(journal)

        store.recordAt(10_000L)
        store.recordAt(30_000L)

        assertEquals(1, store.rows().size)
        assertEquals(30_000L, store.positionOf(video))
        assertEquals(1, journal.stored.size)
    }

    @Test
    fun `profil_silme_satirlari_diskten_de_siler`() {
        val journal = FakeJournal()
        val store = store(journal)
        store.recordAt(10_000L)

        store.deleteProfile(profilA)

        assertTrue(store.rows(profilA).isEmpty())
        assertEquals(0, journal.count(profilA))
    }

    @Test
    fun `tek_satir_silme_bellekten_ve_diskten_gider`() {
        val journal = FakeJournal()
        val store = store(journal)
        store.recordAt(10_000L)

        store.delete(video)

        assertTrue(store.rows().isEmpty(), "bellekten silinir")
        assertEquals(0, journal.count(profilA), "diskten de silinir, yoksa açılışta geri gelirdi")
    }

    @Test
    fun `temizleme_yalniz_aktif_profilin_satirlarini_siler`() {
        val journal = FakeJournal()
        val store = store(journal)
        store.recordAt(10_000L, profile = profilA)
        store.recordAt(20_000L, profile = profilB)

        store.clear()

        assertTrue(store.rows(profilA).isEmpty())
        assertEquals(1, store.rows(profilB).size, "kardeşin geçmişi durur (ADR-0006)")
        assertEquals(0, journal.count(profilA))
        assertEquals(1, journal.count(profilB))
    }

    @Test
    fun `geri_alma_satiri_eski_zamaniyla_geri_yazar`() {
        val journal = FakeJournal()
        val store = store(journal)
        store.recordAt(10_000L)
        val silinen = store.row(video)!!

        store.delete(video)
        simdi = 9_000L
        store.restore(silinen)

        assertEquals(10_000L, store.positionOf(video))
        assertEquals(1_000L, store.row(video)?.updatedAtMs, "geri alma zamanı tazelemez")
        assertEquals(1_000L, journal.stored[profilA to video]?.updatedAtMs)
    }

    /**
     * **Eski satır yeniyi ezmez** (denetim `library.md` #4 — veri kaybı).
     *
     * Senaryo ürünün kendi akışı: çocuk satırı siler, geri al şeridi ekranda beklerken
     * videoyu yeniden açar (konum ilerler), sonra "Geri al"a basar. Koşulsuz yazmak o
     * arada üretilen ilerlemeyi silerdi. Kural Flow'un `OnConflictStrategy.IGNORE`'u
     * (`WatchHistoryDao.kt:16-21`): çakışmada **mevcut** satır kalır.
     */
    @Test
    fun `eski gecmis satiri yeniyi ezmez`() {
        val journal = FakeJournal()
        val store = store(journal)
        store.recordAt(10_000L)
        val silinen = store.row(video)!!

        store.delete(video)
        simdi = 5_000L
        store.recordAt(45_000L) // geri al beklerken izlendi: daha yeni damga
        val yeni = store.row(video)!!

        simdi = 9_000L
        store.restore(silinen)

        assertEquals(45_000L, store.row(video)?.positionMs, "bellek: yeni satır kalır")
        assertEquals(yeni.updatedAtMs, store.row(video)?.updatedAtMs, "damga geri gitmez")
        assertEquals(45_000L, journal.stored[profilA to video]?.positionMs, "disk de ezilmez")
        assertEquals(2, journal.writes, "ezilen geri alma diske hiç yazılmaz")

        // Arada izleme yoksa geri alma **çalışır**: kural "hiç yazma" değil, "yeniyi koru".
        store.delete(video)
        store.restore(silinen)
        assertEquals(10_000L, store.row(video)?.positionMs)
    }
}
