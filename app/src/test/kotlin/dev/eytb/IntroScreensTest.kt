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

    // ------------------------------------------------- tanıtımı yeniden gör (ticket 53)

    @Test
    fun `tanitim ebeveynden yeniden acilir`() {
        // Durak + geri hedefi: paneldan açılan tanıtım panele döner.
        assertEquals(Screen.Parent, backTarget(Screen.Intro), "tanıtımın geri hedefi panel")
        // Ajan ekran adı ilk çalıştırmadakiyle **aynı**: ajan "tanitim" görür.
        assertEquals("tanitim", Screen.Intro.probeName())
        assertEquals(Screen.Parent, introExitTarget(IntroOrigin.Replay))
        // İlk çalıştırmada rota yazılmıyor: orada durağı bayrak yazımı (`PinState`) belirliyor.
        assertNull(introExitTarget(IntroOrigin.FirstRun))
        // Durak süreç ölümünde/döndürmede korunuyor: PIN kurulumuna düşmez.
        assertEquals(Screen.Intro, screenFromRoute(screenRoute(Screen.Intro)))
    }

    @Test
    fun `yeniden acma bayragi degistirmez`() {
        var writes = 0
        val flow = IntroFlow()
        flow.skip()
        assertTrue(introExit(flow, IntroOrigin.Replay, record = { writes++ }, leave = {}))
        assertEquals(0, writes, "yeniden açılış `intro_seen`'i yazmaz")

        // Çift dokunuş: ne disk yazımı ne ikinci çıkış.
        assertFalse(introExit(flow, IntroOrigin.Replay, record = { writes++ }, leave = {}))
        assertEquals(0, writes)

        // Karşılaştırma: aynı akış ilk çalıştırmada **bir** yazım yapar — fark tek bayrakta.
        var firstRunWrites = 0
        val fresh = IntroFlow()
        fresh.skip()
        assertTrue(introExit(fresh, IntroOrigin.FirstRun, record = { firstRunWrites++ }, leave = {}))
        assertEquals(1, firstRunWrites)
        assertTrue(IntroOrigin.FirstRun.recordsSeen())
        assertFalse(IntroOrigin.Replay.recordsSeen())
    }

    @Test
    fun `tanitimdan cikis ebeveyne doner`() {
        // 1) `Atla`
        var left = 0
        val skipFlow = IntroFlow()
        skipFlow.skip()
        assertTrue(introExit(skipFlow, IntroOrigin.Replay, record = {}, leave = { left++ }))
        assertEquals(1, left, "Atla tek dokunuşta çıkar")

        // 2) Son düğme (`PIN belirle`): iki ekran ilerledikten sonra aynı çıkış.
        val tapped = IntroFlow()
        assertFalse(tapped.advance())
        assertTrue(tapped.advance())
        var leftAfterButton = 0
        assertTrue(introExit(tapped, IntroOrigin.Replay, record = {}, leave = { leftAfterButton++ }))
        assertEquals(1, leftAfterButton)

        // 3) Geri: yeniden açılışta ilk ekranda da tanıtım kapanır (sisteme kalmaz),
        //    ilk çalıştırmada sistemin.
        assertEquals(IntroBack.Leave, introBack(IntroFlow(), IntroOrigin.Replay))
        assertEquals(IntroBack.ToSystem, introBack(IntroFlow(), IntroOrigin.FirstRun))

        // Cihazda ölü geri tuşu: karar `Leave` dedi ama izin `takeExit()`ten gelmeyince
        // ekranda hiçbir şey olmuyordu. `introLeaveByBack` akışı kapatır, izin alınır.
        var leftByBack = 0
        assertTrue(
            introLeaveByBack(IntroFlow(), IntroOrigin.Replay, record = {}, leave = { leftByBack++ }),
            "geri çıkışı izin almalı",
        )
        assertEquals(1, leftByBack)
    }

    @Test
    fun `kilitliyken tanitim kapanir`() {
        // Kilit kararı `ChildFlow`'da: `lock != null && screen.isChild` → `LockScreen`.
        assertTrue(Screen.Intro.isChild, "tanıtım da kilitlenir; kapı kazanır")
        // Çocuk durağı olmayanlar kilitliyken açık kalır: PIN ile süre uzatmanın tek yolu.
        assertFalse(Screen.Parent.isChild)
        assertFalse(Screen.Gate.isChild)
        assertNull(backTarget(Screen.Gate), "kilitten geri gidilecek iç sayfa yok")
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
