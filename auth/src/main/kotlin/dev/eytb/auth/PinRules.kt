package dev.eytb.auth

/**
 * **Zayıf PIN** kuralı — 6 hane ve tahmin edilebilir desenler yok.
 *
 * Kural **tek yerde** durur: ilk kurulum ([PinSetup]) ve PIN değiştirme ([PinChange]) aynı
 * fonksiyonu çağırır. İki kopya olsaydı biri güncellenir, diğeri sessizce eski kuralı
 * uygulamaya devam ederdi — ve "zayıf PIN reddedilir" iddiası yalnız bir yolda doğru olurdu.
 *
 * Kuralın **metni** burada değil `:app`'te: bu modül Android'siz ve dilsiz kalır, gerekçe
 * `DenyReason` ile aynı sözleşme — gerekçe enum'ı taşınır, cümle arayüzde kurulur.
 */
enum class PinRule(val id: String) {

    /** 6 hane değil ya da rakam dışı karakter var (ADR-0004: 6 hane). */
    NOT_SIX_DIGITS("alti-hane"),

    /** `111111`, `222222`…: tüm haneler aynı. Uzayı 1'e indirir. */
    REPEATED("ayni-rakam"),

    /** `123456`, `654321`: her hane bir öncekinin ±1'i. */
    SEQUENCE("sirali"),
}

/**
 * Kuralın kendisi: **saf fonksiyon**, yan etkisiz, dilsiz.
 *
 * Uzunluk/hane kontrolü [PinHasher.isValidLength]'e devredilir — ikinci bir uzunluk sabiti
 * yazmak, `PIN_LENGTH` değiştiğinde iki farklı cevap üretirdi.
 */
object PinRules {

    /** Kuralı çiğniyorsa **hangisi** olduğunu döndürür; geçerliyse `null`. */
    fun violation(pin: CharArray): PinRule? = when {
        !PinHasher.isValidLength(pin) -> PinRule.NOT_SIX_DIGITS
        isRepeated(pin) -> PinRule.REPEATED
        isSequence(pin) -> PinRule.SEQUENCE
        else -> null
    }

    fun isAcceptable(pin: CharArray): Boolean = violation(pin) == null

    private fun isRepeated(pin: CharArray): Boolean = pin.all { it == pin[0] }

    /**
     * Ardışık artan ya da azalan. En az 3 hane anlamlı; 6 hane zaten kuralın parçası,
     * ama fonksiyon tek başına da doğru kalsın.
     */
    private fun isSequence(pin: CharArray): Boolean {
        if (pin.size < 3) return false
        var ascending = true
        var descending = true
        for (index in 1 until pin.size) {
            val step = pin[index] - pin[index - 1]
            if (step != 1) ascending = false
            if (step != -1) descending = false
        }
        return ascending || descending
    }
}

/** Kurulum yolunun sonucu: ya kayıt, ya gerekçe. Sessiz "olmadı" yok. */
sealed interface PinSetupResult {

    data class Saved(val record: PinRecord) : PinSetupResult

    /** Zayıf PIN: kayıt **yazılmadı**; hangi kurala takıldığı çağıranda. */
    data class Weak(val rule: PinRule) : PinSetupResult
}

/**
 * **İlk kurulum** yolunun tek kapısı: kural + kayıt üretimi.
 *
 * `:app` yalnız bunu çağırır ([dev.eytb.AppContainer.completeSetup]), yani kurulum ekranı
 * kuralı atlayamaz. Debug köprüsünün cihaz fikstürü bilinçli istisnadır ve `app/src/debug`
 * içinde kalır (ürün yolunda kuralı atlayan bir API yok).
 */
object PinSetup {

    fun create(pin: CharArray): PinSetupResult =
        PinRules.violation(pin)
            ?.let { PinSetupResult.Weak(it) }
            ?: PinSetupResult.Saved(PinHasher.create(pin))
}
