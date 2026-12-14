package dev.eytb.auth

import java.time.Duration
import java.time.Instant

/**
 * PIN kaydının okunması/yazılması — **kalıcılık `:app`'te**, kural burada.
 *
 * `pinRecord()` `null` dönerse kayıt yok ya da çözümlenemiyor: iki durum da **fail-closed**
 * (ADR-0004). `:app` ayrımı ekranda gösteriyor (`PinState.NeedsSetup` / `Broken`), kural
 * için ikisi aynı şey: doğrulanacak bir kayıt yok.
 */
interface PinVault {

    fun pinRecord(): PinRecord?

    fun savePin(record: PinRecord)
}

/** `:app`'in uyguladığı birleşik depo: kalıcı deneme durumu + PIN kaydı. */
interface ParentPinStore : AttemptStore, PinVault

/**
 * [PinChange.change] sonucu. Ekran metinleri buradan üretilir (`:app`).
 *
 * Hiçbir varyant PIN değeri taşımaz: sonuç, günlüğe ve arayüze yazılabilir.
 */
sealed interface PinChangeResult {

    /** Kayıt değişti. Çağıran **oturumu kapatmakla** yükümlü (`ParentSession`). */
    data object Changed : PinChangeResult

    /** Deneme merdiveni dolu: kilitli kapıyı açmak kilidi anlamsız kılardı. */
    data class Locked(val remaining: Duration) : PinChangeResult

    /** PIN kaydı yok/bozuk — fail-closed. */
    data object Unavailable : PinChangeResult

    /** Mevcut PIN 6 hane değil: deneme sayılmadı (henüz bir tahmin yazılmadı). */
    data object Incomplete : PinChangeResult

    /**
     * Mevcut PIN yanlış. Sayaç **arttı** ([failedCount]) ve kayıt **değişmedi**;
     * [cooldown] sıfırdan büyükse bekleme şimdi başladı.
     */
    data class WrongCurrent(val failedCount: Int, val cooldown: Duration) : PinChangeResult

    /** Yeni PIN zayıf: hangi kural (`PinRules`). */
    data class Weak(val rule: PinRule) : PinChangeResult

    /** İki yeni PIN aynı değil. */
    data object Mismatch : PinChangeResult
}

/**
 * **PIN değiştirme** kuralı: mevcut → yeni → yeni (tekrar).
 *
 * Sıra bilinçli ve dördü de bir iddiayı taşıyor:
 *
 * 1. **Kilitliyken değiştirme kapalı** ([PinChangeResult.Locked]). Deneme merdiveni dolmuşsa
 *    doğrulanacak bir "mevcut PIN" yoktur; kilidi açan yol, kilidin kendisi olurdu.
 * 2. **Mevcut PIN doğrulanır** — `AttemptLimiter` ile, tıpkı kapıda olduğu gibi: sayaç
 *    **doğrulamadan önce** yazılır (`increment-then-verify`), yoksa süreç öldürmek ücretsiz
 *    deneme kazandırırdı. Yanlışsa kayıt değişmez, sayaç artar.
 * 3. **Doğru mevcut PIN merdiveni sıfırlar**: kişi tahmin eden değil, PIN'i bilen. Yeni PIN
 *    eski PIN'in hatalarını **miras almaz** — aksi hâlde "PIN'imi değiştirdim" diyen ebeveyn
 *    bir sonraki açılışta kendini kilitli bulurdu (ticket 41).
 * 4. **Yeni PIN `PinRules`'tan geçer** (kurulumla aynı kural, tek kaynak) ve iki giriş
 *    eşleşir. Sonra kayıt yazılır, sayaç bir kez daha sıfırlanır.
 *
 * Oturumun kapanması bu sınıfın işi **değil**: `:auth` bir oturum görmez. Kural şurada
 * yazılı ki okuyan görsün — `:app/ParentSession`, `Changed` sonucunda `lock()` çağırır.
 */
class PinChange(private val vault: PinVault, private val limiter: AttemptLimiter) {

    /**
     * Tek deneme. İstisna fırlatmaz: KDF hatası yanlış PIN gibi ele alınır (kapıyla aynı
     * davranış). Giriş dizileri çağıranın malı; **çağıran sıfırlar** (`ParentSession`).
     */
    fun change(current: CharArray, newPin: CharArray, confirm: CharArray, now: Instant): PinChangeResult {
        val record = vault.pinRecord() ?: return PinChangeResult.Unavailable

        when (val gate = limiter.gate(now)) {
            is AttemptGate.Locked -> return PinChangeResult.Locked(gate.remaining)
            is AttemptGate.Open -> Unit
        }

        if (!PinHasher.isValidLength(current)) return PinChangeResult.Incomplete

        val after = limiter.recordFailure(now)
        val matches = runCatching { PinHasher.verify(current, record) }.getOrDefault(false)
        if (!matches) {
            return PinChangeResult.WrongCurrent(
                failedCount = after.failedCount,
                cooldown = AttemptLimiter.penaltyFor(after.failedCount),
            )
        }

        // Mevcut PIN doğru: merdiven buradan itibaren yeni PIN'in değil, kişinin durumudur.
        limiter.reset()

        PinRules.violation(newPin)?.let { return PinChangeResult.Weak(it) }
        if (!newPin.contentEquals(confirm)) return PinChangeResult.Mismatch

        vault.savePin(PinHasher.create(newPin))
        // Kayıttan sonra bir kez daha: yeni PIN'e geçen sayaç **hiç** olmalı, sıfıra yakın değil.
        limiter.reset()
        return PinChangeResult.Changed
    }
}
