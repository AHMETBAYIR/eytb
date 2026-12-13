package dev.eytb.download

import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Depolama: listeleme, silme, boyut muhasebesi.
 *
 * "Ne kadar yer kaplıyor" sorusunun cevabı **diskteki gerçek** olmalı: kayıt defterindeki
 * `bytes` alanı bir iddiadır, dosya boyutu bir olgu. Kullanıcıya yanlış rakam göstermek,
 * silme kararını yanlış verdirir.
 */
class LocalLibraryTest {

    @TempDir
    lateinit var root: File

    private val video = VideoId("vid1")
    private val channel = ChannelId("UC4QobU6STFB0P71PMvOGN5A")

    private fun record(
        id: String = "vid1",
        state: DownloadState = DownloadState.READY,
        path: MuxPath? = MuxPath.MUXED,
        bytes: Long = 1000,
    ) = DownloadRecord(
        videoId = VideoId(id),
        channelId = channel,
        title = "başlık",
        durationSeconds = 19,
        quality = "720p avc1",
        bytes = bytes,
        state = state,
        muxPath = path,
        attempt = 1,
        createdAt = 1L,
        completedAt = 2L,
    )

    @Test
    fun `kayit listelenir ve dosyasi bulunur`() {
        val library = LocalLibrary(root)
        library.put(record())
        library.staging.final("vid1").writeBytes(ByteArray(1000))

        val listed = library.all()

        assertEquals(1, listed.size)
        assertEquals(video, listed.first().videoId)
        assertEquals(1000L, library.usedBytes())
        assertTrue(library.files(listed.first()).first().isFile)
    }

    @Test
    fun `silme dosyayi kaydi ve partlari temizler`() {
        val library = LocalLibrary(root)
        library.put(record())
        library.staging.final("vid1").writeBytes(ByteArray(1000))
        library.staging.part("vid1", TrackKind.VIDEO, 1).writeBytes(ByteArray(10))

        assertTrue(library.delete(video))

        assertFalse(library.staging.final("vid1").exists())
        assertFalse(library.staging.part("vid1", TrackKind.VIDEO, 1).exists())
        assertNull(library.get(video))
        assertEquals(0L, library.usedBytes())
    }

    @Test
    fun `cift yolundaki dosyalar da silinir`() {
        val library = LocalLibrary(root)
        library.put(record(state = DownloadState.PAIRED, path = MuxPath.PAIRED))
        library.staging.pair("vid1", TrackKind.VIDEO).writeBytes(ByteArray(100))
        library.staging.pair("vid1", TrackKind.AUDIO).writeBytes(ByteArray(50))

        assertEquals(150L, library.usedBytes())
        assertTrue(library.delete(video))
        assertEquals(0L, library.usedBytes())
    }

    @Test
    fun `olmayan kaydi silmek hata degil`() {
        val library = LocalLibrary(root)

        assertFalse(library.delete(video))
    }

    @Test
    fun `boyut muhasebesi kayittaki sayiya degil diskteki dosyaya bakar`() {
        val library = LocalLibrary(root)
        library.put(record(bytes = 999_999))
        library.staging.final("vid1").writeBytes(ByteArray(1234))

        assertEquals(1234L, library.usedBytes(), "kayıttaki bayt değil dosyanın gerçek boyutu")
    }

    @Test
    fun `kayit var dosya yoksa boyut sifir`() {
        val library = LocalLibrary(root)
        library.put(record(bytes = 500_000))

        assertEquals(0L, library.usedBytes())
    }

    @Test
    fun `toplam ust sinir asilirsa yer yok`() {
        val library = LocalLibrary(root)
        library.put(record(id = "vid1", bytes = 900))
        library.staging.final("vid1").writeBytes(ByteArray(900))

        // Gerekli 2×900 = 1800; kullanım 900 + 1800 > 2000 üst sınır.
        assertFalse(library.hasRoomFor(1800, freeSpace = Long.MAX_VALUE, maxBytes = 2000))
        assertTrue(library.hasRoomFor(1800, freeSpace = Long.MAX_VALUE, maxBytes = 5000))
    }

    @Test
    fun `boş alan yetmezse yer yok`() {
        val library = LocalLibrary(root)

        assertFalse(library.hasRoomFor(DownloadBudget.MIN_FREE_BYTES * 2, freeSpace = 100, maxBytes = Long.MAX_VALUE))
        assertFalse(library.hasRoomFor(null, freeSpace = Long.MAX_VALUE, maxBytes = Long.MAX_VALUE))
    }

    @Test
    fun `sweep sahibi olmayan partlari siler devam edeni korur`() {
        val library = LocalLibrary(root)
        library.put(record(state = DownloadState.DOWNLOADING, path = null))
        val resumable = library.staging.part("vid1", TrackKind.VIDEO, 1).apply {
            writeBytes(ByteArray(10))
            setLastModified(1_000L)
        }
        val orphan = library.staging.part("vid9", TrackKind.VIDEO, 1).apply {
            writeBytes(ByteArray(10))
            setLastModified(1_000L)
        }

        val deleted = library.sweep(maxAgeMs = 1000)

        assertTrue(deleted.contains(orphan))
        assertFalse(deleted.contains(resumable))
        assertTrue(resumable.exists())
    }

    @Test
    fun `acilista asili satir FAILED olur ve yarim dosya korunur`() {
        // Denetim `downloads.md` #3: süreç ölürse satır `DOWNLOADING` kalıyordu — ne devam
        // eden ne de "Yeniden dene" gösteren bir satır. Şimdi kurtarılabilir hata olur.
        val library = LocalLibrary(root)
        library.put(record(state = DownloadState.DOWNLOADING, path = null))
        val part = library.staging.part("vid1", TrackKind.VIDEO, 1).apply { writeBytes(ByteArray(4096)) }

        val recovered = library.recover()

        assertEquals(1, recovered.size)
        val row = library.get(video)!!
        assertEquals(DownloadState.FAILED, row.state)
        assertEquals(DownloadRecovery.INTERRUPTED_ERROR, row.error)
        assertTrue(part.exists(), "kaldığı yerden sürmek için `.part` korunmalı")

        // Süpürme onu **hemen** silmemeli: satır artık `FAILED`, yani 7 gün kuralı işler.
        library.sweep(maxAgeMs = 1000)
        assertTrue(part.exists(), "sürdürülecek dosya yaşı yüzünden hemen silinmemeli")
    }

    @Test
    fun `acilista yarim dosya yoksa mux artigi da silinir`() {
        val library = LocalLibrary(root)
        library.put(record(state = DownloadState.MUXING, path = null))
        val muxPart = library.staging.muxPart("vid1", 1).apply { writeBytes(ByteArray(1024)) }

        library.recover()

        assertEquals(DownloadState.FAILED, library.get(video)!!.state)
        assertFalse(muxPart.exists(), "yarım mux çıktısı sürdürülemez: hemen silinir")
    }

    @Test
    fun `kuyruktaki satir toparlamada dokunulmaz`() {
        // Kuyruk meşru bir bekleme (kullanıcı iptali / FGS zaman aşımı) ve `.part`
        // "Devam et" için duruyor; onu `FAILED` yapmak yanlış olurdu.
        val library = LocalLibrary(root)
        library.put(record(state = DownloadState.QUEUED, path = null))
        val part = library.staging.part("vid1", TrackKind.VIDEO, 1).apply { writeBytes(ByteArray(4096)) }

        assertTrue(library.recover().isEmpty())
        assertEquals(DownloadState.QUEUED, library.get(video)!!.state)
        assertTrue(part.exists())
    }

    @Test
    fun `iptal edilen indirme silinince yarim dosya da gider`() {
        // "Ya sürdürülür ya süpürülür": iptal `.part`'ı **korur** (yeniden başlatmak 200 MB'ı
        // çöpe atmak olurdu), ama satır silinince geriye tek bayt kalmaz.
        val library = LocalLibrary(root)
        library.put(record(state = DownloadState.QUEUED, path = null))
        val part = library.staging.part("vid1", TrackKind.VIDEO, 1).apply { writeBytes(ByteArray(4096)) }

        assertTrue(part.exists(), "iptal sonrası devam edilebilmeli")
        assertTrue(library.delete(video))
        assertFalse(part.exists(), "satır silinince yarım dosya da gitmeli")
    }
}

/**
 * Kayıt defteri: kalıcılık ve metin kaçışı.
 *
 * Başlıklar YouTube'dan geliyor; içinde sekme veya satır sonu bulunan tek bir video
 * adı, tüm kayıt dosyasını bozabilir. Kaçış bu yüzden test edilen bir davranış.
 */
class DownloadRecordStoreTest {

    @TempDir
    lateinit var dir: File

    private fun store() = DownloadRecords(File(dir, "kayitlar.tsv"))

    private fun record(id: String, title: String = "başlık") = DownloadRecord(
        videoId = VideoId(id),
        channelId = ChannelId("kanal-1"),
        title = title,
        durationSeconds = 19,
        quality = "720p",
        bytes = 42,
        state = DownloadState.READY,
        muxPath = MuxPath.MUXED,
        attempt = 1,
        createdAt = 1,
        completedAt = 2,
        error = null,
        conversion = "video=transmux(2)",
    )

    @Test
    fun `yazilan kayit yeniden okunur`() {
        val store = store()
        store.put(record("vid1"))

        val loaded = store.get(VideoId("vid1"))

        assertEquals(DownloadState.READY, loaded?.state)
        assertEquals(MuxPath.MUXED, loaded?.muxPath)
        assertEquals("video=transmux(2)", loaded?.conversion)
        assertEquals(ChannelId("kanal-1"), loaded?.channelId)
    }

    @Test
    fun `ayni video ikinci kez yazilirsa satir tekil kalir`() {
        val store = store()
        store.put(record("vid1"))
        store.put(record("vid1").copy(state = DownloadState.PAIRED, muxPath = MuxPath.PAIRED))

        assertEquals(1, store.all().size)
        assertEquals(DownloadState.PAIRED, store.get(VideoId("vid1"))?.state)
    }

    @Test
    fun `sekme ve satir sonu basligi bozmaz`() {
        val store = store()
        store.put(record("vid1", title = "kötü\tbaşlık\nikinci satır"))

        val loaded = store.get(VideoId("vid1"))

        assertEquals("kötü başlık ikinci satır", loaded?.title)
        assertEquals(1, store.all().size)
    }

    @Test
    fun `silinen kayit yeniden dirilmez`() {
        val store = store()
        store.put(record("vid1"))

        assertTrue(store.remove(VideoId("vid1")))
        assertNull(store.get(VideoId("vid1")))
        assertFalse(store.remove(VideoId("vid1")))
        // Yeni bir store aynı dosyayı okur: silme gerçekten diske yazıldı.
        assertNull(store().get(VideoId("vid1")))
    }

    @Test
    fun `bozuk satirlar atlanir digerleri okunur`() {
        val file = File(dir, "kayitlar.tsv")
        file.writeText("#eytb-download-v1\nbozuk satır\n")
        val store = DownloadRecords(file)
        store.put(record("vid1"))

        assertEquals(1, store.all().size)
    }
}
