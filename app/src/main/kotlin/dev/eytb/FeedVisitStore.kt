package dev.eytb

import android.content.Context
import dev.eytb.policy.ProfileId
import java.time.Instant

/**
 * **Son feed ziyareti** — "yeni videolar" bölümünün karşılaştırma noktası (ticket 13).
 *
 * Çocuk feed'i her açtığında bir damga yazılır; bir sonraki açılışta bu damgadan **sonra**
 * yayınlananlar "Yeni videolar" bölümüne girer. Bölümleme kuralı burada değil, `:gate`'te
 * ([dev.eytb.gate.feedSections]) — burada yalnız, süreç ölünce kaybolmayacak tek bir an var.
 *
 * ## Neden `SharedPreferences`, neden kalıcı
 *
 * Bellekte tutulsaydı soğuk açılışta damga olmazdı; o zaman "son ziyaret" her açılışta
 * "şimdi" olur ve bölüm hiç görünmezdi — yani özellik tanımı gereği kalıcı bir yerde
 * durmak zorunda. Ters yönde de kaybolmamalı: göç/silme dışında dokunulmaz.
 *
 * ## Profil başına (ADR-0006)
 *
 * Damga **profil anahtarlı**: iki kardeş aynı tablette farklı saatlerde girer. Ortak damga,
 * birinin baktığı anı diğerinin "gördüm"ü saymak olurdu.
 *
 * ## Neden içerik taşımıyor
 *
 * Yalnızca bir zaman damgası yazılıyor: video kimliği, başlık, adres yok. Bu depo bir
 * oynatma yolu **açmıyor** (ADR-0001) ve allowlist'le ilgili hiçbir şey bilmiyor.
 *
 * ## Okunamayan kayıt `null`
 *
 * Bozuk bir değer "her şey yeni" ya da "hiçbir şey yeni değil" iddiası üretmez; bölüm
 * çizilmez (fail-quiet, [ChannelSnapshotStore] ile aynı kural).
 */
class FeedVisitStore(context: Context) {

    private val prefs =
        context.applicationContext.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    /** **Sıfırlama** (ticket 45): bütün "son ziyaret" damgaları gider. */
    fun wipeForGood(): Boolean = prefs.edit().clear().commit()

    /** Bu profilin son feed ziyareti; hiç girmediyse `null` (= ilk ziyaret). */
    fun lastVisit(profile: ProfileId): Instant? {
        val key = VISIT_PREFIX + profile.value
        if (!prefs.contains(key)) return null
        // 0 = hiç yazılmamış: `Instant.EPOCH` yazmak "1970'te gördüm" demek olurdu.
        val millis = prefs.getLong(key, 0L)
        if (millis <= 0L) return null
        return runCatching { Instant.ofEpochMilli(millis) }.getOrNull()
    }

    /**
     * Damgayı yazar. **Geriye dönük değil**: yeni damga eskisinden önceyse (saat geri
     * alınmış) yine de yazılır, çünkü "son ziyaret" gerçekten şimdidir; eski damgayı
     * korumak, bir sonraki açılışta günlerce "yeni" gösterilen bir bölüm bırakırdı.
     */
    fun markVisited(profile: ProfileId, at: Instant) {
        prefs.edit().putLong(VISIT_PREFIX + profile.value, at.toEpochMilli()).commit()
    }

    /** Profil silinince damga da gider: kalırsa yeni profil aynı kimliği **almaz** (ADR-0006). */
    fun forget(profile: ProfileId) {
        prefs.edit().remove(VISIT_PREFIX + profile.value).commit()
    }

    /**
     * **Teşhis** (parite #13): bu dosyada damgası duran profil kimlikleri, sıralı.
     *
     * Salt okuma ve yalnız anahtar adı: zaman damgası değeri, video, kanal yok. "Profil
     * silinince damga da gider" iddiasının cihaz kanıtı bu liste — silmeden önce iki
     * kimlik, sonra tek kimlik. Kapı açmıyor (ADR-0001): içerik yoluna hiçbir şey eklemiyor.
     */
    fun stampedProfiles(): List<String> = prefs.all.keys
        .filter { it.startsWith(VISIT_PREFIX) }
        .map { it.removePrefix(VISIT_PREFIX) }
        .sorted()

    private companion object {
        const val PREFS_FILE = "eytb_feed_visit"
        const val VISIT_PREFIX = "visit_"
    }
}
