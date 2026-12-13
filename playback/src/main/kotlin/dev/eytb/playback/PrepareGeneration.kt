package dev.eytb.playback

import java.util.concurrent.atomic.AtomicLong

/**
 * Hazırlama **nesli** — tek sayaç, **iki** hazırlama yolu (tek video + kuyruk).
 *
 * ## Neden tek sayaç
 *
 * Hazırlama asenkron: `streams()` ağ yapar (ölçülen 1.6–1.9 s / 6 HTTP çağrısı), sonuç
 * ana thread'e post edilir. Yani kullanıcı o sırada oynatıcıdan **çıkabilir** ve o zaman
 * dönen sonucun oynatıcıya uygulanmaması gerekir; uygulanırsa ses, çıkıştan sonra başlar —
 * ürün sahibinin bildirdiği "videodan çıkınca ses çalmaya devam ediyor" hatasının sınıfı.
 *
 * Bu sınıf o kararı taşıyan **tek** yer. İki ayrı sayaç (biri tek video, biri kuyruk için)
 * olsaydı, "kuyruk hazırlaması sürerken tek video hazırla" gibi bir sıra iki sayacın
 * birbirini görmemesi demek olurdu; bu yüzden sayaç ortak.
 *
 * ## Sözleşme
 *
 * | Olay | Çağrı | Etki |
 * |---|---|---|
 * | Yeni hazırlama (tek video **veya** kuyruk) | [begin] | yeni damga, eski damgalar geçersiz |
 * | Kuyruğun sıradaki öğesi | [current] | nesil **artmaz**: aynı hazırlığın devamı |
 * | Durdurma (`ACTION_STOP`, görev kaldırma) | [invalidate] | bütün süren hazırlamalar geçersiz |
 * | IO'dan sonuç döndü | [isCurrent] | `false` → sonuç **yüklenmez**, oynatıcı boşaltılır |
 *
 * Kuyruk adımı `current()` alıyor çünkü sıradaki öğeye geçmek yeni bir *kullanıcı isteği*
 * değil: `STATE_ENDED` sonrası liste kendiliğinden ilerliyor. Ona yeni bir damga vermek,
 * araya giren bir durdurmayı (nesil artışını) görmezden gelmezdi — ama `advanceQueue()`
 * çağrısı ile `playQueueStep`'in post'u arasında STOP olursa damga bayatlar ve sonuç
 * düşer, istenen tam olarak bu.
 *
 * Yazmalar main thread'de (oturum geri çağrıları ve `onStartCommand`), okuma aynı yerde;
 * `AtomicLong` yine de kullanılıyor: sayaç artık *iki* yol arasında paylaşılan tek gerçek.
 * Android'e bağımlılık yok — `PlaybackService` test edilemediği için karar buraya çıkarıldı
 * (`PrepareGenerationTest`).
 */
class PrepareGeneration {

    private val latest = AtomicLong(0L)

    /** Yeni hazırlama başladı: bugüne kadarki bütün damgalar geçersiz. */
    fun begin(): Long = latest.incrementAndGet()

    /** Kuyruğun sıradaki öğesi: nesil artmaz, **süren** hazırlığın damgası döner. */
    fun current(): Long = latest.get()

    /** Durdurma: süren hazırlamaların hiçbiri artık yüklenmez. */
    fun invalidate() {
        latest.incrementAndGet()
    }

    /** IO'dan dönen sonuç hâlâ oynatıcıya uygulanabilir mi? */
    fun isCurrent(token: Long): Boolean = token == latest.get()
}
