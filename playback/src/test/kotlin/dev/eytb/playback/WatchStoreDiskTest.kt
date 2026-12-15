package dev.eytb.playback

import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parite #15'in iki iddiası — diske giden yolun **nerede** ve **hangi sırayla** koştuğu.
 *
 * 1. On saniyede bir `record()` yazımı artık çağıran thread'de (oynatma servisinde ana
 *    thread) değil, enjekte edilen yürütücüde. Sıra korunuyor ve `flush()` son yazmayı
 *    diske düşürüyor — yoksa durdurma/arka plan kenarında son konum uçardı.
 * 2. Açılış okuması bütün tabloyu tek `Cursor`'a almıyor; **keyset sayfalarıyla** ilerliyor
 *    (`WatchJournal.page`), satır atlamadan/tekrarlamadan.
 */
class WatchStoreDiskTest {

    private val kanal = ChannelId("UCkanal")
    private val profil = ProfileId.DEFAULT
    private val video = VideoId("vid-1")

    /**
     * Kuyruğa alan yürütücü: iş ancak `drain` ile koşar, koştuğu thread adı kaydedilir.
     * Gerçek `Dispatchers.IO`nun testteki karşılığı — "hangi thread" sorusunun ölçüsü.
     */
    private class QueueExecutor : Executor {
        private val tasks = ArrayDeque<Runnable>()
        private val names = ArrayList<String>()

        /** İşlerin koştuğu thread adları, sırayla. */
        val ranOn: List<String> get() = synchronized(tasks) { names.toList() }

        override fun execute(command: Runnable) {
            synchronized(tasks) { tasks.addLast(command) }
        }

        /** Kuyruğu **ayrı bir thread'de** boşaltır: ana thread'de koşmadığı ölçülüyor. */
        fun drainOnThread(name: String) {
            val thread = Thread({
                while (true) {
                    val next = synchronized(tasks) { tasks.removeFirstOrNull() } ?: break
                    synchronized(tasks) { names += Thread.currentThread().name }
                    next.run()
                }
            }, name)
            thread.start()
            thread.join(5_000)
        }
    }

    private class RecordingJournal : WatchJournal {
        val writes = ArrayList<WatchRow>()
        var pageCalls = 0

        override fun page(profile: ProfileId, after: WatchCursor?, limit: Int): List<WatchRow> {
            pageCalls++
            return emptyList()
        }

        override fun write(row: WatchRow) {
            writes += row
        }

        override fun count(profile: ProfileId): Int = 0

        override fun deleteProfile(profile: ProfileId) = Unit

        override fun delete(profile: ProfileId, video: VideoId) = Unit

        override fun clear(profile: ProfileId) = Unit
    }

    private fun WatchStore.recordAt(positionMs: Long) = record(
        profile = profil,
        video = video,
        channel = kanal,
        title = "Bir video",
        durationMs = 60_000L,
        positionMs = positionMs,
    )

    @Test
    fun `donem yazimi io dispatcherinda`() {
        val journal = RecordingJournal()
        val io = QueueExecutor()
        val store = WatchStore().apply { install(journal, nowMs = { 1_000L }, writer = io) }

        store.recordAt(12_000L)

        // **Çağıran thread'de disk yazması yok**: 10 sn'lik döngü ana thread'de dönüyor,
        // `INSERT` + `fsync` ise kuyrukta.
        assertTrue(journal.writes.isEmpty(), "yazma çağıran thread'e sızmamalı")
        // Bellek write-through: arayüz yazılanı **hemen** görür (davranış değişmedi).
        assertEquals(12_000L, store.positionOf(video))

        io.drainOnThread("eytb-watch-io")

        assertEquals(1, journal.writes.size)
        assertEquals(12_000L, journal.writes[0].positionMs)
        assertEquals(listOf("eytb-watch-io"), io.ranOn)
        assertFalse(io.ranOn.contains(Thread.currentThread().name), "yazma ana thread'de koştu")

        // **Sıra**: gönderim sırası = disk sırası (tek iş parçacıklı yürütücü).
        store.recordAt(40_000L)
        store.recordAt(50_000L)
        io.drainOnThread("eytb-watch-io")
        assertEquals(
            listOf(40_000L, 50_000L),
            journal.writes.drop(1).map { it.positionMs },
            "yazmalar gönderildiği sırayla diske düşmeli",
        )
    }

    /**
     * **Kayıp son yazma yok**: `flush()` dönmeden yazma diskte olmalı.
     *
     * Gerçek tek iş parçacıklı yürütücü kullanılıyor — kuyruklu sahte yürütücü `flush`'ın
     * "bekle" tarafını ölçemez.
     */
    @Test
    fun `flush son yazmayi diske dusurur`() {
        val journal = RecordingJournal()
        val io = Executors.newSingleThreadExecutor { Thread(it, "eytb-watch-io-test") }
        try {
            val store = WatchStore().apply { install(journal, nowMs = { 1_000L }, writer = io) }

            store.recordAt(33_000L)

            assertTrue(store.flush(2_000L), "flush süresi içinde yazma bitmeli")
            assertEquals(
                listOf(33_000L),
                journal.writes.map { it.positionMs },
                "durdurma/arka plan kenarında son konum diske düşmüş olmalı",
            )
        } finally {
            io.shutdown()
            io.awaitTermination(2, TimeUnit.SECONDS)
        }
    }

    /**
     * Sahte depo, `WatchJournal.page` sözleşmesini **birebir** uyguluyor (sıralama + kesin
     * imleç). Böylece test, sayfalamayı `WatchStore`'un sürdüğünü ölçüyor: satır atlanırsa
     * ya da tekrarlanırsa sonuç kümesi tutmaz.
     */
    private class PagedJournal(private val all: List<WatchRow>) : WatchJournal {
        val cursors = ArrayList<WatchCursor?>()
        val pageSizes = ArrayList<Int>()
        val profiles = ArrayList<ProfileId>()

        /** Sayfaların **döndüğü sırayla** video kimlikleri — sınır kanıtı. */
        val pages = ArrayList<List<String>>()

        override fun page(profile: ProfileId, after: WatchCursor?, limit: Int): List<WatchRow> {
            profiles += profile
            cursors += after
            val ordered = all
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
            val page = rest.take(limit)
            pageSizes += page.size
            pages += page.map { it.video.value }
            return page
        }

        override fun write(row: WatchRow) = Unit

        override fun count(profile: ProfileId): Int = all.count { it.profile == profile }

        override fun deleteProfile(profile: ProfileId) = Unit

        override fun delete(profile: ProfileId, video: VideoId) = Unit

        override fun clear(profile: ProfileId) = Unit
    }

    @Test
    fun `rows keyset sayfalar`() {
        // 450 satır, **üçü aynı zaman damgasını paylaşıyor**: keyset'in ikinci anahtarı
        // (`video_id`) olmasa sayfa sınırı tam o eşitlikte satır atlar/tekrarlardı.
        val all = (0 until 450).map { index ->
            WatchRow(
                profile = profil,
                video = VideoId("v%03d".format(index)),
                channel = kanal,
                title = "video $index",
                durationMs = 60_000L,
                positionMs = 30_000L,
                updatedAtMs = 10_000L - (index / 3),
            )
        }
        val journal = PagedJournal(all)
        val store = WatchStore().apply {
            install(journal, nowMs = { 0L })
            hydrate(profil)
        }

        // Sayfa boyları: tek `Cursor` yok, 200'lük dilimler.
        assertEquals(listOf(200, 200, 50), journal.pageSizes)
        // İlk sayfa imleçsiz; sonraki imleçler **son satırın** anahtarını taşıyor.
        assertNull(journal.cursors.first())
        assertEquals(10_000L - (199 / 3), journal.cursors[1]?.updatedAtMs)
        assertEquals("v199", journal.cursors[1]?.videoId)

        // Satır ne atlandı ne tekrarlandı: bellekteki küme diskteki kümenin aynısı.
        // (**Sıra** burada aranmıyor: bellek bir `HashMap`, `rows()` sırasız döner ve
        // sıralamayı `continueWatching`/`historySections` yapıyor.)
        val loaded = store.rows().map { it.video.value }
        assertEquals(450, loaded.size)
        assertEquals(all.map { it.video.value }.toSet(), loaded.toSet())

        // Sıra **sayfalarda**: sayfaların birleşimi tam sıralı listeye eşit. Sayfa sınırında
        // bir satır atlansaydı ya da iki kez gelseydi bu karşılaştırma düşerdi.
        val expectedOrder = all
            .sortedWith(compareByDescending<WatchRow> { it.updatedAtMs }.thenBy { it.video.value })
            .map { it.video.value }
        assertEquals(expectedOrder, journal.pages.flatten())
        // Eşit damga grubu kendi içinde kararlı: v000, v001, v002 (ilk üç satır aynı an).
        assertEquals(listOf("v000", "v001", "v002"), journal.pages.first().take(3))
    }

    /** Bozuk uyarlama sonsuz döngü kurmaz: ilerlemeyen imleçte okuma kesilir. */
    @Test
    fun `ilerlemeyen imlec sonsuz dongu kurmaz`() {
        val stuck = object : WatchJournal {
            var calls = 0
            override fun page(profile: ProfileId, after: WatchCursor?, limit: Int): List<WatchRow> {
                calls++
                // Her seferinde **aynı** dolu sayfa: imleç ilerlemiyor.
                return List(limit) { index ->
                    WatchRow(
                        profile = profil,
                        video = VideoId("v$index"),
                        channel = kanal,
                        title = "t",
                        durationMs = 1L,
                        positionMs = 1L,
                        updatedAtMs = 5L,
                    )
                }
            }

            override fun write(row: WatchRow) = Unit
            override fun count(profile: ProfileId): Int = 0
            override fun deleteProfile(profile: ProfileId) = Unit
            override fun delete(profile: ProfileId, video: VideoId) = Unit
            override fun clear(profile: ProfileId) = Unit
        }
        val latch = CountDownLatch(1)
        var calls = 0
        val thread = Thread({
            val store = WatchStore().apply {
                install(stuck, nowMs = { 0L })
                hydrate(profil)
            }
            calls = stuck.calls
            store.rows()
            latch.countDown()
        })
        thread.isDaemon = true
        thread.start()

        assertTrue(latch.await(5, TimeUnit.SECONDS), "hidratlama asılı kaldı: sonsuz döngü")
        assertEquals(2, calls, "ilerlemeyen imleç ikinci sayfada kesilmeli")
    }

    /** Diskte iki profil varken hidratlama yalnız aktif profili sayfalar. */
    @Test
    fun `sayfalama diskteki diger profili okumaz`() {
        val kardes = ProfileId("p-kardes")
        val kardesVideo = VideoId("vid-kardes")
        val all = listOf(
            WatchRow(
                profile = profil,
                video = video,
                channel = kanal,
                title = "Benim videom",
                durationMs = 60_000L,
                positionMs = 30_000L,
                updatedAtMs = 10_000L,
            ),
            WatchRow(
                profile = kardes,
                video = kardesVideo,
                channel = kanal,
                title = "Kardeşin videosu",
                durationMs = 60_000L,
                positionMs = 20_000L,
                updatedAtMs = 20_000L,
            ),
        )
        val journal = PagedJournal(all)
        val store = WatchStore().apply {
            install(journal, nowMs = { 0L })
            hydrate(profil)
        }

        assertEquals(listOf(profil), journal.profiles, "sayfa isteği profil taşır")
        assertEquals(listOf(video.value), journal.pages.flatten(), "kardeşin satırı istenmez")
        assertEquals(listOf(video), store.rows().map { it.video })
        assertTrue(store.rows(kardes).isEmpty(), "kardeşin satırı bellekte olmamalı")
    }
}
