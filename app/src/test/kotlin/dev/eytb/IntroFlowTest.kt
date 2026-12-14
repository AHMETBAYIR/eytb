package dev.eytb

import dev.eytb.auth.PinHasher
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **İlk açılış tanıtımı** (ticket 51) — emülatörsüz, arayüz yok.
 *
 * Neden saf: iki ekranın kararları ("gösterilsin mi, hangisi, geri nereye, bayrak ne zaman
 * yazılır") arayüzden önce yazılabilir olmalı. `ParentStore` Context istiyor, bu yüzden
 * bayrağın kendisi cihazda kanıtlanır; buradaki testler **kuralı** kilitliyor.
 */
class IntroFlowTest {

    // --------------------------------------------------------------- akış (1-3)

    @Test
    fun `tanitim ilk acilista baslar`() {
        val flow = IntroFlow()

        assertEquals(IntroScreen.Welcome, flow.screen, "ilk ekran HowItWorks değil, Welcome")
        assertFalse(flow.isOver, "tanıtım daha yeni başladı")
        assertFalse(flow.takeExit(), "bitmeden bayrak yazılmaz")
    }

    @Test
    fun `atla iki ekrani birden gecer`() {
        val flow = IntroFlow()

        // Tek çağrı: Welcome -> (HowItWorks atlanır) -> bitti.
        assertTrue(flow.skip(), "atla tanıtımı bitirir")
        assertTrue(flow.isOver)
        assertTrue(flow.takeExit(), "atla = çıkış, bayrak yazılır")

        // Karşılaştırma: ilerleyerek bitirmek **iki** çağrı ister (Flow'da 6 adımda 5'ti).
        val stepwise = IntroFlow()
        assertFalse(stepwise.advance(), "Welcome -> HowItWorks henüz bitiş değil")
        assertEquals(IntroScreen.HowItWorks, stepwise.screen)
        assertTrue(stepwise.advance(), "son ekrandan sonrası bitiş")
        assertTrue(stepwise.takeExit(), "yine de bayrak yazılır")
    }

    @Test
    fun `ilk ekranda geri sisteme kalir`() {
        val flow = IntroFlow()

        assertNull(flow.back(), "null = geri tuşu sisteme kalır (uygulama kapanır/sistem geri)")
        assertEquals(IntroScreen.Welcome, flow.screen, "geri ilk ekranı değiştirmez")
        assertFalse(flow.isOver, "geri tanıtımı bitirmez")

        flow.advance()
        assertEquals(IntroScreen.Welcome, flow.back(), "ikinci ekranda geri Welcome'a döner")
        assertEquals(IntroScreen.Welcome, flow.screen)
    }

    // ---------------------------------------------------------------- bayrak (4)

    @Test
    fun `bayrak cikista bir kez yazilir`() {
        val flow = IntroFlow()

        assertFalse(flow.takeExit(), "tanıtım bitmeden yazma izni yok")
        flow.skip()
        assertTrue(flow.takeExit(), "çıkışta yazılır")

        // Çift dokunuş / yeniden çizim: ikinci kez disk yazması yok.
        assertFalse(flow.takeExit(), "aynı tanıtım için ikinci yazma olmaz")
        flow.skip()
        assertFalse(flow.takeExit(), "atla tekrar basılsa da bayrak tekrar yazılmaz")
    }

    // ------------------------------------------------------------ sıfırlama (5)

    @Test
    fun `sifirlama sonrasi tanitim yine gelir`() {
        // Sıfırlama (ticket 45) `ResetStore.PARENT` = ParentStore dosyasının **tamamı**.
        // `intro_seen` o dosyada olduğu için silinir; ayrı depo eklenmedi, `ResetPlan`
        // değişmedi. Sonuç: bayrak okunamıyor -> false.
        val afterReset = false

        assertTrue(
            showsIntro(PinState.NeedsSetup, introSeen = afterReset),
            "sıfırlanmış cihaz = ilk açılış, tanıtım yeniden gelir",
        )
        // Ve sıfırlama gerçekten bu depoyu kapsıyor: satırın varlığı sözleşme.
        assertTrue(
            ResetStore.entries.contains(ResetStore.PARENT),
            "PARENT ParentStore dosyasını siler; intro_seen orada yaşıyor",
        )
        assertEquals("ParentStore", ResetStore.PARENT.storeClass)
    }

    // ---------------------------------------------------------- karar tablosu (6)

    @Test
    fun `pin hazirsa tanitim hic gosterilmez`() {
        val record = PinHasher.create("111111".toCharArray())
        val ready = decidePinState(setupDone = true, serialized = record.serialize())
        assertTrue(ready is PinState.Ready, "kurulum tam: ${ready::class.simpleName}")

        // Bayrak **false** olsa bile: kurulmuş cihazda tanıtım çizilmiyor.
        for (seen in listOf(false, true)) {
            assertFalse(
                showsIntro(ready, introSeen = seen),
                "PinState.Ready iken tanıtım gösterilmez (introSeen=$seen)",
            )
        }

        // Diğer iki hâl de tanıtım değil: Broken kendi ekranını çiziyor (fail-closed).
        assertFalse(showsIntro(PinState.Broken, introSeen = false), "bozuk kayıt tanıtım değil, kilit")

        // Ve tek `true`: gerçekten ilk çalıştırma.
        assertTrue(showsIntro(PinState.NeedsSetup, introSeen = false))
        assertFalse(showsIntro(PinState.NeedsSetup, introSeen = true))
    }
}
