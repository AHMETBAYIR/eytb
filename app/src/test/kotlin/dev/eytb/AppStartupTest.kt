package dev.eytb

import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * **Açılış kapısı** (parite #15) — iki iddia, ikisi de yapısal.
 *
 * 1. `Application.onCreate` diske **hiç** dokunmuyor: bütün geri yükleme (prefs göçü,
 *    `journal.read()`, `denialLog.load()`, geçmiş hidratlaması, indirme kurtarması) tek bir
 *    iş parçacığında koşuyor ve main thread'e yalnız **tek bir yayın** geçiyor.
 * 2. Geri yükleme bitmeden arayüzün elinde okunacak bir grafik yok: bütçe "0" değil
 *    **bilinmiyor**. `StartupState.Loading` değer taşımıyor, dolayısıyla `0` göstermek
 *    tip düzeyinde imkânsız.
 */
class AppStartupTest {

    /** Kuyruğa alan yürütücü: iş ancak `drain` ile koşar; koştuğu thread adı kaydedilir. */
    private class QueueExecutor : Executor {
        private val tasks = ArrayDeque<Runnable>()
        private val names = ArrayList<String>()

        val ranOn: List<String> get() = synchronized(tasks) { names.toList() }

        override fun execute(command: Runnable) {
            synchronized(tasks) { tasks.addLast(command) }
        }

        /** Kuyruğu **ayrı bir thread'de** boşaltır: "main thread'de koşmadı" ölçülüyor. */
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

    private class FakeGraph(val remainingMinutes: Long)

    @Test
    fun `acilista ana threadde disk okuma yok`() {
        val worker = QueueExecutor()
        val main = QueueExecutor()
        val diskReads = AtomicInteger()
        val startup = AppStartup<FakeGraph>(worker = worker, deliver = main::execute)

        startup.start(
            build = {
                // `ParentStore` göçü, `journal.read()`, `denialLog.load()`, `hydrate` …
                diskReads.incrementAndGet()
                FakeGraph(remainingMinutes = 47L)
            },
        )

        // 1. `start()` döndü: **disk hiç okunmadı**, arayüz de bir değer görmedi.
        assertEquals(0, diskReads.get(), "açılış yolu ana thread'de diske gitti")
        assertNull(startup.value())
        assertIs<StartupState.Loading>(startup.state())

        // 2. Geri yükleme **ayrı bir thread'de** koştu; yayın sıraya girdi ama henüz
        //    çalışmadı — yani disk biterken arayüz hâlâ değer görmedi.
        worker.drainOnThread("eytb-startup")
        assertEquals(1, diskReads.get())
        assertEquals(listOf("eytb-startup"), worker.ranOn)
        assertFalse(worker.ranOn.contains(Thread.currentThread().name))
        assertNull(startup.value(), "geri yükleme bitmeden değer yayınlanmamalı")
        assertTrue(main.ranOn.isEmpty(), "yayın yalnız geri yükleme **bittikten** sonra sıraya girer")

        // 3. Main thread'deki yayın: tek geçişte `Ready`.
        main.drainOnThread("main")
        assertEquals(47L, startup.value()?.remainingMinutes)
        assertEquals(listOf("main"), main.ranOn)
    }

    @Test
    fun `geri yukleme bitmeden butce 0 gosterilmez`() {
        val worker = QueueExecutor()
        val main = QueueExecutor()
        val budgetReads = AtomicInteger()
        val startup = AppStartup<FakeGraph>(worker = worker, deliver = main::execute)

        startup.start(
            build = {
                // Bütçe **burada** okunuyor; bu satır koşmadan hiçbir sayı yok.
                budgetReads.incrementAndGet()
                FakeGraph(remainingMinutes = 47L)
            },
        )

        // Yükleme: defter yok → `0` da yok, `47` de yok. Bütçe çipi `null` ile hiç çizilmez
        // (`EytbChrome.EytbBudgetChip`), yani yanlış sayı bir kare bile görünmüyor.
        assertNull(startup.value())
        assertEquals(0, budgetReads.get(), "geri yükleme bitmeden bütçe okunmamalı")

        worker.drainOnThread("eytb-startup")
        // Disk işi bitti **ama yayın main thread'de**: değer hâlâ arayüzün elinde değil.
        assertNull(startup.value())

        main.drainOnThread("main")
        // Gerçek sayı: 0 değil, diskte ne varsa.
        assertEquals(47L, startup.value()?.remainingMinutes)
    }

    @Test
    fun `acilis hatasi sessiz yutulmaz`() {
        val worker = QueueExecutor()
        val main = QueueExecutor()
        val startup = AppStartup<FakeGraph>(worker = worker, deliver = main::execute)

        startup.start(build = { error("eytb_watch.db bozuk") })
        worker.drainOnThread("eytb-startup")
        main.drainOnThread("main")

        val failed = assertIs<StartupState.Failed>(startup.state())
        assertEquals("eytb_watch.db bozuk", failed.error.message)
        assertNull(startup.value(), "hatalı açılışta boş defter yayınlanmaz")
    }
}
