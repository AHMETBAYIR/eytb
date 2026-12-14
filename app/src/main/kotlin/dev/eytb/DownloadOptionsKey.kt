package dev.eytb

/**
 * İndirme popup'ının liste **tazelenme anahtarı** — kalite tavanı + allowlist revizyonu
 * (ticket 48).
 *
 * ## Neden ayrı bir tip
 *
 * Liste iki şeye bağlı: ebeveynin kalite tavanı (`AppContainer.streamHeightCap()`) ve
 * allowlist revizyonu ([AppContainer.revision]). İkisi değişince popup'ın elindeki liste
 * **eski** kalır: tavan 720p'ye indiğinde ekranda 1080p satırı durmaya devam ederse,
 * kullanıcı tıklanamayacak bir satır görür. Tazelenme Compose'un `produceState` anahtarıyla
 * yapılıyor; anahtarın **ne olduğu** kuralın kendisi olduğu için burada, saf ve Android'siz
 * bir tipte duruyor: `:app` birim testi (emülatörsüz) "tavan değişince anahtar değişir"
 * iddiasını doğrudan koşabiliyor.
 *
 * `revision` **okunmak zorunda** (bir kopyası alınmak değil): `streamHeightCap()` bayrağı
 * SharedPreferences'tan okuyor, yani kendi başına gözlemlenebilir değil. Sürüm sayacı
 * `bump()` ile artıyor (`saveDataSaver` → `bump`), Compose da onu yeniden hesaplamada
 * gözlemliyor.
 */
data class DownloadOptionsKey(
    /** `AppContainer.streamHeightCap()` — oynatıcıyla **aynı** tavan (tek kaynak). */
    val heightCap: Int,
    /** `AppContainer.revision` — allowlist değişince artan sürüm sayacı. */
    val allowlistRevision: Int,
) {
    companion object {
        /** Anahtar **her** yeniden hesaplamada okunur: değişen değer, yeni anahtar. */
        fun of(heightCap: Int, allowlistRevision: Int): DownloadOptionsKey =
            DownloadOptionsKey(heightCap, allowlistRevision)
    }
}
