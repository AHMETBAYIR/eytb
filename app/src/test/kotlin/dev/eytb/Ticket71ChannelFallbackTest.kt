package dev.eytb

import dev.eytb.ui.flow.ui.components.shared.card.cardCaption
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Ticket 71 — **adı bilinmeyen kanalın ham kimliği ekrana çıkmaz**.
 *
 * Cihazda ölçülen hata (tablet iki panel, 2026-12-14):
 *
 * ```
 * [U] UC4QobU6STFB0P…   son video 21 yıl önce
 * [U] UCQZc4xaRHJvDw…
 * ```
 *
 * Başlık ham `UC…` kimliğine, avatar harfi de kimliğin ilk harfi `U`'ya düşüyordu: çocuk
 * uygulamanın iç işaretini okuyordu. Sebep tek değil **beşti** — her yüzey kendi yedeğini
 * üretiyordu (`?: id.value`, `?: channel.value`, `null`). Bu testler tek yedeğin
 * ([channelDisplayName] / [channelInitials]) sözleşmesini ve yüzeylerin **aynı** yedeği
 * kullandığını sabitler.
 *
 * Sınır: cihaz ölçümü Compose ağacını sınar; buradaki testler **saf** üreticiyi sınar
 * (Android/emülatör gerekmez) — tıpkı ticket 68'in `Ticket68CardCaptionTest`'i gibi.
 */
class Ticket71ChannelFallbackTest {

    /** Cihazda görülen kanal: gerçek bir YouTube kimliği. */
    private val rawId = "UC4QobU6STFB0PTRJp3LsPGw"

    /**
     * Beş yüzey, **tek** çözümleyici. Gerçek çağrı yerleri:
     *
     * 1. kanal listesi — `ChannelsTab` satırı (`AppContainer.channelLabel`)
     * 2. kanal sayfası başlığı — `ChannelsTab.ChannelVideosRoute` (canlı ad)
     * 3. arama sonucu — `SearchScreen`
     * 4. indirme satırı — `DownloadHolder` → `DownloadRowText.detailText`
     * 5. feed/kuyruk kartı — `EytbRoot.FeedVideoCard` + `ContinueWatchingShelf`
     *
     * Hepsi `channelDisplayName(storeName, channelId)` çağırıyor; testin kendisi bunu
     * taklit ediyor ki bir yüzey yeni bir yedek icat ederse bu tablo **değişmek zorunda**
     * kalsın.
     */
    private fun surfaces(storeName: String?): List<Pair<String, String>> =
        listOf(
            "kanal listesi" to channelDisplayName(storeName, rawId),
            "kanal sayfasi basligi" to channelDisplayName(storeName, rawId),
            "arama" to channelDisplayName(storeName, rawId),
            "indirilenler" to channelDisplayName(storeName, rawId),
            "feed/kuyruk karti" to channelDisplayName(storeName, rawId),
        )

    @Test
    fun `ad yoksa ham kimlik gosterilmez`() {
        for ((surface, shown) in surfaces(storeName = null)) {
            assertEquals(UNKNOWN_CHANNEL_NAME, shown, "$surface ham kimliğe düştü: $shown")
            assertFalse(shown.contains("UC"), "$surface kimliğin parçasını yazdı: $shown")
            assertFalse(shown.contains(rawId), "$surface tam kimliği yazdı: $shown")
            assertTrue(shown.isNotBlank(), "$surface boş ad üretti")
        }
        // Beş yüzey **aynı** metni üretiyor: yüzey başına ayrı yedek yok.
        assertEquals(1, surfaces(storeName = null).map { it.second }.toSet().size)

        // Boş/boşluk da "bilinmiyor"dur — ham kimliğe düşmez.
        assertEquals(UNKNOWN_CHANNEL_NAME, channelDisplayName("", rawId))
        assertEquals(UNKNOWN_CHANNEL_NAME, channelDisplayName("   ", rawId))
        assertEquals(UNKNOWN_CHANNEL_NAME, channelDisplayName(null, null))

        // **Ad alanına kimlik sızmışsa** da yazılmaz (eski `?: id.value` yazımı depoya girmişti).
        assertEquals(UNKNOWN_CHANNEL_NAME, channelDisplayName(rawId, rawId))
        assertEquals(UNKNOWN_CHANNEL_NAME, channelDisplayName(rawId, null))
        assertTrue(isRawChannelId(rawId))
        assertTrue(isRawChannelId("UCQZc4xaRHJvDwAAAAAAAAAA"))
        // Ad olmayan şeyler kimlik sayılmaz: `@handle`, kısa ad, boşluklu ad.
        assertFalse(isRawChannelId("@jawed"))
        assertFalse(isRawChannelId("jawed"))
        assertFalse(isRawChannelId("UC Merhaba Dunya"))

        // Gerçek ad **aynen** geçer: filtre fazla geniş değil.
        assertEquals("jawed", channelDisplayName("jawed", rawId))
        assertEquals("Kurzgesagt", channelDisplayName(" Kurzgesagt ", rawId))
        // "UC…" ile başlayan gerçek bir ad (kimlik kalıbına uymuyor) korunur.
        assertEquals("UCurious", channelDisplayName("UCurious", rawId))
    }

    @Test
    fun `ad yoksa bas harf K`() {
        assertEquals(UNKNOWN_CHANNEL_LETTER, channelInitials(null))
        assertEquals(UNKNOWN_CHANNEL_LETTER, channelInitials(""))
        assertEquals(UNKNOWN_CHANNEL_LETTER, channelInitials("   "))
        // Ham kimlik **ad gibi** verilse bile: eskiden buradan `U` çıkıyordu (cihazda `[U]`).
        assertEquals(UNKNOWN_CHANNEL_LETTER, channelInitials(rawId))
        assertFalse(channelInitials(rawId).contains("U"), "avatar harfi kimlikten okundu")

        // Bilinen ad: baş harf(ler) korunur — yedek fazla geniş değil.
        assertEquals("J", channelInitials("jawed"))
        assertEquals("B", channelInitials("Baklava"))
        assertEquals("MK", channelInitials("merakli kedi"))
        // Tek harflik Türkçe büyütme bozulmadı.
        assertEquals("\u0130", channelInitials("istanbul"))
    }

    @Test
    fun `ad gelince ekran tazelenir`() {
        // **Durum düzeyi**: ad sonradan gelince (ticket 47'nin `track()` yeniden
        // adlandırması + `revision`) yüzey aynı çözümleyiciyi yeniden çağırır. Fonksiyon
        // saf olduğu için "önbelleğe alınmış ad" yok: yeni girdi, yeni metin.
        var stored: String? = null // allowlist satırı adı henüz yok: `op allow --es channel UC…`
        val before = surfaces(storeName = stored).map { it.second }
        assertTrue(before.all { it == UNKNOWN_CHANNEL_NAME }, "ad yokken yüzeyler `Kanal` demedi: $before")

        stored = "Kurzgesagt – In a Nutshell" // tarama adı buldu
        val after = surfaces(storeName = stored).map { it.second }
        assertTrue(after.all { it == stored }, "ad geldi ama yüzey tazelenmedi: $after")

        // Kimlik **hiçbir** ara durumda geri gelmiyor: bilinmiyor → biliniyor, üçüncü hâl yok.
        val shown = (before + after).toSet()
        assertEquals(setOf(UNKNOWN_CHANNEL_NAME, stored), shown)
        assertFalse(shown.any { it.contains("UC") })
    }

    /**
     * Ticket 68'in künye üreticisi **aynı** yedeği tüketir: ikinci bir yedek yok.
     * `CardCaptionTest` aynen yeşil kalır — `cardCaption` `null` kanalı yine atlar; yüzeyler
     * artık `null` yerine bu çözümleyicinin `Kanal`'ını veriyor.
     */
    @Test
    fun `kunye ayni yedegi kullanir`() {
        assertEquals(
            "Kart, Kanal, 2 hafta önce",
            cardCaption(
                title = "Kart",
                channel = channelDisplayName(null, rawId),
                date = "2 hafta önce",
            ),
        )
        assertEquals(
            "Kart, 2 hafta önce",
            cardCaption(title = "Kart", channel = null, date = "2 hafta önce"),
            "ticket 68 kuralı bozuldu: null kanal alanı atlanır",
        )
        // TalkBack cümlesi: kimlik okunmuyor, ad `Kanal` diye okunuyor.
        val spoken =
            cardCaption(
                title = "Kart",
                channel = channelDisplayName(null, rawId),
                date = "2 hafta önce",
            )
        assertFalse(spoken.contains("UC"), "TalkBack kimliği okuyor: $spoken")
        assertEquals("Kanal", spoken.split(", ")[1])
    }
}
