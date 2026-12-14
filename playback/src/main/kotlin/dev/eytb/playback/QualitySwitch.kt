/*
 * Kaynak: LibreTube (GPL-3.0), services/AbstractPlayerService.kt (SET_RESOLUTION dalı,
 * satır 173-180) ve ui/views/CustomExoPlayerView.kt (`onQualityClicked` satır 1015-1044,
 * `setPlayerResolution` satır ~1057). Upstream kalite değişiminde oynatıcıyı **yeniden
 * hazırlıyor**; biz de aynı mekanizmayı kullanıyoruz — tek fark, kaynağı kapıdan yeniden
 * çözmek zorunda olmamız (ADR-0001).
 *
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.playback

/**
 * Kalite değişiminin **konum** kuralı — saf hesap, Android'siz test edilir.
 *
 * ## Neden konum ayrı bir karar
 *
 * `NewPipeExtractor v0.27.1` çok temsilli bir VOD MPD'si üretmiyor: yalnız
 * `YoutubeProgressiveDashManifestCreator` var ve o tek `Representation` yazıyor. Yani
 * oynatıcıda aynı anda seçilebilecek ikinci bir kalite **yok** — kalite değişimi
 * kaynağın yeniden kurulması demek (LibreTube da böyle yapıyor). Yeniden hazırlama ise
 * `ExoPlayer.prepare()`'ı konum 0'a döndürür; kullanıcının videoda 12. dakikada olması
 * bu yüzden kaybolabilir.
 *
 * Kural iki taraflı yazılı çünkü tek taraflı yazmak iki ayrı varsayım doğurur:
 *
 * 1. Arayüz, değişimi isterken **o anki konumu** açıkça gönderir ([startPositionMs]).
 * 2. Servis, açık konumu **her zaman** "bellekteki devam işareti"ne tercih eder
 *    ([effectiveStartMs]) — devam işareti saniyeler önce yazılmış olabilir ve kalite
 *    değişiminde kullanıcıyı geriye sıçratırdı.
 *
 * Tik (250 ms) ile yazılan konum ile `onSavePosition` çağrısı arasındaki fark bir kare
 * kadardır; "kalite değiştirdim, video başa döndü" şikâyetini üreten şey bu fark değil,
 * hiç konum göndermemektir.
 */
object QualitySwitch {

    /**
     * Kalite değişiminde kullanılacak başlangıç konumu (ms). Negatif konum (oynatıcı
     * henüz hazır değil, `C.TIME_UNSET` türevi değerler) **0**'a çekilir: anlamsız bir
     * negatif değer, servis tarafında "devam işaretini kullan" anlamına gelen
     * `START_FROM_RESUME` ile karışırdı.
     */
    fun startPositionMs(currentPositionMs: Long): Long = currentPositionMs.coerceAtLeast(0L)

    /**
     * Servis tarafı: hangi konumdan devam edilecek?
     *
     * @param requestedMs istekle gelen konum; `START_FROM_RESUME` (negatif) = "bilmiyorum".
     * @param resumeMs bellekten/diskten okunan devam işareti.
     */
    fun effectiveStartMs(requestedMs: Long, resumeMs: Long): Long =
        if (requestedMs >= 0L) requestedMs else resumeMs.coerceAtLeast(0L)

    /**
     * Yeniden hazırlamadan **sonra** oynatma isteği ne olacak?
     *
     * ## Neden ayrı bir kural (cihazdaki arıza)
     *
     * Kalite değişimi kaynağı yeniden kurar; `applyResolution` ise her hazırlamada
     * `playWhenReady = true` yazıyordu. Sonuç: **duraklatılmış** bir videoda kalite
     * değiştiren kullanıcı, kendi isteği dışında oynatmayı başlatıyordu. Oynatma isteği
     * "kalite" değil "oynatıcı" durumudur; yeniden hazırlama onu **devralmalı**, kendi
     * kararını vermemeli.
     *
     * Kaynak: Flow `player/media/MediaLoader.kt:195-209` — yeniden yüklemede
     * `exoPlayer.playWhenReady = playWhenReady` (çağrı anında yakalanan değer).
     *
     * Kural **yalnız kalite değişiminde** ses çıkarıyor: yeni bir video açmak
     * (`isQualityChange = false`) oynatma kararını kullanıcıdan alır ve her zaman oynar.
     * Duraklatılmış videoyu genelleştirmek, "A'yı duraklattım, B de duraklatılmış açılsın"
     * gibi bir davranış üretirdi; bu ürünün istediği o değil.
     *
     * @param currentlyPlaying yeniden hazırlama **isteği** anındaki `playWhenReady`.
     * @param isQualityChange istek aynı videonun başka bir temsili mi (`option != null`)?
     */
    fun echoPlayWhenReady(currentlyPlaying: Boolean, isQualityChange: Boolean): Boolean =
        if (isQualityChange) currentlyPlaying else true
}
