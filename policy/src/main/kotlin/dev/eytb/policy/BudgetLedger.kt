package dev.eytb.policy

import java.time.Instant

/**
 * Defterin anahtarı: **hangi profil**, **hangi bütçe penceresi döngüsü**.
 *
 * İki boyut birlikte anahtar olur, çünkü ikisi de "hangi süre sayılıyor" sorusunu
 * değiştirir:
 *
 * - `profile`: ADR-0006 — iki çocuk birbirinin süresini **görmez**. Profil anahtarın
 *   parçası olmasa, kardeşin 20 dakikası diğerinin bütçesinden düşerdi.
 * - `cycleStart`: **program penceresi**'nin açılışı (gece yarısı değil). Profil başına
 *   pencere farklı olduğu için döngü de profil başına hesaplanır.
 */
data class BudgetKey(val profile: ProfileId, val cycleStart: Instant)

/**
 * **Günlük bütçe**'nin tüketim defteri — profil başına, toplam ve **kanal başına**.
 *
 * Ölçülen şey artık *oynatma* süresi değil, **uygulamada geçirilen süre**dir: uygulama
 * önplanda olduğu süre ile arka planda ses çaldığı sürenin birleşimi. Defter bunu bilmez;
 * yalnızca "şu profilde, şu döngüde, şu kanaldan şu kadar süre geçti" bilgisini tutar.
 * Ölçümü yapan katman `:app`'tedir.
 *
 * **Kanal başına** ayrım, veliye "bugün ne kadar, hangi kanaldan" sorusunu cevaplamak için
 * tutulur. Kanal bilinmeyen süre (feed'de gezinme, oynatma yokken uygulama açık) yalnızca
 * toplama yazılır.
 *
 * **İş parçacığı güvenliği**: icra/oynatma iş parçacığı yazar, kapı ve arayüz okur.
 * Senkronize olmasa `HashMap` kayıt kaybeder ve bütçe — yani bir güvenlik sınırı — sessizce
 * kayar. Test sinyalidir: senkronizasyon kaldırılınca kırmızı olur.
 *
 * Bu sınıf bellektedir; kalıcılık uygulama katmanının işidir (defter + saat çıpası **tek**
 * işlemde yazılmalı, satırlar `profile_id` ile anahtarlanmalı).
 */
class BudgetLedger(initial: Map<BudgetKey, Minutes> = emptyMap()) {

    private val consumed: MutableMap<BudgetKey, Minutes> = initial.toMutableMap()

    /** Döngü → kanal → süre. Toplam her zaman bu haritanın toplamından büyük veya eşittir. */
    private val perChannel: MutableMap<BudgetKey, MutableMap<ChannelId, Minutes>> = mutableMapOf()

    /** Döngüde geçirilen **toplam** süre. */
    @Synchronized
    fun consumedIn(key: BudgetKey): Minutes = consumed[key] ?: Minutes.ZERO

    /** Döngüde **belirli bir kanaldan** geçirilen süre. */
    @Synchronized
    fun consumedIn(key: BudgetKey, channel: ChannelId): Minutes =
        perChannel[key]?.get(channel) ?: Minutes.ZERO

    /** Döngüdeki kanal başına süre. Salt-okunur kopya döner. */
    @Synchronized
    fun perChannel(key: BudgetKey): Map<ChannelId, Minutes> =
        perChannel[key]?.toMap() ?: emptyMap()

    /** Kanal bilinmeyen süre (uygulama açık, oynatma yok — ya da kanal hâlâ çözülmedi). */
    @Synchronized
    fun record(key: BudgetKey, watched: Minutes) {
        record(key, watched, channel = null)
    }

    /**
     * Süreyi deftere yazar. `channel` boşsa yalnızca toplama yazılır.
     *
     * Toplam ile kanal toplamları arasındaki fark **bilinçlidir**: kanal bilinmeyen süre
     * kanal dağılımına yazılmaz, ama toplamdan düşmez.
     */
    @Synchronized
    fun record(key: BudgetKey, watched: Minutes, channel: ChannelId?) {
        if (watched == Minutes.ZERO) return

        consumed[key] = consumedIn(key) + watched

        if (channel != null) {
            val byChannel = perChannel.getOrPut(key) { mutableMapOf() }
            byChannel[channel] = (byChannel[channel] ?: Minutes.ZERO) + watched
        }
    }

    @Synchronized
    fun remaining(budget: Minutes, key: BudgetKey): Minutes =
        Minutes((budget.value - consumedIn(key).value).coerceAtLeast(0))

    /**
     * Eski döngü anahtarının tüketimini yeni anahtara **taşır** (ticket 78: sabit saat
     * dilimi değişince aynı pencere başka mutlak ana düşer; ticket 79: geriye saat
     * düzeltmesi döngüyü değiştirebilir).
     *
     * Toplamlar ve kanal başına dakikalar **toplanır**, kırpılmaz: taşıma bir iade değildir
     * ve çift sayım riskine karşı muhafazakârdır — `remaining` asla artmaz. Eski anahtar
     * kaldırılır ki bir sonraki taşımada iki kez sayılmasın.
     */
    @Synchronized
    fun carry(from: BudgetKey, to: BudgetKey) {
        if (from == to) return
        val fromTotal = consumed.remove(from) ?: Minutes.ZERO
        val toTotal = consumed[to] ?: Minutes.ZERO
        val merged = fromTotal + toTotal
        if (merged > Minutes.ZERO) consumed[to] = merged

        val fromChannels = perChannel.remove(from).orEmpty()
        if (fromChannels.isNotEmpty()) {
            val target = perChannel.getOrPut(to) { mutableMapOf() }
            for ((channel, minutes) in fromChannels) {
                target[channel] = (target[channel] ?: Minutes.ZERO) + minutes
            }
        }
    }

    /**
     * Defterde verisi olan profiller — kalıcılık ve profilin toplam kullanımı için.
     *
     * Silinen profil burada görünmemeli: `clear` çağrılmadan silmek, dakikaları yeni bir
     * profile miras bırakır.
     */
    @Synchronized
    fun profiles(): Set<ProfileId> = consumed.keys.map { it.profile }.toSet()

    /** Bir profilin bütün döngülerini unutur — **profil silindiğinde** (ADR-0006 silme onayı). */
    @Synchronized
    fun clear(profile: ProfileId) {
        consumed.keys.removeAll { it.profile == profile }
        perChannel.keys.removeAll { it.profile == profile }
    }
}
