package dev.eytb.gate

import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import dev.eytb.policy.VideoId

/**
 * Kapının reddettiği **tek bir içerik denemesi** — veli özetinin (ticket 18) ham maddesi.
 *
 * Neden burada, `:app`'te değil: kararı veren tek yer kapıdır (ADR-0001) ve "kim, neyi
 * denedi" bilgisi **yalnız** orada, kararın kendisiyle aynı anda ve aynı ölçekte var.
 * Kaydı kararın dışında, arayüzde ya da oynatıcıda yeniden kurmak ikinci bir doğruluk
 * kaynağı açardı: bir videonun reddedildiği bir yerde görünüp başka bir yerde
 * görünmemesi, "bugün hiçbir şey denenmedi" diyen bir yalan üretebilirdi.
 *
 * **Zaman damgası burada yok.** Saat `:policy`'nin **güvenilir saat**'idir ve onu tutan
 * nesne (`AppContainer.clock`) uygulama katmanındadır; kapı saati okumaz, dolayısıyla
 * uydurmaz. Kaydı yazan taraf ([DenialRecorder] uygulaması) damgayı kendi güvenilir
 * saatinden basar — tek zaman çizgisi (aynı gerekçe: `:app/EytbFormat.kt` "yaş" metinleri).
 *
 * **Kanal zorunlu.** Bu tür yalnız `streams()` yolundan doğar: kanal, extractor'ın
 * çözdüğü `VideoStreams.channelId`'dir ve ret o kanala göre verilmiştir. Liste
 * süzgecinden (`isAllowed`) doğan retler burada **yoktur**: onlar deneme değil, satır
 * görünürlüğüdür (bkz. [GatedContentSource] KDoc'u).
 */
data class DeniedAttempt(
    val video: VideoId,
    val channel: ChannelId,
    val reason: DenyReason,
)

/**
 * **Denetim kaydı yazıcısı** — kapının *gözlemcisi*, ortağı değil.
 *
 * Sözleşme üç maddeden ibarettir ve üçü de [GatedContentSource] içinde uygulanır:
 *
 * 1. **Karar değişmez.** Kayıt, ret kararının **yan etkisi**dir: yazılsa da yazılmasa da
 *    aynı `ContentDenied` fırlar. Kapı tek otorite kalır (ADR-0001).
 * 2. **Kayıt hatası kararı bozmaz.** Uygulama fırlatsa bile yutulur — "denetim yazılamadı"
 *    diye bir videonun izinli hâle gelmesi (fail-open) ya da reddin teknik hataya dönüşmesi
 *    (ret ≠ arıza) kabul edilemez.
 * 3. **Çağrı sıklığı sözleşmenin parçası.** Yalnız *gerçek deneme* başına çağrılır
 *    (`streams()`), liste çizimi başına değil; uygulama bu yüzden satırları sınırlı tutar
 *    ("son N"), sınırsız büyüyen bir tablo bırakmaz.
 *
 * Uygulama (`:app/SqliteDenialLog`) satırları **cihazda** tutar: ağ yok, analytics yok
 * (spec §"Gizlilik duruşu").
 */
fun interface DenialRecorder {

    /** Tek deneme. Fırlatmamak uygulamanın sorumluluğu değildir — kapı yine de yutar. */
    fun record(attempt: DeniedAttempt)

    companion object {
        /** Hiçbir şey yazmayan yazıcı: testler ve kaydı olmayan yollar için varsayılan. */
        val NONE: DenialRecorder = DenialRecorder { }
    }
}
