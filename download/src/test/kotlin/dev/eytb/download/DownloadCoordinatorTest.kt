package dev.eytb.download

import dev.eytb.gate.ByteRange
import dev.eytb.gate.ContentSource
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * Servis kalbi — sayarak kanıt: her `ACTION_START` ön plana **tam olarak bir kez** geçer,
 * erken dönüş yolları kuyruğa ve süren işe dokunmaz, iptal-edilip-başlatılan yarış A'yı
 * kuyruğa döndürür, ilerleme bildirimi gaz kelebeğinden geçer, sıra bildirimi kalkar.
 */
class DownloadCoordinatorTest {

    @TempDir
    lateinit var root: File

    private val channel = ChannelId("UC4QobU6STFB0P71PMvOGN5A")

    private class FakePorts : DownloadCoordinator.Ports {
        var entered = 0
        var exited = 0
        var stopped = 0
        val notified = ArrayList<Int>()
        val cancelledIds = ArrayList<Int>()
        val worker = Executors.newSingleThreadExecutor()
        val tasks = java.util.Collections.synchronizedList(ArrayList<Future<*>>())

        override fun enterForeground(notification: Any?) {
            entered++
        }

        override fun exitForeground() {
            exited++
        }

        override fun stopService() {
            stopped++
        }

        override fun launch(task: () -> Unit): Any = worker.submit(task).also { tasks += it }

        override fun cancelTask(task: Any?) {
            (task as? Future<*>)?.cancel(true)
        }

        override fun isRunning(task: Any?): Boolean = (task as? Future<*>)?.let { !it.isDone } == true

        override fun onMain(block: () -> Unit) = block()

        override fun progressNotification(title: String, state: DownloadState, progress: DownloadProgress?): Any? =
            "progress:$state"

        override fun terminalNotification(record: DownloadRecord): Any? = "terminal:${record.state}"

        override fun errorNotification(videoId: String, reason: String): Any? = "error"

        override fun notify(id: Int, notification: Any?) {
            notified += id
        }

        override fun cancelNotification(id: Int) {
            cancelledIds += id
        }
    }

    private class BlockingHttp : RangeHttp {
        val gate = CountDownLatch(1)
        var disconnects = 0

        override fun get(url: String, range: ByteRange): RangeHttpResponse =
            throw IllegalStateException("ağ kullanılmamalı")

        override fun disconnect() {
            disconnects++
            gate.countDown()
        }
    }

    private fun deps(library: LocalLibrary, http: RangeHttp = BlockingHttp()): DownloadRuntime.Deps {
        val content = Proxy.newProxyInstance(
            ContentSource::class.java.classLoader,
            arrayOf(ContentSource::class.java),
        ) { _, method, _ -> error("ContentSource kullanılmamalı: ${method.name}") } as ContentSource
        return DownloadRuntime.Deps(
            content = content,
            library = library,
            gate = LocalPlaybackGate(engine = { error("kapı kullanılmamalı") }, library = library),
            http = http,
            freeBytes = { Long.MAX_VALUE },
        )
    }

    private fun record(id: String, state: DownloadState) = DownloadRecord(
        videoId = VideoId(id),
        channelId = channel,
        title = id,
        durationSeconds = 19,
        quality = "720p",
        bytes = 1,
        state = state,
        attempt = 1,
        createdAt = 1,
        completedAt = if (state.isTerminal) 2 else 0,
        error = null,
        conversion = null,
    )

    private fun spec(video: VideoId) = DownloadSpec(
        videoId = video,
        channelId = channel,
        title = video.value,
        durationSeconds = 19,
        video = track(),
        audio = track(),
    )

    private fun track() = dev.eytb.gate.StreamTrack(
        url = "https://media.example/x",
        itag = 136,
        mimeType = DownloadSpec.MP4_VIDEO,
        codecs = "avc1.4d401f",
        bitrate = 1_000_000,
        durationMs = 19_000,
        initRange = ByteRange(0, 47),
        indexRange = ByteRange(48, 79),
        isVideoOnly = true,
        height = 720,
        width = 1280,
    )

    private fun library() = LocalLibrary(root).apply { ensure() }

    /** İş bitişi **deftere** yazılır (gerçek hat gibi). */
    private fun finish(library: LocalLibrary, id: String, state: DownloadState): DownloadRecord =
        record(id, state).also { library.putTerminal(it) }

    @Test
    fun `her ACTION_START startForeground'u tam olarak bir kez cagirir`() {
        val library = library()
        library.putTerminal(record("READYID", DownloadState.READY))
        val ports = FakePorts()
        val coordinator = DownloadCoordinator(
            ports = ports,
            deps = { deps(library) },
            plan = { _, v, _ -> spec(v) },
            download = { _, s, _, _ -> record(s.videoId.value, DownloadState.READY) },
        )

        var before = ports.entered
        coordinator.onStartCommand(DownloadCoordinator.ACTION_START, videoId = "  ")
        assertEquals(1, ports.entered - before, "boş kimlik: erken dönüşte de ön plana geçiş şart")

        before = ports.entered
        coordinator.onStartCommand(DownloadCoordinator.ACTION_START, videoId = "READYID")
        assertEquals(1, ports.entered - before, "zaten indirilmiş: erken dönüşte de ön plana geçiş şart")

        val noDeps = DownloadCoordinator(ports = ports, deps = { null })
        before = ports.entered
        noDeps.onStartCommand(DownloadCoordinator.ACTION_START, videoId = "NODEPS")
        assertEquals(1, ports.entered - before, "bağımlılık yok (failFast): ön plana geçiş şart")

        before = ports.entered
        coordinator.onStartCommand(DownloadCoordinator.ACTION_START, videoId = "PLAIN")
        assertEquals(1, ports.entered - before, "başlayan iş: tam olarak bir kez")
        ports.tasks.last().get(5, TimeUnit.SECONDS)
    }

    @Test
    fun `READY videoyu baslatmak kuyruga ve suren ise dokunmaz`() {
        val library = library()
        library.putTerminal(record("READYID", DownloadState.READY))
        val queue = DownloadQueue()
        val ports = FakePorts()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val coordinator = DownloadCoordinator(
            ports = ports,
            queue = queue,
            deps = { deps(library) },
            plan = { _, v, _ -> spec(v) },
            download = { _, s, _, _ ->
                if (s.videoId.value == "AAAAAAAAAAA") {
                    started.countDown()
                    release.await(5, TimeUnit.SECONDS)
                }
                finish(library, s.videoId.value, DownloadState.READY)
            },
        )

        coordinator.onStartCommand(DownloadCoordinator.ACTION_START, videoId = "AAAAAAAAAAA")
        assertTrue(started.await(5, TimeUnit.SECONDS), "A başlamalı")

        coordinator.onStartCommand(DownloadCoordinator.ACTION_START, videoId = "READYID")

        assertEquals(VideoId("AAAAAAAAAAA"), queue.active()?.video, "süren iş kuyrukta kalmalı")
        assertEquals(0, ports.stopped, "servis durdurulmamalı")
        assertEquals(0, ports.exited, "ön plandan çıkılmamalı")
        assertTrue(ports.tasks.first().let { !it.isCancelled }, "süren iş iptal edilmemeli")

        release.countDown()
        ports.tasks.first().get(5, TimeUnit.SECONDS)
        assertEquals(DownloadState.READY, library.get(VideoId("AAAAAAAAAAA"))?.state)
    }

    @Test
    fun `A iptal edilip B baslatilirlarsa A kuyruga doner B tamamlanir`() {
        val library = library()
        val queue = DownloadQueue()
        val ports = FakePorts()
        val http = BlockingHttp()
        val startedA = CountDownLatch(1)
        val coordinator = DownloadCoordinator(
            ports = ports,
            queue = queue,
            deps = { deps(library, http) },
            plan = { _, v, _ -> spec(v) },
            download = { _, s, stop, _ ->
                if (s.videoId.value == "AAAAAAAAAAA") {
                    startedA.countDown()
                    // Bloklanmış okuma: `disconnect()` gelince copar (IOException).
                    http.gate.await(5, TimeUnit.SECONDS)
                    if (stop() == Stop.CANCEL) {
                        finish(library, "AAAAAAAAAAA", DownloadState.QUEUED)
                    } else {
                        finish(library, "AAAAAAAAAAA", DownloadState.READY)
                    }
                } else {
                    finish(library, s.videoId.value, DownloadState.READY)
                }
            },
        )

        coordinator.onStartCommand(DownloadCoordinator.ACTION_START, videoId = "AAAAAAAAAAA")
        assertTrue(startedA.await(5, TimeUnit.SECONDS), "A başlamalı")
        coordinator.onStartCommand(DownloadCoordinator.ACTION_CANCEL, videoId = null)
        assertEquals(1, http.disconnects, "iptal uçuştaki bağlantıyı kesmeli")
        coordinator.onStartCommand(DownloadCoordinator.ACTION_START, videoId = "BBBBBBBBBBB")
        ports.tasks[1].get(5, TimeUnit.SECONDS)

        assertEquals(DownloadState.QUEUED, library.get(VideoId("AAAAAAAAAAA"))?.state, "A iptal edildi: kuyruğa döner")
        assertEquals(DownloadState.READY, library.get(VideoId("BBBBBBBBBBB"))?.state, "B tamamlanmalı")
        assertEquals(1, ports.stopped, "servis yalnız B bittikten sonra durur")
    }

    /**
     * İptalden sonra servis ön plandan çıkarken `foreground.reset()` çağrılır; ardından gelen
     * `QUEUED` raporu **yeni bir ön plana geçiş** açmamalı. Cihazda ölçüldü: açıyordu;
     * `startForeground` ile yazılan ilerleme bildirimi, hemen ardından gelen terminal
     * bildirimini ezip 209'u "sırada + dönen halka + İptal" olarak ONGOING bırakıyordu.
     */
    @Test
    fun `iptal edilen isin QUEUED raporu servisi yeniden on plana sokmaz`() {
        val library = library()
        val ports = FakePorts()
        val http = BlockingHttp()
        val started = CountDownLatch(1)
        val reported = CountDownLatch(1)
        val coordinator = DownloadCoordinator(
            ports = ports,
            queue = DownloadQueue(),
            deps = { deps(library, http) },
            plan = { _, v, _ -> spec(v) },
            download = { _, s, stop, onProgress ->
                started.countDown()
                // DOWNLOADING raporu: gaz kelebeği iptal sonrası QUEUED'ı geçirsin (gerçekte
                // de öyle: durum değişir). Geçmezse test düzeltmeden önce de yeşil kalırdı.
                onProgress(DownloadProgress(DownloadState.DOWNLOADING, 1, 100))
                reported.countDown()
                http.gate.await(5, TimeUnit.SECONDS)
                if (stop() == Stop.CANCEL) {
                    // Gerçek boru hattı iptalde önce QUEUED raporu verir, sonra kaydı döner.
                    onProgress(DownloadProgress(DownloadState.QUEUED, 0, -1))
                    finish(library, s.videoId.value, DownloadState.QUEUED)
                } else {
                    finish(library, s.videoId.value, DownloadState.READY)
                }
            },
        )

        coordinator.onStartCommand(DownloadCoordinator.ACTION_START, videoId = "AAAAAAAAAAA")
        assertTrue(started.await(5, TimeUnit.SECONDS), "iş başlamalı")
        assertTrue(reported.await(5, TimeUnit.SECONDS), "DOWNLOADING raporu gelmeli")
        val onceki = ports.entered
        coordinator.onStartCommand(DownloadCoordinator.ACTION_CANCEL, videoId = null)
        ports.tasks[0].get(5, TimeUnit.SECONDS)

        assertEquals(onceki, ports.entered, "iptal sonrası QUEUED raporu ön plana geçiş açmamalı")
        assertEquals(DownloadState.QUEUED, library.get(VideoId("AAAAAAAAAAA"))?.state)
        assertTrue(ports.stopped >= 1, "servis kapanmalı")
    }

    @Test
    fun `siradaki isin bildirimi is baslayinca kaldirilir`() {
        val library = library()
        val ports = FakePorts()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val coordinator = DownloadCoordinator(
            ports = ports,
            deps = { deps(library) },
            plan = { _, v, _ -> spec(v) },
            download = { _, s, _, _ ->
                if (s.videoId.value == "AAAAAAAAAAA") {
                    started.countDown()
                    release.await(5, TimeUnit.SECONDS)
                }
                record(s.videoId.value, DownloadState.READY)
            },
        )
        val id = 0x0D1

        coordinator.onStartCommand(DownloadCoordinator.ACTION_START, videoId = "AAAAAAAAAAA")
        assertTrue(started.await(5, TimeUnit.SECONDS))
        coordinator.onStartCommand(DownloadCoordinator.ACTION_START, videoId = "BBBBBBBBBBB")
        assertTrue(id + 1 in ports.notified, "sıradaki iş ayrı kimlikle gösterilir")

        release.countDown()
        ports.tasks[0].get(5, TimeUnit.SECONDS)
        ports.tasks[1].get(5, TimeUnit.SECONDS)

        assertTrue(id + 1 in ports.cancelledIds, "B başlayınca sıra bildirimi kalkmalı")
    }

    @Test
    fun `100 MB aktarimda ilerleme bildirimi onlarca kez gonderilir`() {
        val library = library()
        val ports = FakePorts()
        var clock = 1_000L
        val total = 100L * 1024 * 1024
        val reads = ArrayList<Int>()
        val coordinator = DownloadCoordinator(
            ports = ports,
            deps = { deps(library) },
            plan = { _, v, _ -> spec(v) },
            now = { clock },
            download = { _, s, _, onProgress ->
                var done = 0L
                onProgress(DownloadProgress(DownloadState.DOWNLOADING, 0, total))
                while (done < total) {
                    done += 32 * 1024
                    clock += 2 // 32 KB / 2 ms ≈ 16 MB/s
                    onProgress(DownloadProgress(DownloadState.DOWNLOADING, done, total))
                    reads += 1
                }
                record(s.videoId.value, DownloadState.READY)
            },
        )
        val id = 0x0D1

        coordinator.onStartCommand(DownloadCoordinator.ACTION_START, videoId = "AAAAAAAAAAA")
        ports.tasks.first().get(10, TimeUnit.SECONDS)

        val updates = ports.notified.count { it == id } + ports.entered
        assertTrue(reads.size >= 3_000, "simülasyon: ${reads.size} okuma")
        assertTrue(updates in 1..200, "3200 okuma başına bildirim: $updates (gaz kelebeği yoksa ~3200)")
    }
}
