package dev.eytb

/**
 * **Tanıtım** (ticket 51) — arayüzden **önce** yalnız kurallar. Android tipi yok, bu yüzden
 * emülatörsüz test edilir (aynı gerekçe: [decidePinState], `ResetPlan.decide`).
 *
 * Neden ayrı dosya: iki ekranın (ticket 52) **tek** durum kaynağı. Kural iki Compose
 * dosyasına kopyalansaydı biri diğerinden kayardı — bu projede bir kez oldu (bkz.
 * `docs/research/onboarding-first-run.md` §4).
 */
enum class IntroScreen {
    /** Ne olduğunu söyleyen ilk ekran; hiçbir şey ayarlamıyor. */
    Welcome,

    /** Ebeveyn modunun nasıl çalıştığı: PIN, allowlist, bütçe, pencere. */
    HowItWorks,
}

/**
 * Tanıtımın **saf** durum makinesi: `Welcome -> HowItWorks -> bitti`.
 *
 * Sözleşme (Flow'un `OnboardingViewModel`'i değil — 253 satır, Hilt, `SavedStateHandle`):
 *
 * - [advance] bir ekran ilerletir; son ekranda `true` = tanıtım **bitti**.
 * - [skip] **iki ekranı birden** geçer. Bu bilinçli bir sapma: Flow'da "Atla" tek adım
 *   ilerletiyordu (`next()` = `index + 1`; 6 adımda 5 kez basmak gerekir). Bizde "Atla"nın
 *   söylediği şeyi yapıyor.
 * - [back] ilk ekranda `null` döner: geri tuşu **sisteme** kalır (Core App Quality: geri
 *   her ekranda tahmin edilebilir olmalı). İkinci ekranda `Welcome`a döner.
 * - [takeExit] bayrağı **yazma izni**, tanıtım başına **bir kez**. İkinci çağrı `false`:
 *   çift dokunuş ya da yeniden çizim, `intro_seen`'i ikinci kez diske yazmaz.
 *
 * Durum **bellekte**: tanıtım tamamlanmadan süreç ölürse bir sonraki açılış baştan başlar,
 * ki bu doğru davranış (yazılmamış bayrak = gösterilmedi).
 */
class IntroFlow {

    /** O anki ekran. [isOver] iken anlamı yok (hiçbir ekran çizilmiyor). */
    var screen: IntroScreen = IntroScreen.Welcome
        private set

    /** Tanıtım bitti mi: bundan sonra hiçbir ekran çizilmez. */
    var isOver: Boolean = false
        private set

    /** Bayrak bir kez alındı mı ([takeExit] nöbetçisi). */
    private var exitTaken: Boolean = false

    /** Bir ekran ilerlet. `true` = tanıtım bitti (son ekrandaydı). */
    fun advance(): Boolean {
        if (isOver) return true
        return when (screen) {
            IntroScreen.Welcome -> {
                screen = IntroScreen.HowItWorks
                false
            }
            IntroScreen.HowItWorks -> {
                isOver = true
                true
            }
        }
    }

    /** "Atla": **iki ekranı birden** geçer. `true` = tanıtım bitti. */
    fun skip(): Boolean {
        isOver = true
        return true
    }

    /**
     * Geri. `null` = "ben halledemem, sistem geri tuşu uygulanır" — ilk ekranda ve
     * tanıtım bittikten sonra.
     */
    fun back(): IntroScreen? {
        if (isOver) return null
        return when (screen) {
            IntroScreen.Welcome -> null
            IntroScreen.HowItWorks -> IntroScreen.Welcome.also { screen = it }
        }
    }

    /**
     * `intro_seen` bayrağını **şimdi** yazma izni: tanıtım başına en çok bir kez `true`.
     * Tanıtım bitmeden `false` (yarıda kalan tanıtım "görüldü" sayılmaz).
     */
    fun takeExit(): Boolean {
        if (!isOver || exitTaken) return false
        exitTaken = true
        return true
    }
}

/**
 * Tanıtım **gösterilsin mi** — saf karar (ticket 51 kabulü).
 *
 * | `PinState` | `introSeen` | sonuç |
 * |---|---|---|
 * | [PinState.NeedsSetup] | `false` | **true** — ilk açılış |
 * | [PinState.NeedsSetup] | `true` | false |
 * | [PinState.Ready] | `false` | **false** — kurulmuş cihaza tanıtım geri gelmez |
 * | [PinState.Ready] | `true` | false |
 *
 * `PinState.Ready` **her durumda** kazanıyor, bayrak ne derse desin: bayrağı bir yolla
 * düşen kurulmuş bir cihazda tanıtım çizilseydi, çocuğun karşısına ebeveyn anlatımı
 * çıkardı — ve o an allowlist/bütçe zaten yürürlükte, yani anlatım yanlış olurdu.
 *
 * `Broken` de `false`: o dalda çizilen şey tanıtım değil, "veri bozuk, tek çıkış temizle"
 * ekranı (fail-closed, ADR-0004). Tanıtım yalnız `NeedsSetup` dalının işi
 * (`EytbRoot.kt` - kurulum dalı).
 */
fun showsIntro(pinState: PinState, introSeen: Boolean): Boolean =
    pinState is PinState.NeedsSetup && !introSeen
