package dev.eytb

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.eytb.auth.AttemptGate
import dev.eytb.auth.AttemptLimiter
import dev.eytb.auth.ParentPinStore
import dev.eytb.auth.PinChange
import dev.eytb.auth.PinChangeResult
import dev.eytb.auth.PinHasher
import dev.eytb.auth.RelockPolicy
import dev.eytb.policy.TrustedClock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * **Ebeveyn modu**'nun açık olup olmadığı — **yalnızca bellekte**.
 *
 * Süreç ölürse kilitli doğulur; bu yüzden durum `rememberSaveable`'a, `SavedStateHandle`'a
 * ya da diske **hiç** yazılmaz (ikisi de sistem tarafından diske yazılır). Soğuk açılış
 * her zaman **çocuk modu**'dur.
 *
 * ## Yeniden kilitlenme
 *
 * [onProcessStop] "uzakta kalma" anını, [onProcessStart] dönüşü işler; 60 saniyeden uzun
 * uzaklık [RelockPolicy] ile kilitler. Bağlama `ProcessLifecycleOwner` üzerinden yapılır
 * (`EytbApplication`), yani **etkinliklerin** bileşimi sayılır: arka planda müzik çalan
 * oynatma servisi ebeveyn modunu açık tutamaz.
 *
 * ## Deneme merdiveni
 *
 * Sayaç **doğrulamadan önce** kalıcılaştırılır ([AttemptLimiter.recordFailure] →
 * `ParentStore.save` → `commit()`): süreç, KDF çalışırken öldürülürse deneme yine
 * sayılmış olur. Doğru PIN gelince sayaç sıfırlanır (`reset`), yani "önce artır, sonra
 * iade et".
 *
 * ## PIN değiştirme (ticket 41)
 *
 * Kurallar `:auth`'ta ([PinChange]); buradaki tek ek iş **oturumun kapanması**: başarılı bir
 * değişimden sonra `unlocked = false`. Az önce PIN yazmış olmak, ebeveyn modunu açık
 * bırakmanın gerekçesi değil — `RelockPolicy` o andan sonra normal işliyor.
 */
class ParentSession(
    private val store: ParentPinStore,
    private val clock: TrustedClock,
) {

    private val limiter = AttemptLimiter(store)

    /** Değiştirme kuralı — mevcut PIN doğrulaması da aynı merdiveni kullanır. */
    private val changer = PinChange(store, limiter)

    /** Compose tarafından okunur; değişince arayüz yeniden çizilir. */
    var unlocked: Boolean by mutableStateOf(false)
        private set

    /** Uygulamanın arka plana düştüğü an (güvenilir saat). `null` = hiç düşmedi. */
    private var awaySince: Instant? = null

    /**
     * **PIN değiştirme** (ticket 41) — mevcut → yeni → yeni (tekrar), tek çağrı.
     *
     * Kural `:auth`'ta ([PinChange]): kilitliyken reddeder, mevcut PIN'i deneme merdiveniyle
     * doğrular, zayıf PIN'i `PinRules` ile reddeder, başarıda merdiveni **sıfırlar** (yeni PIN
     * eski PIN'in hatalarını miras almaz).
     *
     * **Askıya alır**: kuralın tamamı (mevcut PIN doğrulaması + yeni PIN'in hash'i, PBKDF2)
     * [Dispatchers.Default] üzerinde koşar; Compose'un ana iş parçacığı kilitlenmez
     * (`attempt` ile aynı kalıp).
     *
     * Buradaki iş: (1) giriş dizilerini geri dönüşte sıfırlamak, (2) başarıda oturumu
     * kapatmak. Oturum kapanmazsa PIN'i az önce giren kişi ebeveyn modunda kalırdı.
     */
    suspend fun changePin(current: String, newPin: String, confirm: String, at: Instant = now()): PinChangeResult {
        val a = current.toCharArray()
        val b = newPin.toCharArray()
        val c = confirm.toCharArray()
        val result = try {
            withContext(Dispatchers.Default) {
                changer.change(a, b, c, at)
            }
        } finally {
            a.fill('\u0000')
            b.fill('\u0000')
            c.fill('\u0000')
        }

        if (result is PinChangeResult.Changed) lock()
        return result
    }

    /** Güvenilir saat — koşullu beklemenin kaynağı budur, duvar saati değil. */
    fun now(): Instant = clock.tick().instant

    fun gate(now: Instant = now()): AttemptGate = limiter.gate(now)

    /** Ekranın "kaç deneme kaldı" metni için: kayıtlı sayaç. */
    fun failedCount(): Int = store.load().failedCount

    /** Kayıtlı bekleme bitişi (yoksa `null`) — sayaç buradan okunur. */
    fun lockedUntil(): Instant? = store.load().lockedUntil

    fun lock() {
        unlocked = false
    }

    /** `ProcessLifecycleOwner` ON_STOP. */
    fun onProcessStop(at: Instant = now()) {
        awaySince = at
    }

    /** `ProcessLifecycleOwner` ON_START: 60 sn'den uzun uzaklıkta kilitlenir. */
    fun onProcessStart(at: Instant = now()) {
        if (shouldRelock(at)) {
            lock()
        }
        awaySince = null
    }

    /**
     * Tek deneme. **Askıya alır**: PBKDF2 (600 000 tur) [Dispatchers.Default] üzerinde
     * koşar, böylece PIN kapısı Compose'un ana iş parçacığını kilitlemez. Sayacın
     * kalıcılaştırılması ve merdiven kararı yine çağıranın (ana) bağlamında, KDF'den
     * **önce** yapılır; iptal edilse bile deneme sayılmış kalır (fail-closed).
     *
     * Hiçbir istisna fırlatmaz: kayıt yok/bozuksa [AttemptResult.Unavailable] — fail-closed,
     * çünkü "kayıt yok" asla "şifre yok" demek değildir. Yalnız coroutine iptali yayılır.
     */
    suspend fun attempt(pin: String, at: Instant = now()): AttemptResult {
        // Kayıt yok/bozuk: fail-closed. `:auth` için ikisi aynı şey — `pinRecord()` `null`.
        val record = store.pinRecord() ?: return AttemptResult.Unavailable

        when (val gate = limiter.gate(at)) {
            is AttemptGate.Locked -> return AttemptResult.Cooling(gate.remaining)
            is AttemptGate.Open -> Unit
        }

        // Bozuk girdi KDF'ye gitmez; sayaç da artmaz (kullanıcı henüz bir tahmin
        // yazmadı). Ekran zaten 6 hane dolmadan "Giriş"i açmıyor.
        val chars = pin.toCharArray()
        if (!PinHasher.isValidLength(chars)) {
            chars.fill('\u0000')
            return AttemptResult.Incomplete
        }

        // 1) Sayacı ÖNCE yaz (commit). 2) Sonra KDF.
        val after = limiter.recordFailure(at)
        val ok = try {
            withContext(Dispatchers.Default) { PinHasher.verify(chars, record) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            false
        } finally {
            chars.fill('\u0000')
        }

        if (ok) {
            limiter.reset()
            unlocked = true
            return AttemptResult.Unlocked
        }

        return AttemptResult.Wrong(
            failedCount = after.failedCount,
            cooldown = AttemptLimiter.penaltyFor(after.failedCount),
        )
    }

    private fun shouldRelock(now: Instant): Boolean =
        unlocked && RelockPolicy.shouldRelock(awaySince, now)
}

/** [ParentSession.attempt] sonucu. Ekran metinleri buradan üretilir. */
sealed interface AttemptResult {

    data object Unlocked : AttemptResult

    /** Girdi 6 hane değil: deneme sayılmadı. */
    data object Incomplete : AttemptResult

    /**
     * Yanlış PIN. [cooldown] sıfırdan büyükse bekleme **şimdi** başladı
     * (`AttemptLimiter` merdiveni: ilk 5 hata cezasız, altıncıdan itibaren 30 sn…).
     */
    data class Wrong(val failedCount: Int, val cooldown: Duration) : AttemptResult

    /** Kilitli: KDF çalıştırılmadı, giriş kapalı. */
    data class Cooling(val remaining: Duration) : AttemptResult

    /** PIN kaydı yok/bozuk — fail-closed. */
    data object Unavailable : AttemptResult
}

/** `mm:ss` — bekleme sayacı ve "kalan deneme" metinleri tek yerde. */
internal fun Duration.mmss(): String {
    val total = seconds.coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}
