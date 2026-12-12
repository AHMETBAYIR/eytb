package dev.eytb.policy

import java.time.Instant

/**
 * **Günlük bütçe**'nin tüketim defteri — toplam ve **kanal başına**.
 *
 * Ölçülen şey artık *oynatma* süresi değil, **uygulamada geçirilen süre**dir: uygulama
 * önplanda olduğu süre ile arka planda ses çaldığı sürenin birleşimi. Defter bunu bilmez;
 * yalnızca "şu döngüde şu kanaldan şu kadar süre geçti" bilgisini tutar. Ölçümü yapan
 * katman `:app`'tedir.
 *
 * **Kanal başına** ayrım, veliye "bugün ne kadar, hangi kanaldan" sorusunu cevaplamak için
 * tutulur. Kanal bilinmeyen süre (feed'de gezinme, oynatma yokken uygulama açık) yalnızca
 * toplama yazılır.
 *
 * Anahtar, **program penceresi**'nin açılış anıdır: bütçe gece yarısında değil, pencerenin
 * açılışında sıfırlanır. Yeni bir döngü yeni bir anahtar demektir.
 *
 * **İş parçacığı güvenliği**: icra/oynatma iş parçacığı yazar, kapı ve arayüz okur.
 * Senkronize olmasa `HashMap` kayıt kaybeder ve bütçe — yani bir güvenlik sınırı — sessizce
 * kayar. Test sinyallidir: senkronizasyon kaldırılınca kırmızı olur.
 *
 * Bu sınıf bellektedir; kalıcılık uygulama katmanının işidir (defter + saat çıpası **tek**
 * işlemde yazılmalı).
 */
class BudgetLedger(initial: Map<Instant, Minutes> = emptyMap()) {

    private val consumed: MutableMap<Instant, Minutes> = initial.toMutableMap()

    /** Döngü → kanal → süre. Toplam her zaman bu haritanın toplamından büyük veya eşittir. */
    private val perChannel: MutableMap<Instant, MutableMap<ChannelId, Minutes>> = mutableMapOf()

    /** Döngüde geçirilen **toplam** süre. */
    @Synchronized
    fun consumedIn(cycleStart: Instant): Minutes = consumed[cycleStart] ?: Minutes.ZERO

    /** Döngüde **belirli bir kanaldan** geçirilen süre. */
    @Synchronized
    fun consumedIn(cycleStart: Instant, channel: ChannelId): Minutes =
        perChannel[cycleStart]?.get(channel) ?: Minutes.ZERO

    /** Döngüdeki kanal başına süre. Salt-okunur kopya döner. */
    @Synchronized
    fun perChannel(cycleStart: Instant): Map<ChannelId, Minutes> =
        perChannel[cycleStart]?.toMap() ?: emptyMap()

    /** Kanal bilinmeyen süre (uygulama açık, oynatma yok — ya da kanal hâlâ çözülmedi). */
    @Synchronized
    fun record(cycleStart: Instant, watched: Minutes) {
        record(cycleStart, watched, channel = null)
    }

    /**
     * Süreyi deftere yazar. `channel` boşsa yalnızca toplama yazılır.
     *
     * Toplam ile kanal toplamları arasındaki fark **bilinçlidir**: kanal bilinmeyen süre
     * kanal dağılımına yazılmaz, ama toplamdan düşmez.
     */
    @Synchronized
    fun record(cycleStart: Instant, watched: Minutes, channel: ChannelId?) {
        if (watched == Minutes.ZERO) return

        consumed[cycleStart] = consumedIn(cycleStart) + watched

        if (channel != null) {
            val byChannel = perChannel.getOrPut(cycleStart) { mutableMapOf() }
            byChannel[channel] = (byChannel[channel] ?: Minutes.ZERO) + watched
        }
    }

    @Synchronized
    fun remaining(budget: Minutes, cycleStart: Instant): Minutes =
        Minutes((budget.value - consumedIn(cycleStart).value).coerceAtLeast(0))
}
