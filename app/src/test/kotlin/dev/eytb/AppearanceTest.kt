package dev.eytb

import dev.eytb.gate.ThumbnailQuality
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * **Görünüm tercihleri** (ticket 17) — emülatörsüz doğrulanan kısım.
 *
 * Ekranın kendisi seam değil (spec §"Test kararları"), ama iki iddia saf fonksiyon:
 *
 * 1. **Bozuk değer varsayılana düşer, çökmez.** Depodan gelen metin bir gün tanınmazsa
 *    (yeni sürüm, elle kurcalama, yarım yazma) uygulama açılmaya devam etmeli.
 * 2. **`SYSTEM` gerçekten sistemi izler**, `LIGHT`/`DARK` onu ezmez. Tema çözümlemesinin
 *    tek kuralı bu; yanlış olursa karanlık mod "bazen çalışan" bir anahtar olur.
 *
 * Varsayılanlar ayrıca burada kilitli: `SYSTEM`, `LIST`, `HIGH`, veri tasarrufu kapalı —
 * ticket 17'nin istediği varsayılanlar ve "mevcut kurulumda görünüm değişmez" kuralı.
 */
class AppearanceTest {

    @Test
    fun `bozuk tema degeri sisteme duser`() {
        assertEquals(AppTheme.SYSTEM, AppTheme.fromName(null))
        assertEquals(AppTheme.SYSTEM, AppTheme.fromName("AMOLED"))
        assertEquals(AppTheme.DARK, AppTheme.fromName("DARK"))
        assertEquals(AppTheme.LIGHT, AppTheme.fromName("LIGHT"))
    }

    @Test
    fun `bozuk duzen degeri listeye duser`() {
        assertEquals(FeedLayout.LIST, FeedLayout.fromName(null))
        assertEquals(FeedLayout.LIST, FeedLayout.fromName("GRID_3"))
        assertEquals(FeedLayout.GRID, FeedLayout.fromName("GRID"))
    }

    @Test
    fun `bozuk thumbnail degeri yuksege duser`() {
        // Bugünkü davranış korunur: bozuk tercih görüntüyü sessizce küçültmez.
        assertEquals(ThumbnailQuality.HIGH, ThumbnailQuality.fromName(null))
        assertEquals(ThumbnailQuality.HIGH, ThumbnailQuality.fromName("OFF"))
        assertEquals(ThumbnailQuality.MEDIUM, ThumbnailQuality.fromName("MEDIUM"))
    }

    @Test
    fun `sistem modu cihazin karanligini izler`() {
        assertTrue(AppTheme.SYSTEM.isDark(systemInDark = true))
        assertFalse(AppTheme.SYSTEM.isDark(systemInDark = false))
    }

    @Test
    fun `acik ve koyu secimi sistemi ezer`() {
        assertFalse(AppTheme.LIGHT.isDark(systemInDark = true))
        assertTrue(AppTheme.DARK.isDark(systemInDark = false))
    }

    @Test
    fun `veri tasarrufu tavani bugunku tavanin altinda`() {
        // D12: 480p. Bugünkü genel tavan 720 (`:data-extractor/TrackSelector.MAX_VIDEO_HEIGHT`).
        assertEquals(480, DataSaverMaxHeight)
        assertEquals(720, DefaultMaxHeight)
        assertTrue(DataSaverMaxHeight < DefaultMaxHeight)
    }
}
