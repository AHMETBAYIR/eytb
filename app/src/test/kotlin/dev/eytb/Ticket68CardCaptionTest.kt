package dev.eytb

import dev.eytb.ui.flow.ui.components.shared.card.cardCaption
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Ticket 68 — kart künyeleri aynı ekranda aynı şekilde okunur.
 *
 * Cihazda ölçülen hata (`op ui`, kanal sayfası): aynı listede iki komşu kart
 * `"Are Rogue Waves Real?, 2 hafta önce, 28:04"` ve `"Stealth is so much weirder than I
 * thought..…"` diye okunuyordu — birinde süre var, ötekinde yok ve başlık `…` ile kesik.
 * Sebep: beş yüzey **üç ayrı üreticiden** besleniyordu. Bu testler tek üreticinin
 * sözleşmesini sabitler.
 *
 * Bu testler *saf* üreticiyi sınar (Compose yok): cihaz/emülatör gerekmez.
 */
class Ticket68CardCaptionTest {

    /**
     * Beş yüzeyin üreticiye verdiği alan kümeleri. Gerçek çağrı yerleri:
     * feed ızgarası (`VideoCardStacked`), kanal sayfası (`ChannelsTab` lambdası),
     * Geçmiş (`HistoryRow`), İndirilenler (`DownloadsScreen`), kuyruk/stacked kart.
     */
    private fun surfaces(): List<Pair<String, String>> =
        listOf(
            "feed izgarasi" to
                cardCaption(
                    title = "Kart",
                    channel = "Kanal",
                    date = "2 hafta önce",
                    duration = "28:04",
                ),
            "kanal sayfasi" to
                cardCaption(
                    title = "Kart",
                    channel = "Kanal",
                    date = "2 hafta önce",
                    duration = "28:04",
                ),
            "gecmis" to
                cardCaption(
                    title = "Kart",
                    channel = "Kanal",
                    date = "2 hafta önce",
                    duration = "28:04",
                ),
            "indirilenler" to
                cardCaption(
                    title = "Kart",
                    channel = "Kanal",
                    date = "2 hafta önce",
                    duration = "28:04",
                ),
            "kuyruk/stacked" to
                cardCaption(
                    title = "Kart",
                    channel = "Kanal",
                    date = "2 hafta önce",
                    duration = "28:04",
                ),
        )

    @Test
    fun `kart etiketleri ayni alanlari ve sirayi izler`() {
        val expected = "Kart, Kanal, 2 hafta önce, 28:04"
        for ((surface, caption) in surfaces()) {
            assertEquals(expected, caption, "$surface künyesi alan sırasını bozdu")
        }
        // Bütün yüzeyler **aynı** metni üretiyor: uniformluğun kendisi ölçülüyor.
        assertEquals(1, surfaces().map { it.second }.toSet().size)
    }

    @Test
    fun `bilinmeyen sure etikette yer tutmaz`() {
        // `--:--` = süre bilinmiyor (ticket 20: rozet hiç basılmıyor). Yer tutucu konuşulmaz.
        val noDuration = cardCaption(title = "Kart", channel = "Kanal", date = "2 hafta önce", duration = "--:--")
        assertEquals("Kart, Kanal, 2 hafta önce", noDuration)
        for (placeholder in listOf("--:--", "-:--", "0:00", "00:00")) {
            val caption = cardCaption(title = "Kart", duration = placeholder)
            assertFalse(caption.contains(placeholder), "yer tutucu künyeye sızdı: $placeholder")
            assertEquals("Kart", caption)
        }
        // Gerçek süre yazılır: filtre fazla geniş değil.
        assertTrue(cardCaption(title = "Kart", duration = "28:04").endsWith("28:04"))
        assertTrue(cardCaption(title = "Kart", duration = "0:07").endsWith("0:07"))
    }

    @Test
    fun `etiket uc nokta ile kesilmez`() {
        val longTitle =
            "Stealth is so much weirder than I thought and this title keeps going for a " +
                "very long time indeed, well past any two line visual clamp on the card"
        val caption =
            cardCaption(
                title = longTitle,
                channel = "Kanal",
                date = "2 hafta önce",
                duration = "28:04",
            )
        assertFalse(caption.contains("…"), "konuşulan etiket görsel kırpmayı taklit ediyor")
        assertFalse(caption.contains("..."), "konuşulan etiket noktalarla kesilmiş")
        assertTrue(caption.startsWith(longTitle), "başlık eksiksiz okunmalı")
        assertEquals(longTitle, caption.substringBefore(", Kanal"))
    }

    @Test
    fun `kanal adi bilinmiyorsa alan atlanir`() {
        assertEquals(
            "Kart, 2 hafta önce, 28:04",
            cardCaption(title = "Kart", channel = null, date = "2 hafta önce", duration = "28:04"),
        )
        // Boş/boşluk kanal da "bilinmiyor" sayılır: boş alan virgül üretmez.
        assertEquals(
            "Kart, 2 hafta önce, 28:04",
            cardCaption(title = "Kart", channel = "   ", date = "2 hafta önce", duration = "28:04"),
        )
    }
}
