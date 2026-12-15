package dev.eytb

import dev.eytb.auth.PinChangeResult
import dev.eytb.auth.PinSetup
import dev.eytb.auth.PinSetupResult
import kotlinx.coroutines.runBlocking

/**
 * **PIN** (ticket 41) — durum, değiştirme, ilk kurulum ve olay kaydı.
 *
 * Neden ayrı sınıf: hub dosya yerine tek sahipli küçük dosya (ticket 64). Kural `:auth`'ta
 * (`PinChange`, `PinRules`, `PinSetup`); burada yalnız **bağlama** var: oturum
 * ([AppContainer.session]) ve depo ([AppContainer.store]) kutunun tek örnekleri.
 *
 * Ebeveyn oturumunun kapanması [ParentSession.changePin] içinde: kural, oturumun sahibinin
 * yanında duruyor.
 */
internal class PinHolder(private val c: AppContainer) {

    fun pinState(): PinState = c.store.pinState()

    /**
     * **PIN değiştirme** (ticket 41) — tek giriş noktası: ebeveyn ekranı da debug köprüsü de
     * buradan geçer, yani kural (kilit, mevcut PIN doğrulaması, merdiven, zayıf PIN) iki yerde
     * yaşamaz. Kurallar `:auth/PinChange`'te; burada iki şey yapılıyor:
     *
     * 1. Başarılı değişim **olay** olarak yazılıyor ([ParentStore.EVENT_PIN_CHANGED]): değer
     *    değil olay — kayıt PIN'i geri çözemez.
     * 2. Sürüm artıyor: ekran "değişti" hâlini görsün.
     *
     * Senkron sarmalayıcı: debug köprüsü (`op pin-change`) bunu çağırır. Ekranlar
     * [changePinSuspend] kullanır; PBKDF2 orada `Dispatchers.Default`'ta koşar.
     */
    fun changePin(current: String, newPin: String, confirm: String): PinChangeResult =
        runBlocking { changePinSuspend(current, newPin, confirm) }

    /** Askıya alınır: kural (ve PBKDF2) `Dispatchers.Default`'ta, çağıran iş parçacığı serbest. */
    suspend fun changePinSuspend(current: String, newPin: String, confirm: String): PinChangeResult {
        val result = c.session.changePin(current, newPin, confirm)
        if (result is PinChangeResult.Changed) {
            c.store.recordPinEvent(c.clock.tick().instant, ParentStore.EVENT_PIN_CHANGED)
            c.bump()
        }
        return result
    }

    /** Son PIN olayları (en yeni sonda) — cihaz kanıtı (`dump`) ve testler buradan okur. */
    fun pinEvents(): List<String> = c.store.pinEvents()

    /**
     * İlk çalıştırma: PIN kaydını yaz **ve** anlamlı varsayılanları kur.
     *
     * Varsayılanlar neden burada: `PolicyEngine` bütçe yapılandırılmamışsa ya da
     * **program penceresi** yoksa hiçbir şeye izin vermez (`NO_BUDGET_CONFIGURED` /
     * `NO_SCHEDULE_CONFIGURED`). Kurulumdan sonra ebeveyni ilk açtığında "hiçbir şey
     * oynamıyor" ile karşılaşmak, ayarı olmayan bir uygulama izlenimi verirdi. 120 dk ve
     * 07:00–22:00 ebeveyn modundan değiştirilebilir; gizli bir varsayılan değil, ekranda
     * yazıyor. Varsayılanlar **aktif profile** yazılır (tek profilde: `default`).
     */
    fun completeSetup(pin: String): PinSetupResult {
        val chars = pin.toCharArray()
        val result = try {
            PinSetup.create(chars)
        } finally {
            chars.fill('\u0000')
        }
        // **Zayıf PIN kaydı yazılmaz** (ticket 41): kural `:auth`'ta (`PinRules`) ve PIN
        // değiştirme yolu da aynı kuralı kullanıyor. Sessiz bir "olmadı" yok: sonuç
        // [PinSetupResult.Weak] olarak dönüyor ki ekran hangi kurala takıldığını söylesin.
        if (result !is PinSetupResult.Saved) return result

        // Varsayılanlar PIN kaydından **önce** yazılır: arada süreç ölürse kayıt yoktur
        // (kurulum yeniden yapılır). Ters sırada (PIN yazılı, varsayılanlar eksik) ebeveyn
        // "Kurulum tamamlanmamış" kilidine takılırdı — saha raporu; onarım: ParentStore
        // `ensureProfileDefaults` + yeni profiller `addProfile` içinde varsayılanla doğar.
        if (c.store.budget() == null) c.store.saveBudget(ParentStore.DEFAULT_BUDGET)
        if (c.store.window() == null) c.store.saveWindow(ParentStore.DEFAULT_WINDOW)
        c.store.savePin(result.record)
        // Ticket 78: sabit cihaz saat dilimi PIN kurulumunda kalıcılaştı (`ParentStore.savePin`);
        // çalışan saat de o dilime geçer ve doğrulanmamış taban günü aynı dilimde tazelenir.
        c.clock.setZone(c.store.deviceZone())
        if (c.store.clockValidatedAt() == null) {
            c.store.saveClockBaselineDay(c.clock.tick().validatedDay)
        }
        c.bump()
        return result
    }

}
