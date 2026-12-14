package dev.eytb.debug

// DEBUG ONLY — release'te yok.

/**
 * Köprünün **gönderen kapısı** (ticket 70).
 *
 * Neden vardı: `DebugBridge` manifest'te `exported="true"` ve **izinsizdi**, yani cihazdaki
 * herhangi bir uygulama `am broadcast -a dev.eytb.DEBUG --es op reset` göndererek veriyi
 * silebiliyor, PIN'i değiştirebiliyor, allowlist'i bozabiliyordu. Kural artık tek yerde:
 * yalnız **kabuk (uid 2000)**, **kendi uid'imiz** ve **kök (uid 0)**.
 *
 * Saf tutuldu (Android tipi yok, `Process.INVALID_UID` yerine [UNKNOWN_UID] sabiti) ki
 * emülatörsüz/cihazsız test edilebilsin: `allowedSender(2000, self)` gibi.
 *
 * **Bilinmeyen uid fail-closed**: `null` ve [UNKNOWN_UID] reddedilir. Sessizce "izin ver"
 * varsayımı, kapının kendisini kapı olmaktan çıkarırdı.
 */
internal object SenderGuard {

    /** `adb shell` / `am broadcast` her zaman bu uid'den gelir — tüm doğrulama zinciri buna bağlı. */
    const val SHELL_UID = 2000

    /** `adb root` / `su`. */
    const val ROOT_UID = 0

    /**
     * `android.os.Process.INVALID_UID` ile **aynı değer** (-1): platform, gönderenin uid'ini
     * atfedemediğinde bunu döndürür. Android tipi import etmeden aynı sözleşme.
     */
    const val UNKNOWN_UID = -1

    /**
     * @param sentFromUid `BroadcastReceiver.getSentFromUid()` sonucu; API < 34'te yok → `null`.
     * @param selfUid `Process.myUid()` — kendi kendine broadcast (test/köprü içi) serbest.
     */
    fun allowedSender(sentFromUid: Int?, selfUid: Int): Boolean {
        if (sentFromUid == null || sentFromUid == UNKNOWN_UID) return false
        return sentFromUid == SHELL_UID || sentFromUid == selfUid || sentFromUid == ROOT_UID
    }
}
