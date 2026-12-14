package dev.eytb.download

import dev.eytb.policy.VideoId

/** Kuyruğa giren tek istek: **kimlik** (adres değil) + varsa seçenek kimliği. */
data class DownloadJob(
    val video: VideoId,
    val optionId: String? = null,
)

/** [DownloadQueue.submit] kararı — hiçbiri "sessizce yut" değil. */
sealed interface SubmitResult {
    /** Sıra boştu; iş **şimdi** başlar. */
    data object Started : SubmitResult

    /** Aynı video zaten iniyor: ikinci bir hat açılmaz. */
    data object AlreadyRunning : SubmitResult

    /** Aynı video zaten sırada: kuyrukta ikinci kez durmaz. */
    data object AlreadyWaiting : SubmitResult

    /**
     * Başka bir indirme sürüyor: iş **kuyruğa** girdi.
     *
     * @property position kaçıncı sırada (1 = bir sonraki).
     */
    data class Queued(val position: Int) : SubmitResult
}

/**
 * İndirme kuyruğu — **tek işçi, sıralı başlama**.
 *
 * ## Neden kuyruk (ve neden paralel değil)
 *
 * Paralel iki indirme: iki kat bağlantı, iki kat iptal yüzeyi ve iki `.part` dosyasının
 * aynı anda büyümesi. Kazanç, 300 MB'lık bir indirmede ölçülemeyecek kadar küçük
 * (`DownloadPipeline` başlığındaki aynı gerekçe). Ama **ikinci isteği yok saymak** da
 * yanlış: kullanıcı iki video seçtiyse ikincisi kaybolmamalı, sıraya girmeli.
 *
 * ## Ne saklamaz
 *
 * Bu sınıf **disk defteri değil**: süreçle birlikte doğar ve ölür. Kalıcı satır
 * (`DownloadRecords`) yalnız **kapıdan çözüldükten sonra** yazılabilir, çünkü `channelId`
 * zorunludur (ADR-0001) ve o kimlik ancak `GatedContentSource.streams` yanıtından gelir.
 * Kuyrukta bekleyen bir isteğin sütunu yoktur; ona uydurma bir `channelId` yazmak
 * "sahibi bilinmeyen indirme" üretmek olurdu. Bu yüzden sırada bekleyen istek **bellekte**
 * durur, başladığı anda `DownloadPipeline` gerçek `QUEUED` satırını yazar.
 *
 * @see DownloadService sıranın sahibi tek yer.
 */
class DownloadQueue {

    private val waiting = ArrayList<DownloadJob>()
    private var current: DownloadJob? = null

    /** Şu anda inen iş; yoksa `null`. */
    @Synchronized
    fun active(): DownloadJob? = current

    /** Sırada bekleyenler, sıra korunarak. */
    @Synchronized
    fun pending(): List<DownloadJob> = waiting.toList()

    /** Sıra uzunluğu — bildirimde "2 sırada" demek için. */
    @Synchronized
    fun size(): Int = waiting.size

    /**
     * İsteği sıraya koyar; karar döner ([SubmitResult]).
     *
     * Aynı video ikinci kez gelirse ne süren ne de bekleyen taraf bozulur: istek
     * yinelenmiş sayılır (etkinliğin yeniden kurulması yeni bir indirme başlatmamalı).
     */
    @Synchronized
    fun submit(job: DownloadJob): SubmitResult {
        if (current?.video == job.video) return SubmitResult.AlreadyRunning
        if (waiting.any { it.video == job.video }) return SubmitResult.AlreadyWaiting
        if (current == null) {
            current = job
            return SubmitResult.Started
        }
        waiting += job
        return SubmitResult.Queued(waiting.size)
    }

    /**
     * Süren iş bitti (başarı/hata/iptal). Sırada bekleyen varsa **devralır** ve döner;
     * yoksa `null` — servis kapanabilir.
     */
    @Synchronized
    fun finished(): DownloadJob? {
        current = null
        val next = if (waiting.isEmpty()) null else waiting.removeAt(0)
        current = next
        return next
    }

    /**
     * Kullanıcı iptali: süren iş **ve** kuyruk düşer.
     *
     * Sıra korunsaydı, "iptal ettim" diyen bir kullanıcının arkasından ikinci indirme
     * kendiliğinden başlardı — iptalin anlamı budur: dur.
     *
     * @return iptal edilen iş (yoksa `null`).
     */
    @Synchronized
    fun cancel(): DownloadJob? {
        val cancelled = current
        current = null
        waiting.clear()
        return cancelled
    }

    /** Servis ölürken bellek durumu zaten gider; testler ve `onDestroy` için açık sıfırlama. */
    @Synchronized
    fun clear() {
        current = null
        waiting.clear()
    }
}
