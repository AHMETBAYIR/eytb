package dev.eytb.gate

import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * Thumbnail tavanı — saf eşleme, ağ yok.
 *
 * Testin ilk görevi bir **yoklama**: extractor'ın gerçekten verdiği URL biçimi
 * (`…/vi/<id>/hq720.jpg?sqp=…`) buradan geçiyor mu? Biçim tutmuyorsa kalite ayarı
 * sessizce hiçbir şey yapmaz (ticket 17 risk R2) ve bunu iddia değil bu test gösterir.
 */
class ThumbnailTiersTest {

    private val hq720 = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hq720.jpg?sqp=abc123&rs=AOn4CLxyz"

    @Test
    fun `kalite uc seviyeye eslenir`() {
        assertAll(
            { assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/mqdefault.jpg", ThumbnailTiers.urlFor(hq720, ThumbnailQuality.LOW)?.substringBefore("?")) },
            { assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/sddefault.jpg", ThumbnailTiers.urlFor(hq720, ThumbnailQuality.MEDIUM)?.substringBefore("?")) },
            { assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/hq720.jpg", ThumbnailTiers.urlFor(hq720, ThumbnailQuality.HIGH)?.substringBefore("?")) },
        )
    }

    @Test
    fun `sorgu dizesi korunur`() {
        // `?sqp=` imzalı bir parametre: düşerse istek 403 döner, yani sessiz boş thumbnail.
        val low = ThumbnailTiers.urlFor(hq720, ThumbnailQuality.LOW)

        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/mqdefault.jpg?sqp=abc123&rs=AOn4CLxyz", low)
        assertEquals("sqp=abc123&rs=AOn4CLxyz", low?.substringAfter("?"))
    }

    @Test
    fun `vi_webp yolunda ve kucuk namede de calisir`() {
        assertAll(
            { assertEquals("https://i.ytimg.com/vi_webp/dQw4w9WgXcQ/sddefault.webp", ThumbnailTiers.urlFor("https://i.ytimg.com/vi_webp/dQw4w9WgXcQ/hqdefault.webp", ThumbnailQuality.MEDIUM)) },
            { assertEquals("https://img.youtube.com/vi/dQw4w9WgXcQ/hq720.jpg", ThumbnailTiers.urlFor("https://img.youtube.com/vi/dQw4w9WgXcQ/default.jpg", ThumbnailQuality.HIGH)) },
            { assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/mqdefault.jpg", ThumbnailTiers.urlFor("https://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg", ThumbnailQuality.LOW)) },
        )
    }

    @Test
    fun `taninmayan host aynen doner`() {
        // Kanal avatarı ve ölçü parametreli CDN adresi: boyut adı yok, dokunulmaz.
        assertAll(
            { assertEquals(AVATAR, ThumbnailTiers.urlFor(AVATAR, ThumbnailQuality.LOW)) },
            { assertEquals(GGPHT, ThumbnailTiers.urlFor(GGPHT, ThumbnailQuality.LOW)) },
        )
    }

    @Test
    fun `taninmayan dosya adi aynen doner`() {
        // Host doğru ama yol bir thumbnail tier'ı değil: yanlış URL üretmektense hiçbir şey.
        assertAll(
            { assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/storyboard.jpg", ThumbnailTiers.urlFor("https://i.ytimg.com/vi/dQw4w9WgXcQ/storyboard.jpg", ThumbnailQuality.LOW)) },
            { assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ", ThumbnailTiers.urlFor("https://i.ytimg.com/vi/dQw4w9WgXcQ", ThumbnailQuality.LOW)) },
            { assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", ThumbnailTiers.urlFor("https://www.youtube.com/watch?v=dQw4w9WgXcQ", ThumbnailQuality.LOW)) },
        )
    }

    @Test
    fun `bos ya da bozuk adres cokme uretmez`() {
        assertAll(
            { assertNull(ThumbnailTiers.urlFor(null, ThumbnailQuality.HIGH)) },
            { assertEquals("bozuk adres", ThumbnailTiers.urlFor("bozuk adres", ThumbnailQuality.LOW)) },
        )
    }

    @Test
    fun `depodaki bozuk deger yuksek kaliteye duser`() {
        // Bozuk bir tercih görüntü kalitesini sessizce düşürmemeli: bugünkü davranış korunur.
        assertAll(
            { assertEquals(ThumbnailQuality.HIGH, ThumbnailQuality.fromName(null)) },
            { assertEquals(ThumbnailQuality.HIGH, ThumbnailQuality.fromName("ULTRA")) },
            { assertEquals(ThumbnailQuality.LOW, ThumbnailQuality.fromName("LOW")) },
        )
    }

    @Test
    fun `yuksek kalite dusunce yedek adres hqdefault`() {
        // Cihazda ölçüldü: 2005 tarihli videoda `hq720`/`sddefault` 404, `hqdefault` 200.
        // Zincir bir sonraki adresi veriyor; yoksa thumbnail boş kalırdı.
        assertAll(
            {
                assertEquals(
                    listOf(
                        "https://i.ytimg.com/vi/dQw4w9WgXcQ/hq720.jpg",
                        "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
                    ),
                    ThumbnailTiers.urlCandidates(hq720.substringBefore("?"), ThumbnailQuality.HIGH),
                )
            },
            {
                // Düşük kalite de aynı zinciri kullanıyor: önce istenen, sonra yedek.
                assertEquals(
                    listOf(
                        "https://i.ytimg.com/vi/dQw4w9WgXcQ/mqdefault.jpg",
                        "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
                    ),
                    ThumbnailTiers.urlCandidates(hq720.substringBefore("?"), ThumbnailQuality.LOW),
                )
            },
            {
                // Tanınmayan host: tek eleman, girdi aynen.
                assertEquals(listOf(AVATAR), ThumbnailTiers.urlCandidates(AVATAR, ThumbnailQuality.HIGH))
            },
        )
    }

    private companion object {
        const val AVATAR = "https://yt3.ggpht.com/ytc/APkrFKZSkL=s176-c-k-c0x00ffffff-no-rj"
        const val GGPHT = "https://yt3.googleusercontent.com/abc=s176"
    }
}
