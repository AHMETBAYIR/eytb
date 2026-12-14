package dev.eytb.download

/**
 * `startForeground` **yalnız durum geçişinde** çağrılır — ilerleme güncellemesinde değil.
 *
 * ## Neden bu sınıf var
 *
 * `startForeground` servisi ön plana **geçirir**; ilerleme çubuğunu güncellemenin yolu bu
 * değil, aynı kimlikle `NotificationManager.notify`'dir. Her ilerleme güncellemesinde
 * (indirme sırasında saniyede birkaç kez) `startForeground` çağırmak:
 *
 * 1. her seferinde `FOREGROUND_SERVICE_TYPE_DATA_SYNC` geçişi bildirir — sistem tarafında
 *    gereksiz iş ve log gürültüsü,
 * 2. FGS zaman bütçesi muhasebesini tekrar tekrar tetikler (targetSdk 36, 6 saat),
 * 3. aynı bildirimi iki yoldan (servis + `NotificationManager`) yazdığı için titreyen
 *    çubuk üretir.
 *
 * Burada karar **tek yerde**: aynı durum için ikinci kez `true` dönmez. Ayrıntı: LibreTube
 * `DownloadService.kt:405-418` aynı ayrımı yapıyor (yalnız geçişte `startForeground`,
 * güncellemede `notify`).
 */
class ForegroundTransitions {

    private var last: DownloadState? = null

    /** Kaç kez ön plana geçildi — teşhis ve test sayacı. */
    var entered: Int = 0
        private set

    /**
     * @return `true` → `startForeground` **çağrılmalı** (ilk giriş ya da durum değişti);
     *   `false` → yalnız `notify` ile bildirimi tazele.
     */
    @Synchronized
    fun shouldEnter(state: DownloadState): Boolean {
        if (last == state) return false
        last = state
        entered++
        return true
    }

    /** Son görülen durum; `null` = henüz ön plana geçilmedi. */
    @Synchronized
    fun state(): DownloadState? = last

    /**
     * Servis ön plandan çıktı (`stopForeground`): bir sonraki iş yeniden **geçiş** yapar.
     * Sıfırlanmasaydı, aynı durumda başlayan ikinci indirme ön plana hiç geçmez ve
     * sistem servisi birkaç saniye içinde öldürürdü.
     */
    @Synchronized
    fun reset() {
        last = null
    }
}
