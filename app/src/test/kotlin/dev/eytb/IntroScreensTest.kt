package dev.eytb

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Tanıtım ekranları** (ticket 52) — çizim yok, kurallar sınanıyor.
 *
 * Test edilen şey arayüzün **çağırdığı fonksiyonlar**: `introSeenOnce` (üç çıkışın tek bayrak
 * yazımı), `introFlowRestoredAt` + `introScreenAt` (döndürme), `introTopBarSpec` (`Atla`'nın
 * yeri/hedefi) ve `AfterSetupScreen` (kurulum sonrası durak). `IntroFlow` ticket 51'de ayrıca
 * test ediliyor (`IntroFlowTest`); burada onun **kullanımı** kilitleniyor.
 */
class IntroScreensTest {

    // ------------------------------------------------------------------ Atla

    @Test
    fun `atla tek dokunusta pin ekranina gider`() {
        val flow = IntroFlow()
        var writes = 0

        // Tek dokunuş: iki ekran birden geçilir (`advance()` iki çağrı isterdi).
        flow.skip()
        assertTrue(introSeenOnce(flow) { writes++ }, "Atla çıkış hakkını verir")

        assertEquals(1, writes, "bayrak tek yazım")
        assertTrue(flow.isOver, "tanıtım bitti")
        // Bitti + bayrak yazıldı => EytbRoot artık PIN kurulumunu çiziyor, feed'i değil.
        assertFalse(showsIntro(PinState.NeedsSetup, introSeen = true), "tanıtım kapanır")

        // İkinci dokunuş (çift tıklama) bayrağı **ikinci kez** yazmaz.
        assertFalse(introSeenOnce(flow) { writes++ })
        assertEquals(1, writes, "çift dokunuş diske ikinci yazım yapmaz")
    }

    @Test
    fun `atla her iki ekranda gorunur`() {
        val welcome = introTopBarSpec(IntroScreen.Welcome)
        val howItWorks = introTopBarSpec(IntroScreen.HowItWorks)

        // Aynı yer: aynı spec => aynı başlık, aynı sağ slot, aynı etiket, aynı yükseklik.
        assertEquals(welcome, howItWorks, "Atla iki ekranda aynı yerde")
        assertEquals("Atla", welcome.skipLabel)
        assertEquals(48, welcome.skipMinHeightDp, "48 dp dokunma hedefi")
        assertTrue(welcome.skipEnabled, "hiçbir ekranda devre dışı değil")
        assertTrue(howItWorks.skipEnabled, "hiçbir ekranda devre dışı değil")
        // Gizlenme yolu yok: her iki ekran da bir `Atla` etiketi taşıyor.
        assertTrue(welcome.skipLabel.isNotBlank() && howItWorks.skipLabel.isNotBlank())
    }

    // ------------------------------------------------------- üç çıkış, tek bayrak

    @Test
    fun `uc cikis da bayragi bir kez yazar`() {
        // Yol 1: Başla -> 2. ekran -> PIN belirle. Başla **yazmaz** (tanıtım bitmedi),
        // dolayısıyla yolun tamamı tek yazımla biter.
        run {
            val flow = IntroFlow()
            var writes = 0
            flow.advance()
            assertEquals(IntroScreen.HowItWorks, flow.screen, "Başla -> 2. ekran")
            assertEquals(0, writes, "Başla bayrak yazmaz: tanıtım bitmedi")
            assertFalse(flow.takeExit(), "bitmeden izin yok")
            flow.advance()
            assertTrue(introSeenOnce(flow) { writes++ })
            assertEquals(1, writes, "PIN belirle: tek yazım")
            assertFalse(introSeenOnce(flow) { writes++ })
            assertEquals(1, writes, "ikinci yol aynı bayrağı ikinci kez yazmaz")
        }

        // Yol 2: 2. ekrandan doğrudan "PIN belirle".
        run {
            val flow = introFlowRestoredAt(introIndexOf(IntroScreen.HowItWorks))
            var writes = 0
            flow.advance()
            assertTrue(introSeenOnce(flow) { writes++ })
            assertEquals(1, writes)
        }

        // Yol 3: "Atla" (iki ekrandan da).
        run {
            val flow = IntroFlow()
            var writes = 0
            flow.skip()
            assertTrue(introSeenOnce(flow) { writes++ })
            assertEquals(1, writes, "Atla: tek yazım")
        }
    }

    // ------------------------------------------------------------------ döndürme

    @Test
    fun `donusde tanitim ekrani korunur`() {
        // `rememberSaveable` bu Int'i saklıyor; döndürme sonrası aynı ekran çizilir.
        val saved = introIndexOf(IntroScreen.HowItWorks)
        assertEquals(IntroScreen.HowItWorks, introScreenAt(saved), "ekran korunur")

        // Ve akış da o ekrandan devam eder: hizalanmazsa 2. ekrandaki `PIN belirle`
        // `takeExit()`te `false` alır ve bayrak hiç yazılmazdı.
        val restored = introFlowRestoredAt(saved)
        assertEquals(IntroScreen.HowItWorks, restored.screen, "akış kaydedilmiş ekranda")
        var writes = 0
        restored.advance()
        assertTrue(introSeenOnce(restored) { writes++ }, "döndürme çıkışı bozmaz")
        assertEquals(1, writes)

        // Geri hâlâ Welcome'a döner; ilk ekranda `null` = sisteme kalır (uygulamadan çıkış).
        assertEquals(IntroScreen.Welcome, introFlowRestoredAt(saved).back())
        assertNull(introFlowRestoredAt(0).back(), "ilk ekranda geri sistemin")

        // Bozuk sıra ilk ekrana düşer (tanıtımın ortasına ışınlanma yok).
        assertEquals(IntroScreen.Welcome, introScreenAt(7))
        assertEquals(IntroScreen.Welcome, introScreenAt(-1))
    }

    // ------------------------------------------------------- kurulum sonrası durak

    @Test
    fun `pin kaydedilince ebeveyn sekmesi acilir`() {
        assertEquals(
            Screen.Tab(EytbTab.Parent),
            AfterSetupScreen,
            "veli kanal ekleyeceği yere düşer, boş feed'e değil",
        )
        assertNotEquals(Screen.Tab(EytbTab.Watch), AfterSetupScreen, "eski durak Watch'ti")
    }
}
