package dev.eytb

import dev.eytb.policy.AllowList
import dev.eytb.policy.ProfileId
import dev.eytb.playback.CONTINUE_WATCHING_LIMIT
import dev.eytb.playback.HistorySections
import dev.eytb.playback.WatchRow
import dev.eytb.policy.VideoId

/**
 * **Geçmiş** (ticket 12 · 20) — "devam et", tam liste ve silme/geri alma.
 *
 * Neden ayrı sınıf: hub dosya yerine tek sahipli küçük dosya (ticket 64). İzleme deposu
 * [AppContainer]'da tek örnek ([AppContainer.watch]); burada ikinci bir örnek açılmıyor,
 * yoksa oynatmanın yazdığı satırı geçmişin görmediği iki durum doğardı.
 *
 * Süzme **tek yerde**: `:playback/continueWatching` ve `:playback/historySections`.
 * Buradan `rows.take(n)` diye ikinci bir yol yazan kod bir bug olur (ADR-0001).
 */
internal class HistoryHolder(private val c: AppContainer) {

    /**
     * **"Tekrar izle"** şeridi (ticket 12): aktif profilin yarıda kalan videoları, en yeni önce.
     *
     * Allowlist **her çağrıda tazeden** okunur: kanal çıkarılınca şerit aynı karede boşalır
     * (`removeChannel` → `bump()` → feed yeniden çizilir). Satırlar silinmez, gizlenir —
     * kanal geri eklenirse geçmiş anında geri gelir.
     */
    fun continueWatching(limit: Int = CONTINUE_WATCHING_LIMIT): List<WatchRow> =
        dev.eytb.playback.continueWatching(
            rows = c.watch.rows(),
            allowList = AllowList(c.store.allowlistIds()),
            limit = limit,
        )

    /** Aktif profilin bütün geçmiş satırları — Geçmiş sekmesi (ticket 20) bunu okuyacak. */
    fun watchRows(): List<WatchRow> = c.watch.rows()

    /**
     * **Geçmiş sekmesi**nin iki bölümü (ticket 20): "Devam et" + geri kalan.
     *
     * Allowlist **her çağrıda tazeden** okunur ve süzme tek yerde
     * ([dev.eytb.playback.historySections]) — kanal çıkarılınca satır aynı karede görünmez
     * olur (`removeChannel` → `bump()` → sekme yeniden çizilir). Satırlar **silinmez**,
     * gizlenir: kanal geri eklenirse geçmiş anında geri gelir.
     *
     * `decisionFor`/`AppContainer.engine()` **kullanılmıyor**: o yol bütçe/pencere retti
     * döndürürdü ve "bugünlük süren doldu" anında liste "Henüz bir şey izlemedin" derdi —
     * çocuğun kendi verisi hakkında yanlış bir cümle. Kilit zaten bütün çocuk ekranlarını
     * kapatıyor.
     */
    fun history(): HistorySections =
        dev.eytb.playback.historySections(
            rows = c.watch.rows(),
            allowList = AllowList(c.store.allowlistIds()),
        )

    /**
     * **Tek satır sil** — silinen satırı döndürür (geri al şeridi onu geri yazacak).
     *
     * `revision` artırılıyor: liste aynı karede güncellenmeli, "sildim ama duruyor"
     * görüntüsü olmasın. Bütçeye dokunulmaz — bu bir kayıt, süre değil.
     */
    fun deleteHistory(video: VideoId): WatchRow? {
        val removed = c.watch.row(video) ?: return null
        c.watch.delete(video)
        c.bump()
        return removed
    }

    /**
     * **Geçmişi temizle** — yalnız aktif profilin satırları.
     *
     * Üç şey bilinçli olarak **yapılmıyor**:
     * 1. **bütçe sıfırlanmıyor** (`flushBudget` çağrılmıyor, deftere hiç dokunulmuyor) —
     *    "kaydı silerek süreyi geri almak" ADR-0001'in yasakladığı sınıftır; bu yüzden
     *    geçmiş ayrı dosyada duruyor ([SqliteWatchJournal]);
     * 2. kardeş profilin geçmişi silinmiyor (ADR-0006);
     * 3. oynatma durdurulmuyor: geçmiş bir kayıt, kapı değil — karar `PolicyEngine`'de.
     *
     * **Devam konumu da silinir** (ticket 20 / D5): `WatchStore.clear` belleği de boşaltıyor,
     * yani video bir sonraki açılışta baştan başlar — "sildim ama 12. dakikada başlıyor" yok.
     */
    fun clearHistory() {
        c.watch.clear()
        c.bump()
    }

    /** Geri al: satır **eski zamanıyla** geri yazılır (yeniden izleme değil, geri alma). */
    fun restoreHistory(row: WatchRow) {
        c.watch.restore(row)
        c.bump()
    }

    /**
     * **Geçmiş** kayıt sayısı — profil **silme onayı**'nın sayısı (ADR-0006).
     *
     * Diskteki satır sayısı; profil aktif olmak zorunda değil (başka bir çocuğun geçmişi de
     * sayılır). Okunamazsa `0` — sayı uydurmak, silme onayını yanlış bilgiyle vermek olurdu.
     */
    fun count(profile: ProfileId): Int = c.watch.count(profile)
}
