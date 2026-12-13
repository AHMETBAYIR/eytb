/*
 * Kaynak: Flow (GPL-3.0), data/local/ThumbnailQuality.kt (enum + `fromName`)
 *         ve data/images/ThumbnailTierPolicy.kt (tier adları / boyutları).
 * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.gate

/**
 * Bir thumbnail'in hangi boyutu istendiği — **kullanıcı tavanı**, çizilen boyut değil.
 *
 * Flow'dan farkı bilinçli: orada kalite, kartın ekranda kapladığı pikseli ölçüp en küçük
 * yeterli tier'ı seçiyor (`ThumbnailTierPolicy.pick`, Coil'in `DrawnSizeImage`'ını
 * gerektiriyor). eytb'de görsel yükleyici bağımlılığı yok (`RemoteImage`), ve ayar zaten
 * "ne kadar veri harcansın" sorusudur — bu yüzden burada kalite doğrudan bir tavandır.
 *
 * `OFF` (Flow'da "hiçbir şey indirilmez") **yok**: ticket 17 üç seviye istiyor ve
 * thumbnail'i tamamen kapatmak, feed'i tanınmaz hâle getirirdi.
 */
enum class ThumbnailQuality {
    LOW,
    MEDIUM,
    HIGH,
    ;

    companion object {
        /**
         * Depodan gelen ham metni çözer. Bilinmeyen/bozuk değer **`HIGH`**'a düşer:
         * bugünkü davranış (extractor'ın verdiği en büyük görsel) böylece korunur ve
         * bozuk bir tercih sessizce görüntü kalitesini düşürmez.
         */
        fun fromName(name: String?): ThumbnailQuality = entries.firstOrNull { it.name == name } ?: HIGH
    }
}

/**
 * Thumbnail URL'sinin **yol parçasını** kaliteye göre değiştiren saf yardımcı.
 *
 * ## Neden `videoId`'den URL kurulmuyor (ADR-0001)
 *
 * Flow `YouTubeThumbnail.kt`'te URL'yi `https://i.ytimg.com/vi/<videoId>/<ad>.jpg` diye
 * **kuruyor**. eytb'de thumbnail adresi **kapıdan** gelir (`VideoSummary.thumbnailUrl`);
 * kimlikten URL üretmek, kapının vermediği bir adrese ikinci bir yol açmak olurdu. Bu
 * yüzden burada yalnız **var olan** URL'nin son yol parçası (`hq720`, `sddefault`,
 * `mqdefault`, …) değiştiririz; şema, host ve sorgu dizesi (`?sqp=…`) aynen kalır.
 *
 * ## Sessiz "hiçbir şey yapmama" bilinçli
 *
 * Tanımadığı bir biçimde (ör. `yt3.ggpht.com/…=s176` gibi ölçü parametreli CDN adresi,
 * ya da başka bir host) **girdi aynen döner**. Yanlış bir URL üretmektense hiçbir şey
 * yapmamak doğrudur: kanal avatarları ve bilinmeyen kaynaklar bozulmaz.
 */
object ThumbnailTiers {
    /**
     * Tier adları ve gerçek kare boyutları (Flow `YouTubeThumbnailTier`):
     * `mqdefault` 320×180, `hqdefault` 480×270, `sddefault` 640×360, `hq720` 1280×720.
     */
    private val KnownNames = setOf(
        "mqdefault",
        "hqdefault",
        "sddefault",
        "maxresdefault",
        "hq720",
        "default",
    )

    /** [quality] için istenen dosya adı — Flow'un tier adlarıyla birebir. */
    internal fun tierName(quality: ThumbnailQuality): String = when (quality) {
        ThumbnailQuality.LOW -> "mqdefault"
        ThumbnailQuality.MEDIUM -> "sddefault"
        ThumbnailQuality.HIGH -> "hq720"
    }

    /**
     * **Zincirin son halkası** (`hqdefault`, 480×270): hemen her videoda bulunan boyut
     * (Flow: `thumbnailNames(picked) = listOf(picked, HQ).distinct()`). Kullanıcıya gösterilen
     * bir seviye **değil** — yalnız istenen tavan 404 dönerse denenen yedek.
     */
    internal const val SAFE_NAME = "hqdefault"

    /**
     * [url]'nin thumbnail boyutunu [quality]'ye çevirir.
     *
     * - tanınan host + tanınan tier adı → aynı URL, değişmiş dosya adı (sorgu korunur),
     * - tanınmayan host/biçim → [url] aynen (kalite ayarı sessizce devre dışı),
     * - `null` → `null`.
     */
    fun urlFor(
        url: String?,
        quality: ThumbnailQuality,
    ): String? = replaceTier(url, tierName(quality))

    /**
     * Denenecek adresler, **iyiden güvenliye**: `[tier, hqdefault]`. Tanınmayan biçimde tek
     * elemanlı liste (girdi aynen) döner.
     *
     * Neden gerekli (cihazda **ölçüldü**, ticket 17 risk R2): YouTube her video için her boyutu
     * üretmiyor. 2005 tarihli bir videoda `hq720`, `maxresdefault` **ve** `sddefault` 404
     * dönerken `hqdefault`/`mqdefault` 200 dönüyor. Tek adresle yetinmek "yüksek kalite"
     * seçiliyken (varsayılan!) eski videoların thumbnail'ini **boş** bırakırdı.
     */
    fun urlCandidates(
        url: String?,
        quality: ThumbnailQuality,
    ): List<String> {
        val requested = replaceTier(url, tierName(quality)) ?: return emptyList()
        val safe = replaceTier(requested, SAFE_NAME) ?: return listOf(requested)
        return listOf(requested, safe).distinct()
    }

    /**
     * Dosya adını [name] yapar; host ve biçim tanınmıyorsa [url] aynen döner.
     *
     * Tek yer: `urlFor` ve `urlCandidates` aynı doğrulamayı iki kez yazmasın.
     */
    private fun replaceTier(
        url: String?,
        name: String,
    ): String? {
        if (url == null) return null

        // Ayrıştırma `java.net.URI` ile: elle `split` yapmak sorgu dizesindeki `//` ve `?`
        // durumlarında sessizce yanlış parçayı değiştirirdi.
        val parsed = runCatching { java.net.URI(url) }.getOrNull() ?: return url
        val host = parsed.host ?: return url
        if (!isThumbnailHost(host)) return url

        val path = parsed.rawPath ?: return url
        val slash = path.lastIndexOf('/')
        if (slash < 0 || slash == path.lastIndex) return url

        val file = path.substring(slash + 1)
        val dot = file.lastIndexOf('.')
        if (dot <= 0) return url
        val base = file.substring(0, dot)
        if (base !in KnownNames) return url

        // Sondaki uzantı (`jpg`, `webp`) korunur: `vi_webp` yolunda dosya `.webp`'dir.
        val extension = file.substring(dot)
        val start = url.indexOf(path)
        if (start < 0) return url
        val fileStart = start + slash + 1
        return url.substring(0, fileStart) + name + extension + url.substring(fileStart + file.length)
    }

    /** YouTube'un thumbnail CDN'leri. Kanal avatarları (`yt3.ggpht.com`) **değil**. */
    private fun isThumbnailHost(host: String): Boolean {
        val lower = host.lowercase()
        return lower == "i.ytimg.com" ||
            lower == "img.youtube.com" ||
            lower == "i9.ytimg.com" ||
            lower.endsWith(".ytimg.com")
    }
}
