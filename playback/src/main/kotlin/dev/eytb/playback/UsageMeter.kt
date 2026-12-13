package dev.eytb.playback

import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import dev.eytb.policy.ProfileId

/**
 * Milisaniye → **dakika** çevirisi, **profil ve kanal başına** birikimli. Eski
 * `BudgetRecorder`'ın yerine geçer; farkları: kırpıntı kanal başına tutulur ve profil
 * değiştiğinde eski profilin yarım dakikası ona kalır (ADR-0006).
 *
 * ## Neden birikimli
 *
 * Naif çeviri — her flush'ı ayrı kırpmak — iki yönde de yanlıştır:
 *
 * - 15 s'lik bir flush `Minutes(0)` olur: defter **hiç** dolmaz, bütçe bir bypass'a dönüşür.
 * - Yukarı yuvarlamak 40 dakikalık bütçeyi 59 s'lik tick'lerle tüketir.
 *
 * Doğru çeviri kırpıntıyı (`carry`) taşımaktır: `deftere yazılan toplam == Σ taban(kanal
 * milisaniyesi / 60 000)`. Hiçbir dakika ne uydurulur ne affedilir.
 *
 * ## Neden kanal başına ayrı kırpıntı
 *
 * Tek bir ortak kırpıntı, dakikayı **flush anında** hangi kanal açıksa ona yazardı: 30 s
 * X + 30 s Y = 1 dk, kime? Kanal başına ayırınca her kanal kendi dakikasını doldurur ve
 * toplam yine toplamı verir.
 *
 * ## Neden profil başına da ayrı
 *
 * Aynı gerekçe: 30 s Ayşe + 30 s Deniz = 1 dk, kime? Kırpıntı profile ait değilse
 * kardeşler birbirinin dakikasını finanse eder — bir sınırın sessizce kayması.
 *
 * ## Kalıcılık
 *
 * Kırpıntı `BudgetPersister` tarafından **çıpa ile aynı** yazmaya dahil edilir; böylece
 * süreç ölürse kayıp yalnızca son flush'tan sonraki süredir (≤ 60 s), kırpıntı affedilmez.
 *
 * **İş parçacığı**: yazan taraf süpervizör thread'i, okuyan taraf flush. `@Synchronized`.
 */
class UsageMeter(
    /** **O anki** profil. Süre, kaydedildiği anda hangi profil açıksa ona yazılır. */
    private val profileOf: () -> ProfileId,
    /** Deftere yazan bağ: `(profil, dakika, kanal)`. Gerçek uygulamada `engineFor(profil)`. */
    private val record: (ProfileId, Minutes, ChannelId?) -> Unit,
) {

    /** (profil, kanal) → henüz dakikaya tamamlanmamış milisaniye. `null` kanal = bilinmiyor. */
    private val carry: MutableMap<CarryKey, Long> = mutableMapOf()

    private var recordedMinutes: Long = 0L

    private data class CarryKey(val profile: ProfileId, val channel: ChannelId?)

    /**
     * [watchedMillis] milisaniyeyi **aktif profilin** [channel] hanesine biriktirir; tam
     * dakika oluştuysa deftere yazar. Kanal `null` ise süre yalnızca toplama gider
     * (**kanal başına kullanım**'a girmez).
     */
    @Synchronized
    fun recordMillis(watchedMillis: Long, channel: ChannelId?) {
        if (watchedMillis <= 0L) return

        val profile = profileOf()
        val key = CarryKey(profile, channel)
        val pending = (carry[key] ?: 0L) + watchedMillis
        val whole = pending / MS_PER_MINUTE

        carry[key] = pending - whole * MS_PER_MINUTE
        if (whole <= 0L) return

        recordedMinutes += whole
        record(profile, Minutes(whole), channel)
    }

    /** Deftere yazılmış toplam (dakika, bütün profiller). Teşhis ve testler için. */
    @Synchronized
    fun recordedMinutes(): Long = recordedMinutes

    /**
     * [profile] için dakikaya tamamlanmayı bekleyen milisaniye, kanal başına. Kalıcılığa
     * bu girer; her profil **kendi** kırpıntısıyla yazılır.
     */
    @Synchronized
    fun pendingMillis(profile: ProfileId): Map<ChannelId?, Long> =
        carry.entries
            .filter { (key, millis) -> key.profile == profile && millis > 0L }
            .associate { (key, millis) -> key.channel to millis }

    /**
     * Açılışta kırpıntıyı geri koyar: dünkü (bu döngüdeki) yarım dakika, yeniden
     * başlatmada sıfırdan başlamasın — aksi hâlde her açılış 59 s'yi affederdi.
     */
    @Synchronized
    fun seedCarry(profile: ProfileId, rows: Map<ChannelId?, Long>) {
        for ((channel, millis) in rows) {
            if (millis <= 0L) continue
            val key = CarryKey(profile, channel)
            carry[key] = (carry[key] ?: 0L) + millis
        }
    }

    /** Bir profilin kırpıntısını unutur — profil silindiğinde. */
    @Synchronized
    fun forget(profile: ProfileId) {
        carry.keys.removeAll { it.profile == profile }
    }

    companion object {
        const val MS_PER_MINUTE: Long = 60_000L
    }
}
