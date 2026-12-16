package dev.eytb.data

/**
 * Player JS'inin (`base.js`, ~2 MB) kalıcı deposu — süreçler arası ilk açılış hızı.
 *
 * Neden: YouTube player JS'i sürüm hash'li (`jsUrl`), bir oturumda değişmez; ama süreç
 * yeniden başlayıp ilk yedek video açıldığında 2 MB yeniden indiriliyordu (ağa göre
 * ~0.6–1.4 s). [WebEmbeddedPlayer] önce bellekte (`playerJsCache`), sonra bu depoda arar;
 * diskte yoksa indirir ve buraya yazar. Anahtar [WebEmbeddedPlayer.playerJsCacheKey]'dir:
 * `/s/player/<id>/<dosya>.vflset/…` → `<id>-<dosya>`, kalıp yoksa tam `jsUrl`.
 *
 * Varsayılan [None] diske yazmaz (testler); `:app` dosya tabanlı uygulamayı verir
 * (`filesDir/yt-playerjs`). Hata sessizdir: depo bozuksa ağdan tazeleme yine çalışır.
 */
interface PlayerJsStore {
    fun load(key: String): String?

    fun save(key: String, js: String) {}

    object None : PlayerJsStore {
        override fun load(key: String): String? = null
    }
}
