package dev.eytb

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * **Çift panel ve okuma ölçüsü** (ticket 58) — emülatörsüz doğrulanan kısım.
 *
 * Eşikler `EytbPaneScaffold.kt`'de, tek yerde: karar saf fonksiyonlar (`channelsTwoPane`,
 * `listsTwoPane`, `readingMeasureMax`), ekran görüntüsü yalnız **tek** cihazın tek genişliğini
 * kanıtlar. Sayılar `docs/research/adaptive-tv.md` §2.3 tablosundan: Kanallar ~900 dp (detay
 * bir *ızgara*, iki sütun ancak 240 dp panel + 2 × 272 dp hücre ile çıkıyor), Listeler 840 dp
 * (detay satır listesi), okuma ölçüsü 720 dp.
 */
class TwoPaneLayoutTest {

    /** 900 dp @450 dpi = 2531 px → 899.91 dp: eşiğin **altında**, tek panel kalmalı. */
    @Test
    fun `900 dp uzerinde kanallar cift panel`() {
        assertTrue(channelsTwoPane(900.dp))

        // Sınırın iki yanı: 899.9 dp (cihazdaki 2531 px) tek panel, 910 dp (2560 px) çift panel.
        assertFalse(channelsTwoPane(899.9.dp))
        assertTrue(channelsTwoPane(910.dp))

        // Listeler eşiği Kanallar'ı açmıyor: 840–899 arası Listeler çift, Kanallar tek.
        assertTrue(listsTwoPane(840.dp))
        assertFalse(channelsTwoPane(840.dp))
    }

    @Test
    fun `840 dp uzerinde listeler cift panel`() {
        assertTrue(listsTwoPane(840.dp))
        assertTrue(listsTwoPane(1200.dp))
        assertFalse(listsTwoPane(839.9.dp))

        // Sol panel sabit genişlikte ve okuma ölçüsünün altında: kanal 240 dp, liste 320 dp.
        assertEquals(240f, ChannelListPaneWidth.value)
        assertEquals(320f, PlaylistListPaneWidth.value)
        assertTrue(ChannelListPaneWidth < ReadingMeasureMax)
    }

    @Test
    fun `genis ekranda icerik 720 dp'yi gecmez`() {
        // Eşiğin üstünde sınır **hep** 720 dp: içerik = min(genişlik, 720).
        var width = 841
        while (width <= 1600) {
            val max = readingMeasureMax(width.dp)
            assertEquals(ReadingMeasureMax, max, "sınır yok: $width dp")
            val content = minOf(width.dp, max!!)
            assertTrue(content <= ReadingMeasureMax, "içerik 720 dp'yi geçti: $width dp")
            width += 7
        }

        // Eşik **dahil** altında sınır yok: 840 dp'de içerik kendi genişliği kadardır.
        assertNull(readingMeasureMax(840.dp))
        // Önizleme/ölçülemeyen genişlik: NaN ile `widthIn` verilmez.
        assertNull(readingMeasureMax(androidx.compose.ui.unit.Dp.Unspecified))
    }

    @Test
    fun `dar ekranda tek panel`() {
        // Telefon ve küçük tablet: 411/600/700/800/839 dp → ne kanal ne liste çift panel,
        // okuma ölçüsü de devrede değil. Telefon düzeni (aynı composable'lar, aynı
        // anahtarlar) bu yüzden değişmiyor.
        for (width in listOf(411.dp, 600.dp, 700.dp, 800.dp, 839.dp)) {
            assertFalse(channelsTwoPane(width), "kanallar: $width")
            assertFalse(listsTwoPane(width), "listeler: $width")
            assertNull(readingMeasureMax(width), "ölçü: $width")
        }

        // 840–899 bandı: **Listeler** çift, **Kanallar** tek. Bu bant eşiklerin ayrı olduğunun
        // kanıtı (detay ızgara mı, satır mı — §2.3).
        for (width in listOf(840.dp, 870.dp, 899.dp)) {
            assertFalse(channelsTwoPane(width), "kanallar: $width")
            assertTrue(listsTwoPane(width), "listeler: $width")
        }
    }

    /**
     * **Durum düzeyinde kanıt** (kompozisyon testi değil): sol panelin kaydırma çıpasının
     * anahtarı yalnız sekme — **seçim** anahtara girmiyor. Girseydi sağ panel her açılışında
     * yeni bir çıpa doğar, geri dönüşte liste başa sarardı. Çıpanın kendisi `ChildFlow`'da
     * `rememberLazyListState()` ile bir kez kuruluyor ve iki panel durumuna da aynı örnek
     * veriliyor.
     */
    @Test
    fun `cift panelde geri liste konumunu korur`() {
        val key = paneScrollKey(EytbTab.Channels)
        assertEquals(key, paneScrollKey(EytbTab.Channels))
        assertEquals("pane:Channels", key)
        assertFalse(key.contains("channelId"), "seçim kaydırma anahtarına girmemeli")

        // Geri, listeden **çıkmıyor**: sağ panel kapanıp sekme köküne dönülüyor.
        val detail = Screen.ChannelVideos(channelId = "UC123", channelName = "Kanal")
        assertEquals(Screen.Tab(EytbTab.Channels), backTarget(detail))
    }
}
