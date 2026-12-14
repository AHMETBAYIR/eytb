package dev.eytb

/**
 * **İlk açılış tanıtımı** (ticket 51) — bayrağın tek yazma yolu.
 *
 * Depo ikinci kez açılmıyor: bayrak [ParentStore]'un **mevcut** dosyasında (`eytb_parent`),
 * `setup_done` ve PIN kaydıyla aynı kapsamda (cihaz düzeyi). Ayrı bir `IntroStore` açmak
 * 9. depoyu `ResetPlan`'ın exhaustive `when`'ine ve `ResetPlanTest`'e eklemek olurdu; oysa
 * `ResetStore.PARENT` dosyanın **tamamını** siliyor, yani sıfırlama bayrağı bedava temizliyor
 * (`docs/research/onboarding-first-run.md` §4).
 *
 * Durum makinesi burada **tutulmuyor**: [IntroFlow] tanıtım başına bir örnek, arayüzün
 * (ticket 52) elinde. Burada yalnız "gösterildi" gerçeği diske yazılıyor.
 */
internal class IntroHolder(private val c: AppContainer) {

    fun introSeen(): Boolean = c.store.introSeen()

    /**
     * `intro_seen = true`. `bump()` şart: `MainActivity` `revision`'ı okuyup yeniden
     * çiziyor, yani bayrak yazıldığı karede tanıtım kapanır.
     *
     * Tekilleştirme çağıran tarafta ([IntroFlow.takeExit]): ikinci yazma aynı değeri
     * tekrar commit eder, yani zararsız — ama gereksiz disk yazmasını kural engelliyor.
     */
    fun markIntroSeen() {
        c.store.markIntroSeen()
        c.bump()
    }

    /** Debug köprüsü: bayrağı iki yöne de yazar ([ParentStore.setIntroSeen]). */
    fun setIntroSeen(value: Boolean) {
        c.store.setIntroSeen(value)
        c.bump()
    }
}
