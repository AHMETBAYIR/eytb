package dev.eytb

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.components.feedGridLayoutFor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * **Sütun kuralı** (ticket 34) — emülatörsüz doğrulanan kısım.
 *
 * Kuralın tamamı saf bir fonksiyon (`feedGridLayoutFor`, Flow'un `FeedGridLayout.kt`'inden):
 * ölçülen genişlik giriyor, hücre sayısı çıkıyor. Ekran görüntüsü yalnız **tek** cihazın tek
 * genişliğini kanıtlar; buradaki testler kuralın kendisini kilitliyor — özellikle yatayda
 * **en az iki** sütun ve dikeyde tek sütun iddiasını, ve iki sütunlu bandın (600–840 dp)
 * gerçekten var olduğunu.
 *
 * Sayılar Flow'un: 272 dp hücre alt sınırı, 600/840 dp pencere eşikleri, en fazla 3 otomatik
 * sütun.
 */
class FeedGridLayoutTest {

    /** Dikey telefon: 411 dp — bugünkü tek sütunlu liste, satır aralığı yok, normal kart. */
    @Test
    fun `dar ekran tek sutun liste`() {
        val layout = feedGridLayoutFor(411.dp)

        assertEquals(1, layout.columns)
        assertTrue(layout.isCompact)
        assertTrue(layout.cells is GridCells.Fixed)
        assertEquals(411.dp, layout.cardWidth)
        assertEquals(0.dp, layout.rowSpacing)
        assertFalse(layout.dense)
    }

    /** Orta pencere (katlanabilir açık, çoklu pencere, küçük tablet): **iki** sütun. */
    @Test
    fun `orta pencere iki sutun`() {
        val wide = feedGridLayoutFor(700.dp)

        assertEquals(2, wide.columns)
        assertFalse(wide.isCompact)
        // 16 dp marj - 12 dp kart iç boşluğu = 4 dp ızgara boşluğu; hücre = (700-8)/2.
        assertEquals(4.dp, wide.contentPadding)
        assertEquals(346.dp, wide.cardWidth)
        assertTrue(wide.rowSpacing > 0.dp)
        assertFalse(wide.dense)
    }

    /** Bu cihazın yatayı: 885 dp → üç sütun (kabul: yatayda en az iki). */
    @Test
    fun `genis pencere uc sutun`() {
        val layout = feedGridLayoutFor(885.dp)

        assertEquals(3, layout.columns)
        // 24 dp marj - 12 dp kart iç boşluğu = 12 dp; thumbnail yine 24 dp marja oturuyor.
        assertEquals(12.dp, layout.contentPadding)
        assertEquals(287.dp, layout.cardWidth)
        assertFalse(layout.dense)
    }

    /** Otomatik sütun **3'te tavanlanır**; hücre 460 dp'yi geçecekse tavan aşılır. */
    @Test
    fun `sutun tavani ucuncu sutunda durur`() {
        assertEquals(3, feedGridLayoutFor(1000.dp).columns)
        assertEquals(3, feedGridLayoutFor(1400.dp).columns)
        assertEquals(4, feedGridLayoutFor(1700.dp).columns)
    }

    /**
     * `GRID` tercihi sütun sayısını **sabitler** (ticket 17'nin davranışı): dar ekranda iki
     * sütun, hücre otomatik alt sınırın altında kaldığı için **yoğun** kart.
     */
    @Test
    fun `ızgara tercihi dar ekranda iki yogun sutun`() {
        val layout = feedGridLayoutFor(411.dp, columnPreference = FeedLayout.GRID)

        assertEquals(2, layout.columns)
        assertEquals(205.5.dp, layout.cardWidth)
        assertTrue(layout.dense)
        assertEquals(4.dp, layout.cardInset)
    }

    /** Aynı tercih geniş pencerede de iki sütun verir; hücre büyük olduğu için yoğun değil. */
    @Test
    fun `ızgara tercihi genis ekranda iki normal sutun`() {
        val layout = feedGridLayoutFor(885.dp, columnPreference = FeedLayout.GRID)

        assertEquals(2, layout.columns)
        assertFalse(layout.dense)
        assertEquals(12.dp, layout.cardInset)
    }

    /** Sıfır/ölçüsüz genişlik çökmez: tek sütun, sütun sayısı en az 1. */
    @Test
    fun `sifir genislik cokmez`() {
        assertEquals(1, feedGridLayoutFor(0.dp).columns)
        assertEquals(1, feedGridLayoutFor(100.dp).columns)
    }

    /**
     * **Regresyon (ticket 54)**: 600 dp'de ray **açık** ve ızgara **iki** sütun. Hata tam
     * buradaydı — gezinme pencereye (600), ızgara içeriğe (600 − 80 = 520) bakıyordu, yani ray
     * açılınca ızgara eşiğin altına düşüp tek sütuna ve marj 0'a iniyordu. Şimdi ikisi de
     * pencere genişliğini ölçüyor; rayın 80 dp'si yalnız hücreyi daraltıyor.
     */
    @Test
    fun `ray acik 600 dp iki sutun ve 16 dp marj`() {
        val layout = feedGridLayoutFor(600.dp, railWidth = 80.dp)

        assertTrue(usesNavigationRail(600.dp))
        assertEquals(2, layout.columns)
        assertFalse(layout.isCompact)
        // Izgara 4 dp boşluk + kartın 12 dp iç boşluğu = 16 dp marj (marj sıfıra düşmüyor).
        assertEquals(16.dp, layout.contentPadding + layout.cardInset)
        // `Fixed`: `Adaptive` dar içerikte (520 dp) sütunu yeniden türetip 1'e indirirdi.
        assertTrue(layout.cells is GridCells.Fixed)
        assertFalse(layout.dense)
    }

    /** Eşiğin **hemen** altı hâlâ tek sütun — sınır 600'de, 599'da değil. */
    @Test
    fun `alt sinirin hemen altinda tek sutun`() {
        assertEquals(1, feedGridLayoutFor(590.dp).columns)
        assertFalse(usesNavigationRail(590.dp))
        // Ray maliyeti verilse bile sütun artmıyor: sayı pencere genişliğinden.
        assertEquals(1, feedGridLayoutFor(590.dp, railWidth = 80.dp).columns)
    }

    /** Üç sütun (tavan) 932 dp'de geliyor — ray 80 dp ödedikten sonra da üç sütun çiziliyor. */
    @Test
    fun `uc sutun tavani 932 dp`() {
        assertEquals(3, feedGridLayoutFor(932.dp, railWidth = 80.dp).columns)
        assertTrue(feedGridLayoutFor(932.dp, railWidth = 80.dp).cells is GridCells.Fixed)
    }

    /**
     * **Tek karar**: rayın açık olması sütun sayısını değiştirmez — iki eşik artık aynı ölçüyü
     * (pencere genişliği) okuyor. Değişirse bu test kırılır ve 600–680 dp bandı geri gelir.
     */
    @Test
    fun `ray maliyeti sutun sayisini degistirmez`() {
        for (width in listOf(600.dp, 700.dp, 840.dp, 932.dp, 1280.dp)) {
            assertEquals(
                feedGridLayoutFor(width).columns,
                feedGridLayoutFor(width, railWidth = 80.dp).columns,
                "ray açıkken sütun sayısı $width dp'de değişmemeli",
            )
        }
    }
}
