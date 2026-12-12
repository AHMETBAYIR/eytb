package dev.eytb

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.eytb.auth.AttemptGate
import dev.eytb.auth.AttemptLimiter
import dev.eytb.auth.PinHasher
import dev.eytb.auth.RelockPolicy
import dev.eytb.policy.TrustedClock
import java.time.Duration
import java.time.Instant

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
 */
class ParentSession(
    private val store: ParentStore,
    private val clock: TrustedClock,
) {

    private val limiter = AttemptLimiter(store)

    /** Compose tarafından okunur; değişince arayüz yeniden çizilir. */
    var unlocked: Boolean by mutableStateOf(false)
        private set

    /** Uygulamanın arka plana düştüğü an (güvenilir saat). `null` = hiç düşmedi. */
    private var awaySince: Instant? = null

    fun pinState(): PinState = store.pinState()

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
     * Tek deneme. Hiçbir istisna fırlatmaz: kayıt yok/bozuksa [AttemptResult.Unavailable]
     * — fail-closed, çünkü "kayıt yok" asla "şifre yok" demek değildir.
     */
    fun attempt(pin: String, at: Instant = now()): AttemptResult {
        val state = store.pinState()
        if (state !is PinState.Ready) return AttemptResult.Unavailable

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
            PinHasher.verify(chars, state.record)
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
