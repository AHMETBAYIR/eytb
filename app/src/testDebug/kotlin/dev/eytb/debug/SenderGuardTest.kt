package dev.eytb.debug

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * **Köprü yalnız kabuktan ve kendi uid'inden gelir** (ticket 70).
 *
 * Kapı saf bir fonksiyon olduğu için cihaz/emülatör gerekmiyor; `exported="true"` +
 * izinsiz receiver'ın açtığı yüzey (`op reset`, `op pin-change`, `op unallow`) burada
 * uid düzeyinde kapatılıyor.
 */
class SenderGuardTest {

    /** Tipik uygulama uid'i — kabuk da, kendi uid'imiz de değil. */
    private val stranger = 10123

    /** Temsili "bizim uygulama" uid'i (Android'de 10xxx aralığı). */
    private val self = 10567

    @Test
    fun `kopru yalniz kabuk ve kendi uidinden gelir`() {
        // Geçenler: adb shell (2000), kendi uid'imiz, root (0).
        assertTrue(SenderGuard.allowedSender(SenderGuard.SHELL_UID, self), "kabuk (2000) geçmeli")
        assertTrue(SenderGuard.allowedSender(self, self), "kendi uid'i geçmeli")
        assertTrue(SenderGuard.allowedSender(SenderGuard.ROOT_UID, self), "kök (0) geçmeli")

        // Geçmeyenler: yabancı uygulamalar. İki uç (0'a ve 2000'e komşu) ayrıca yazılı ki
        // "aralık" gibi görünen bir kontrol yanlışlıkla eklenmesin.
        assertFalse(SenderGuard.allowedSender(stranger, self), "yabancı uid (10123) geçmemeli")
        assertFalse(SenderGuard.allowedSender(1, self), "uid 1 geçmemeli")
        assertFalse(SenderGuard.allowedSender(self + 1, self), "komşu uid geçmemeli")
        assertFalse(SenderGuard.allowedSender(1000, self), "system (1000) geçmemeli")
    }

    /**
     * **Fail-closed**: platform göndereni atfedemediğinde `getSentFromUid()` `INVALID_UID`
     * (-1) döndürür ve API < 34'te değer hiç yoktur (`null`). İkisi de **reddedilir**:
     * "bilinmiyor" asla "izin var" sayılmaz.
     */
    @Test
    fun `bilinmeyen uid reddedilir`() {
        assertFalse(SenderGuard.allowedSender(null, self), "null (API<34) reddedilmeli")
        assertFalse(
            SenderGuard.allowedSender(SenderGuard.UNKNOWN_UID, self),
            "INVALID_UID/-1 reddedilmeli",
        )
        assertFalse(SenderGuard.allowedSender(SenderGuard.UNKNOWN_UID, SenderGuard.UNKNOWN_UID))
    }
}
