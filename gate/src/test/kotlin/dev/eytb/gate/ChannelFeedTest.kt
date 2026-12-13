package dev.eytb.gate

import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * RSS tazelik yolu — ayrıştırma testleri.
 *
 * Girdiler **kaydedilmiş gerçek yanıtlar** (`src/test/resources/feeds/`): cihazda
 * 2026-12-13'te `feeds/videos.xml` adresinden alınmış ve dosyaya olduğu gibi
 * yazılmış hâlleri. `kurzgesagt-2-entries.xml` başlık ve ilk **iki** öğe dışında
 * değiştirilmedi (dosya boyutu için kırpıldı); ayrıştırıcı 15 öğe ile 2 öğe arasındaki
 * farkı görmez.
 *
 * Bu testler ağsızdır: `:gate` hâlâ Android'siz ve ağsız.
 */
class ChannelFeedTest {

    private fun resource(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/feeds/$name")) { "kaynak yok: $name" }
            .use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun `tek videolu kanal oldugu gibi ayrisir`() {
        val feed = checkNotNull(ChannelFeedParser.parse(resource("jawed.xml")))

        assertAll(
            { assertEquals("UC4QobU6STFB0P71PMvOGN5A", feed.channelId) },
            { assertEquals("jawed", feed.title) },
            { assertEquals(1, feed.videos.size) },
            { assertEquals("jNQXAC9IVRw", feed.videos[0].videoId) },
            { assertEquals("Me at the zoo", feed.videos[0].title) },
            // Akış `+00:00` ofsetiyle yazıyor: `Instant.parse` bunu kabul etmez, kayıp olmasın.
            { assertEquals(Instant.parse("2005-04-24T03:31:52Z"), feed.videos[0].publishedAt) },
            { assertEquals("jNQXAC9IVRw", feed.newest?.videoId) },
        )
    }

    @Test
    fun `cok videolu akis sirasini korur ve media basligi golge yapmaz`() {
        val feed = checkNotNull(ChannelFeedParser.parse(resource("kurzgesagt-2-entries.xml")))

        assertAll(
            { assertEquals("UCsXVk37bltHxD1rDPwtNM8Q", feed.channelId) },
            { assertEquals(2, feed.videos.size) },
            { assertEquals("_ak28Nr7JAU", feed.videos[0].videoId) },
            { assertEquals("Could You Have Two Hearts?", feed.videos[0].title) },
            { assertEquals("Lz9FwIaCNIE", feed.videos[1].videoId) },
            { assertEquals(Instant.parse("2026-12-05T15:00:14Z"), feed.videos[1].publishedAt) },
        )

        // `media:group` içinde ikinci bir `<media:title>` var. Onu okuyan bir ayrıştırıcı
        // burada yine aynı başlığı görürdü; asıl risk açıklamanın başlık sanılması.
        assertTrue(feed.videos.none { it.title.contains("Microplastics") }) {
            "açıklama başlık olarak okunmuş: ${feed.videos.map { it.title }}"
        }
    }

    @Test
    fun `bozuk ya da bos giris istisna firlatmaz`() {
        assertAll(
            { assertNull(ChannelFeedParser.parse("")) },
            { assertNull(ChannelFeedParser.parse("<entry>yarım")) },
            { assertNull(ChannelFeedParser.parse("<feed><title>boş</title></feed>")) },
        )
    }

    @Test
    fun `taninmayan kimlik atlanir ve varliklar cozulur`() {
        val xml = """
            <feed xmlns:yt="http://www.youtube.com/xml/schemas/2015">
             <yt:channelId>4QobU6STFB0P71PMvOGN5A</yt:channelId>
             <title>jawed</title>
             <entry>
              <yt:videoId>cok-kisa</yt:videoId>
              <title>atılmalı</title>
             </entry>
             <entry>
              <yt:videoId>aaaaaaaaaaa</yt:videoId>
              <title>Taş &amp; Kaya &#39;tek&#39; &lt;tırnak&gt;</title>
              <published>bozuk-tarih</published>
             </entry>
            </feed>
        """.trimIndent()

        val feed = checkNotNull(ChannelFeedParser.parse(xml))
        assertAll(
            { assertEquals("UC4QobU6STFB0P71PMvOGN5A", feed.channelId) },
            { assertEquals(1, feed.videos.size) },
            { assertEquals("aaaaaaaaaaa", feed.videos[0].videoId) },
            { assertEquals("Taş & Kaya 'tek' <tırnak>", feed.videos[0].title) },
            // Tarih ayrıştırılamadı: `null` kalır, uydurulmaz.
            { assertNull(feed.videos[0].publishedAt) },
        )
    }

    @Test
    fun `kanal kimligi gercekten UC ile baslar`() {
        val feed = checkNotNull(ChannelFeedParser.parse(resource("jawed.xml")))
        assertTrue(feed.channelId.orEmpty().startsWith("UC")) { "kanal kimliği UC… değil: ${feed.channelId}" }
    }
}
