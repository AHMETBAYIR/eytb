package dev.eytb.playback

import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes

/**
 * Milisaniye → **dakika** çevirisi, **kanal başına** birikimli. Eski `BudgetRecorder`'ın
 * yerine geçer; tek farkı kırpıntının kanal başına tutulması.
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
 * toplam yine toplamı verir. Bunun bedeli, toplamın `Σ taban(kanal)` olması — yani birkaç
 * saniye "yarım dakika" olarak kalabilir; yön çocuğun **lehine** ve büyüklüğü < 1 dk.
 *
 * ## Kalıcılık
 *
 * Kırpıntı `BudgetPersister` tarafından **çıpa ile aynı** yazmaya dahil edilir; böylece
 * süreç ölürse kayıp yalnızca son flush'tan sonraki süredir (≤ 60 s), kırpıntı affedilmez.
 *
 * **İş parçacığı**: yazan taraf süpervizör thread'i, okuyan taraf flush. `@Synchronized`.
 */
class UsageMeter(private val record: (Minutes, ChannelId?) -> Unit) {

    /** Kanal → henüz dakikaya tamamlanmamış milisaniye. `null` anahtar = kanal bilinmiyor. */
    private val carry: MutableMap<ChannelId?, Long> = mutableMapOf()

    private var recordedMinutes: Long = 0L

    /**
     * [watchedMillis] milisaniyeyi [channel] adına biriktirir; tam dakika oluştuysa deftere
     * yazar. Kanal `null` ise süre yalnızca toplama gider (**kanal başına kullanım**'a girmez).
     */
    @Synchronized
    fun recordMillis(watchedMillis: Long, channel: ChannelId?) {
        if (watchedMillis <= 0L) return

        val pending = (carry[channel] ?: 0L) + watchedMillis
        val whole = pending / MS_PER_MINUTE

        carry[channel] = pending - whole * MS_PER_MINUTE
        if (whole <= 0L) return

        recordedMinutes += whole
        record(Minutes(whole), channel)
    }

    /** Deftere yazılmış toplam (dakika). Teşhis ve testler için. */
    @Synchronized
    fun recordedMinutes(): Long = recordedMinutes

    /** Dakikaya tamamlanmayı bekleyen milisaniye, kanal başına. Kalıcılığa bu girer. */
    @Synchronized
    fun pendingMillis(): Map<ChannelId?, Long> = carry.filterValues { it > 0L }

    /**
     * Açılışta kırpıntıyı geri koyar: dünkü (bu döngüdeki) yarım dakika, yeniden
     * başlatmada sıfırdan başlamasın — aksi hâlde her açılış 59 s'yi affederdi.
     */
    @Synchronized
    fun seedCarry(rows: Map<ChannelId?, Long>) {
        for ((channel, millis) in rows) {
            if (millis <= 0L) continue
            carry[channel] = (carry[channel] ?: 0L) + millis
        }
    }

    companion object {
        const val MS_PER_MINUTE: Long = 60_000L
    }
}
