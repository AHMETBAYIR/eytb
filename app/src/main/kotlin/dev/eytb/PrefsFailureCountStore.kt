package dev.eytb

import android.content.Context
import dev.eytb.playback.FailureCountStore

/**
 * Oynatma arızası sayacının **diskteki** hâli (ticket 77) — `SharedPreferences`.
 *
 * ## Neden `SharedPreferences`, neden SQLite değil
 *
 * Depo üç tamsayı taşıyan **en fazla 7 gün kovası**: şema yok, sorgu yok, göç yok. SQLite
 * burada bir tablo + sürüm + göç bakımı getirirdi, karşılığında hiçbir şey vermezdi
 * ([FeedVisitStore] ile aynı gerekçe). Ayrı dosya (`eytb_failures`): bütçe/geçmiş/liste
 * dosyalarına karışmaz, `op reset` yalnız kendi dosyasını siler.
 *
 * İki anahtar var: `weekly` (gün + tür sayısı) ve `events` (son 30 ayrıntılı arıza kaydı,
 * 2026-12-17). İkincisi yalnız **arıza** anında yazılır; başarılı izleme kaydı değildir,
 * adres/imza `PlaybackFailureLog` tarafından temizlenir. Bu sınıf bir oynatma yolu
 * **açmıyor** (ADR-0001) ve allowlist'ten haberi yok.
 *
 * ## Tek anahtar
 *
 * Bütün kovalar tek metinde ([dev.eytb.playback.FailureKindCounter.encode]): sayı zaten
 * sınırlı, yani "satır başına anahtar" yönetmek gereksiz. Bozuk metin `null` muamelesi
 * görür — uydurulmuş bir sayı basılmaz (fail-quiet).
 */
class PrefsFailureCountStore(context: Context) : FailureCountStore {

    private val prefs =
        context.applicationContext.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    override fun load(): String? = prefs.getString(KEY, null)

    /** `commit` (apply değil): arıza anı seyrek, süreç hemen ölebilir — sayı kaybolmasın. */
    override fun save(encoded: String) {
        prefs.edit().putString(KEY, encoded).commit()
    }

    override fun loadEvents(): String? = prefs.getString(KEY_EVENTS, null)

    override fun saveEvents(encoded: String) {
        prefs.edit().putString(KEY_EVENTS, encoded).commit()
    }

    /** Yalnız test/teşhis ve **sıfırlama** (ticket 45): sayaç dosyasını boşaltır. */
    fun wipe(): Boolean = prefs.edit().clear().commit()

    private companion object {
        const val PREFS_FILE = "eytb_failures"
        const val KEY = "weekly"
        const val KEY_EVENTS = "events"
    }
}
