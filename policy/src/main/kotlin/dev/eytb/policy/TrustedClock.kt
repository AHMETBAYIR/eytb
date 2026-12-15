package dev.eytb.policy

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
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

    /**
     * Sunucu `Date` başlığı güvenilir saati düzeltti (ticket 79).
     *
     * `by = eski güvenilen an - sunucu zamanı`: pozitifse saat sunucunun **önündeydi** ve
     * geri kısıldı (asla sunucu zamanını geçmez); negatifse cihaz saati gerideydi ve
     * doğrulanmış sunucu zamanına çekildi. İki yönde de tüketilmiş süre iade edilmez.
     */
    data class ServerCorrection(val by: Duration) : ClockAnomaly
}

/**
 * Sunucu zamanı kaynağı (ticket 79).
 *
 * `:policy` Android'siz kalsın diye bir arayüzdür: uygulama mevcut HTTPS yanıtlarının
 * `Date` başlığından gözlediği anı verir, testler sahte kaynağı. Yeni ağ isteği yoktur.
 */
fun interface ServerTimeSource {
    /** Gözlenen sunucu zamanı; yanıt yoksa ya da `Date` yoksa `null`. */
    fun serverTime(): Instant?
}

/**
 * **güvenilir saat** — sistem saatinden bağımsız ilerleyen zaman kaynağı.
 *
 * Üç kural (ticket 08) + iki sınır (ADR-0012):
 * 1. **Aynı boot içinde duvar saati hiç okunmaz.** Zaman, monotonik sayaç farkıyla ilerler;
 *    dolayısıyla saati ileri ya da geri almak bütçeyi etkilemez — yalnızca denetim kaydına
 *    bir sıçrama yazar.
 * 2. **Sayaç, `System.nanoTime()` değil `SystemClock.elapsedRealtime()` olmalıdır.**
 *    `nanoTime` derin uykuda ilerlemez; doze'dan sonra politika saati saatlerce geride kalır
 *    ve çocuk bedava izler.
 * 3. **Durum kalıcıdır.** [Anchor] her flush'ta kaydedilir; süreç ölürse saat kaldığı yerden
 *    devam eder. Boot değişmişse monotonik sayaç sıfırlandığı için köprü duvar saatinden
 *    kurulur ve **asla geri gitmez** (kapalı cihazda izleme sayılmaz).
 * 4. **Üst sınır sunucu zamanıdır (ticket 79):** [observeServerTime] güvenilir saati
 *    gözlenen sunucu zamanına çeker; saat onu **asla geçemez**. Yeniden başlatma
 *    köprüsünün duvar saatine güvenmesinden doğan "saat ileri + yeniden başlat" açığı
 *    böylece kapanır.
 * 5. **Yeni gün yalnız doğrulanmış zamanla açılır:** son doğrulanmış günden (sunucu
 *    `Date`'i ya da ebeveyn vanası) sonraki bir tarihte politika **son doğrulanmış günü**
 *    değerlendirir ([Tick.policyLocal]); günlük bütçe yenilenmez. Çevrimiçiyken ilk yanıt
 *    günü doğrular.
 *
 * **Saat dilimi sabittir (ticket 78):** [zone] cihaz düzeyi ayardan gelir; Android'in
 * varsayılan dilimi değişse bile pencere bu dilimde hesaplanır. Dilim değişikliği PIN
 * arkasında yapılır ve [setZone] ile saatin dilimi güncellenir.
 *
 * Bu sınıf saati yorumlar; kalıcılık uygulama katmanının işidir (T08 §7; doğrulama günü
 * ve son doğrulanmış an `ParentStore`'da saklanır).
 *
 * **İş parçacığı güvenliği**: `tick()`, `observeServerTime()`, `trustParentValidation()` ve
 * `setZone()` durumu değiştirir. Uygulamada bu saat hem oynatma servisinden hem arayüzdeki
 * geri sayımdan okunuyor; senkronize olmasa iki okuma birbirinin `lastElapsed` değerini
 * ezer ve bütçe muhasebesi sessizce kayar (bir okuyucu ilerlemeyi saymaz, diğeri iki kez
 * sayar).
 */
class TrustedClock private constructor(
    initialZone: ZoneId,
    private val wallNow: () -> Instant,
    private val elapsedNow: () -> Duration,
    private val bootNow: () -> Int,
    private val tolerance: Duration,
    private var trusted: Instant,
    private var lastElapsed: Duration,
    private var lastBoot: Int,
    private var wallOffset: Duration,
    /** Son sunucu/vanası doğrulamasının anı; `null` = hiç doğrulanmadı. */
    private var lastValidatedAt: Instant?,
    /** Hiç doğrulanmamışken kabul edilen taban gün (ilk açılış günü). */
    private var baselineDay: LocalDate,
    /**
     * Şimdiye dek görülen **en büyük** sunucu zamanı (monoton taban). Sunucu zamanı gerçekte
     * geri gitmez; tabandan fazla geride gelen bir `Date` bayat/önbellek yanıtıdır ve güvenilir
     * saati geri çekmemelidir (ölçüldü 2026-12-15: bazı yanıtların `Date`'i ~1 gün gerideydi).
     * Uygulama bunu `ParentStore.clockServerSeen` ile kalıcı tutar.
     */
    private var lastServerSeen: Instant? = null,
) {

    @Volatile
    private var zoneValue: ZoneId = initialZone

    /** Sabit cihaz saat dilimi. `setZone` yalnız PIN arkasından çağrılır. */
    val zone: ZoneId get() = zoneValue

    /** Süreç ölürse kaybedilmemesi gerekenler. Her flush'ta yazılır. */
    data class Anchor(
        val trusted: Instant,
        val elapsed: Duration,
        val bootCount: Int,
        val wallOffset: Duration,
    )

    /** Bir okuma: güvenilen an, yerel karşılığı ve şüpheli bir olay varsa o. */
    data class Tick(
        val instant: Instant,
        /** Güvenilen anın sabit cihaz dilimindeki karşılığı (görüntüleme için). */
        val local: LocalDateTime,
        val suspicious: ClockAnomaly?,
        /**
         * Politikanın değerlendirdiği yerel an: tarih, son doğrulanmış günden ileriye
         * geçemez (ADR-0012(c)). Doğrulanmış günde [local] ile aynıdır.
         */
        val policyLocal: LocalDateTime,
        /** Zaman şu an doğrulanmış sayılıyor mu? (Vananın görünürlüğü buna bağlı.) */
        val validated: Boolean,
        /** Son doğrulanmış gün (hiç doğrulanmadıysa taban gün). */
        val validatedDay: LocalDate,
    )

    /** [observeServerTime] sonucu: saat ne oldu, hangi gün doğrulandı, kayıt ne yazacak? */
    data class ServerObservation(
        val trusted: Instant,
        /** Eski güvenilen an − sunucu zamanı (pozitif: saat geri kısıldı). */
        val correctedBy: Duration,
        val anomaly: ClockAnomaly?,
        val validatedDay: LocalDate,
        val previousValidatedDay: LocalDate?,
        val previouslyValidated: Boolean,
        /**
         * Sunucu `Date`'i daha önce görülen doğrulanmış server zamanından **tolerance'tan
         * fazla geride** olduğu için yok sayıldı (bayat/CDN/önbellek yanıtı). Durum değişmedi;
         * güvenilir saat geri çekilmedi. Ayrıntı: [observeServerTime].
         */
        val stale: Boolean = false,
    ) {
        val dayChanged: Boolean
            get() = !previouslyValidated || previousValidatedDay != validatedDay
    }

    @Synchronized
    fun tick(): Tick {
        val anomaly = advanceLocked()
        return currentTick(anomaly)
    }

    /**
     * Sunucu zamanı gözlemi (ticket 79): güvenilir saat bu anı **geçemez**.
     *
     * Sunucu `Date` başlığı saniye çözünürlüğünde ve ağ gecikmesi kadar geridedir; bu
     * yüzden anı olduğu gibi üst sınır kabul edip saati tam o ana çekmek güvenlidir —
     * cihaz gerçek zamandan en fazla birkaç saniye geride kalır, asla önüne geçmez. Aynı
     * gözlem günü doğrular: sonraki gün çevrimdışı geçerse yeni gün açılmaz.
     *
     * Tolerans (2 sn) yalnız **olay kaydı** içindir: normal ağ gecikmesi/truncation bir
     * `ServerCorrection` üretmez; belirgin sıçrama (duvar saati hilesi) üretir.
     */
    @Synchronized
    fun observeServerTime(server: Instant): ServerObservation {
        advanceLocked()
        val previousValidated = lastValidatedAt != null
        val previousDay = lastValidatedAt?.atZone(zoneValue)?.toLocalDate()
        val floor = lastServerSeen
        if (floor != null && server < floor.minus(tolerance)) {
            // **Bayat sunucu zamanı** (önbellek/CDN/saat sapması): daha önce görülen sunucu
            // zamanından fazla geride. Güvenilir saati geri çekmek bütçeyi geri verir ve günü
            // geri alır; bu yüzden yok sayılır — durum hiç değişmez.
            return ServerObservation(
                trusted = trusted,
                correctedBy = Duration.ZERO,
                anomaly = null,
                validatedDay = lastValidatedAt?.atZone(zoneValue)?.toLocalDate() ?: baselineDay,
                previousValidatedDay = previousDay,
                previouslyValidated = previousValidated,
                stale = true,
            )
        }
        val delta = Duration.between(server, trusted) // eski - sunucu
        trusted = server
        lastElapsed = elapsedNow()
        wallOffset = Duration.between(trusted, wallNow())
        lastValidatedAt = server
        if (floor == null || server > floor) lastServerSeen = server
        val day = server.atZone(zoneValue).toLocalDate()
        val anomaly = if (delta > tolerance || delta < tolerance.negated()) {
            ClockAnomaly.ServerCorrection(delta)
        } else {
            null
        }
        return ServerObservation(
            trusted = trusted,
            correctedBy = delta,
            anomaly = anomaly,
            validatedDay = day,
            previousValidatedDay = previousDay,
            previouslyValidated = previousValidated,
        )
    }

    /** [ServerTimeSource] arayüzünden tek okuma; kaynak yanıt vermediyse `null`. */
    fun observeFrom(source: ServerTimeSource): ServerObservation? =
        source.serverTime()?.let { observeServerTime(it) }

    /**
     * Ebeveyn vanası "Saati doğrulanmış say": güvenilir saatin şu anki hâli doğru kabul
     * edilir. Yalnız doğrulanmamışken ve PIN arkasından çağrılır ([ClockValve]); saat
     * ilerletilmez/kısılmaz, yalnız gün doğrulanmış olur ve tüketim korunur.
     */
    @Synchronized
    fun trustParentValidation(): Instant {
        advanceLocked()
        lastValidatedAt = trusted
        return trusted
    }

    /**
     * Sabit cihaz dilimini değiştirir (PIN arkasında, `AppContainer`/`ClockHolder`).
     * Doğrulanmış gün anı korunur; henüz doğrulanmamışsa taban gün yeni dilimde
     * hesaplanır (ilk gün henüz kilitlenmemiştir).
     */
    @Synchronized
    fun setZone(newZone: ZoneId) {
        if (newZone == zoneValue) return
        zoneValue = newZone
        if (lastValidatedAt == null) {
            baselineDay = trusted.atZone(newZone).toLocalDate()
        }
    }

    /** Son doğrulanmış gün (doğrulanmadıysa taban gün). */
    @Synchronized
    fun validatedDay(): LocalDate =
        lastValidatedAt?.atZone(zoneValue)?.toLocalDate() ?: baselineDay

    /**
     * Verilen anın politika yereli: tarih son doğrulanmış günden ileriye geçemez.
     * `BudgetPersister` döngü çıpasını hesaplarken aynı kuralı kullanır (ticket 79).
     */
    @Synchronized
    fun policyLocalAt(instant: Instant): LocalDateTime {
        val local = instant.atZone(zoneValue).toLocalDateTime()
        val validationDay = lastValidatedAt?.atZone(zoneValue)?.toLocalDate() ?: baselineDay
        val day = if (local.toLocalDate().isAfter(validationDay)) validationDay else local.toLocalDate()
        return LocalDateTime.of(day, local.toLocalTime())
    }

    /** Şu anın kalıcılaştırılabilir hâli. */
    @Synchronized
    fun anchor(): Anchor = Anchor(trusted, lastElapsed, lastBoot, wallOffset)

    /** Zamanı ilerletir; duvar/monotonik farkını hesaplar. Çağıran senkronize tutar. */
    private fun advanceLocked(): ClockAnomaly? {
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
        return anomaly
    }

    private fun currentTick(anomaly: ClockAnomaly?): Tick {
        val trustedLocal = trusted.atZone(zoneValue).toLocalDateTime()
        val trustedDay = trustedLocal.toLocalDate()
        val validationDay = lastValidatedAt?.atZone(zoneValue)?.toLocalDate() ?: baselineDay
        val validated = lastValidatedAt != null && !trustedDay.isAfter(validationDay)
        val effectiveDay = if (trustedDay.isAfter(validationDay)) validationDay else trustedDay
        return Tick(
            instant = trusted,
            local = trustedLocal,
            suspicious = anomaly,
            policyLocal = LocalDateTime.of(effectiveDay, trustedLocal.toLocalTime()),
            validated = validated,
            validatedDay = validationDay,
        )
    }

    companion object {
        private const val UNKNOWN_BOOT = -1

        /**
         * Kalıcı çıpadan doğ. Uygulama açılışta [Anchor] okur ve buradan devam eder.
         *
         * [baselineDay] ve [lastValidatedAt] doğrulama durumudur (ticket 79): son doğrulanmış
         * gün süreç ölümünde/reboot'ta kaybolmasın diye uygulama katmanı bunları verir.
         */
        fun fromAnchor(
            anchor: Anchor,
            zone: ZoneId,
            wallNow: () -> Instant,
            elapsedNow: () -> Duration,
            bootNow: () -> Int,
            tolerance: Duration = Duration.ofSeconds(2),
            baselineDay: LocalDate? = null,
            lastValidatedAt: Instant? = null,
            lastServerSeen: Instant? = null,
        ): TrustedClock = TrustedClock(
            initialZone = zone,
            wallNow = wallNow,
            elapsedNow = elapsedNow,
            bootNow = bootNow,
            tolerance = tolerance,
            trusted = anchor.trusted,
            lastElapsed = anchor.elapsed,
            lastBoot = anchor.bootCount,
            wallOffset = anchor.wallOffset,
            lastValidatedAt = lastValidatedAt,
            baselineDay = baselineDay ?: anchor.trusted.atZone(zone).toLocalDate(),
            lastServerSeen = lastServerSeen,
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
            baselineDay: LocalDate? = null,
            lastValidatedAt: Instant? = null,
            lastServerSeen: Instant? = null,
        ): TrustedClock {
            val wall = wallNow()
            return TrustedClock(
                initialZone = zone,
                wallNow = wallNow,
                elapsedNow = elapsedNow,
                bootNow = bootNow,
                tolerance = tolerance,
                trusted = wall,
                lastElapsed = elapsedNow(),
                lastBoot = bootNow(),
                wallOffset = Duration.ZERO,
                lastValidatedAt = lastValidatedAt,
                baselineDay = baselineDay ?: wall.atZone(zone).toLocalDate(),
                lastServerSeen = lastServerSeen,
            )
        }
    }
}
