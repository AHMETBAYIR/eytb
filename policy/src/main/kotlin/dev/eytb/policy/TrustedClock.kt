package dev.eytb.policy

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** **güvenilir saat**'in yakaladığı olay. Hepsi denetim kaydı içindir; hiçbiri bütçeyi geri vermez. */
sealed interface ClockAnomaly {

    /** Duvar saati, monotonik saatten fazla ileri gitmiş (saat ileri alınmış olabilir). */
    data class ForwardJump(val by: Duration) : ClockAnomaly

    /** Duvar saati, monotonik saatten fazla geri gitmiş. */
    data class BackwardJump(val by: Duration) : ClockAnomaly

    /** Cihaz yeniden başlamış: monotonik sayaç sıfırlandı, köprü duvar saatinden kuruldu. */
    data class RebootBridge(val by: Duration) : ClockAnomaly
}

/**
 * **güvenilir saat** — sistem saatinden bağımsız ilerleyen zaman kaynağı.
 *
 * Üç kural:
 * 1. **Aynı boot içinde duvar saati hiç okunmaz.** Zaman, monotonik sayaç farkıyla ilerler;
 *    dolayısıyla saati ileri ya da geri almak bütçeyi etkilemez — yalnızca denetim kaydına
 *    bir sıçrama yazar.
 * 2. **Sayaç, `System.nanoTime()` değil `SystemClock.elapsedRealtime()` olmalıdır.**
 *    `nanoTime` derin uykuda ilerlemez; doze'dan sonra politika saati saatlerce geride kalır
 *    ve çocuk bedava izler.
 * 3. **Durum kalıcıdır.** [Anchor] her flush'ta kaydedilir; süreç ölürse saat kaldığı yerden
 *    devam eder. Boot değişmişse monotonik sayaç sıfırlandığı için köprü duvar saatinden
 *    kurulur ve **asla geri gitmez** (kapalı cihazda izleme sayılmaz).
 *
 * Bu sınıf saati yorumlar; kalıcılık uygulama katmanının işidir (T08 §7).
 *
 * **İş parçacığı güvenliği**: `tick()` ve `anchor()` durumu değiştirir. Uygulamada bu
 * saat hem oynatma servisinden hem arayüzdeki geri sayımdan okunuyor; senkronize
 * olmasa iki okuma birbirinin `lastElapsed` değerini ezer ve bütçe muhasebesi
 * sessizce kayar (bir okuyucu ilerlemeyi saymaz, diğeri iki kez sayar).
 */
class TrustedClock private constructor(
    val zone: ZoneId,
    private val wallNow: () -> Instant,
    private val elapsedNow: () -> Duration,
    private val bootNow: () -> Int,
    private val tolerance: Duration,
    private var trusted: Instant,
    private var lastElapsed: Duration,
    private var lastBoot: Int,
    private var wallOffset: Duration,
) {

    /** Bir okuma: güvenilen an, yerel karşılığı ve şüpheli bir olay varsa o. */
    data class Tick(
        val instant: Instant,
        val local: LocalDateTime,
        val suspicious: ClockAnomaly?,
    )

    /** Süreç ölürse kaybedilmemesi gerekenler. Her flush'ta yazılır. */
    data class Anchor(
        val trusted: Instant,
        val elapsed: Duration,
        val bootCount: Int,
        val wallOffset: Duration,
    )

    @Synchronized
    fun tick(): Tick {
        val elapsed = elapsedNow()
        val boot = bootNow()
        val wall = wallNow()

        val anomaly: ClockAnomaly?
        val advanced: Duration

        // Yeniden başlatma kanıtı: boot sayacı değişti **ya da** monotonik sayaç geriledi.
        // Sayaç tek bir boot içinde asla gerilemez; gerilemişse cihaz yeniden başlamıştır —
        // `BOOT_COUNT` okunamıyorsa (-1) bile. Eskiden yalnız sayaca bakılıyordu: sayacı
        // bilinmeyen cihazda köprü kurulmuyor, ilerleme negatif oluyor ve güvenilir saat
        // **geri gidiyordu** — geri giden saat bütçeyi geri verir.
        if (elapsed < lastElapsed ||
            (boot != lastBoot && lastBoot != UNKNOWN_BOOT && boot != UNKNOWN_BOOT)
        ) {
            // Yeniden başlatma: monotonik sayaç sıfırlandı, köprüyü duvar saatinden kur.
            // Geri gitmesine izin verilmez: kapalı cihazda izleme sayılmaz.
            val wallReference = trusted.plus(wallOffset)
            val bridged = Duration.between(wallReference, wall).coerceAtLeast(Duration.ZERO)
            advanced = bridged
            anomaly = ClockAnomaly.RebootBridge(bridged)
        } else {
            // Savunma: aynı boot'ta ilerleme negatif olamaz; olursa sıfır say (asla geri gitmez).
            advanced = elapsed.minus(lastElapsed).coerceAtLeast(Duration.ZERO)
            val wallDelta = Duration.between(trusted.plus(wallOffset), wall)
            anomaly = when {
                wallDelta > advanced.plus(tolerance) ->
                    ClockAnomaly.ForwardJump(wallDelta.minus(advanced))

                wallDelta < advanced.minus(tolerance) ->
                    ClockAnomaly.BackwardJump(advanced.minus(wallDelta))

                else -> null
            }
        }

        trusted = trusted.plus(advanced)
        lastElapsed = elapsed
        lastBoot = boot
        wallOffset = Duration.between(trusted, wall)

        return Tick(
            instant = trusted,
            local = trusted.atZone(zone).toLocalDateTime(),
            suspicious = anomaly,
        )
    }

    /** Şu anın kalıcılaştırılabilir hâli. */
    @Synchronized
    fun anchor(): Anchor = Anchor(trusted, lastElapsed, lastBoot, wallOffset)

    companion object {
        private const val UNKNOWN_BOOT = -1

        /**
         * Kalıcı çıpadan doğ. Uygulama açılışta [Anchor] okur ve buradan devam eder.
         */
        fun fromAnchor(
            anchor: Anchor,
            zone: ZoneId,
            wallNow: () -> Instant,
            elapsedNow: () -> Duration,
            bootNow: () -> Int,
            tolerance: Duration = Duration.ofSeconds(2),
        ): TrustedClock = TrustedClock(
            zone = zone,
            wallNow = wallNow,
            elapsedNow = elapsedNow,
            bootNow = bootNow,
            tolerance = tolerance,
            trusted = anchor.trusted,
            lastElapsed = anchor.elapsed,
            lastBoot = anchor.bootCount,
            wallOffset = anchor.wallOffset,
        )

        /**
         * Sıfırdan do (ilk kurulum, ya da çıpa okunamadı). İlk okuma duvar saatine güvenir.
         *
         * **Yalnızca JVM içindir**: Android'de `elapsedNow` olarak
         * `SystemClock.elapsedRealtime()` verilmelidir, `System.nanoTime()` **değil**.
         */
        fun fresh(
            zone: ZoneId,
            wallNow: () -> Instant,
            elapsedNow: () -> Duration,
            bootNow: () -> Int = { UNKNOWN_BOOT },
            tolerance: Duration = Duration.ofSeconds(2),
        ): TrustedClock {
            val wall = wallNow()
            return TrustedClock(
                zone = zone,
                wallNow = wallNow,
                elapsedNow = elapsedNow,
                bootNow = bootNow,
                tolerance = tolerance,
                trusted = wall,
                lastElapsed = elapsedNow(),
                lastBoot = bootNow(),
                wallOffset = Duration.ZERO,
            )
        }
    }
}
