package dev.eytb.playback

import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId

/**
 * İzleme geçmişinin **bellekteki tek kopyası** — `ResumeStore`'un yerine geçti.
 *
 * ## Neden bellek, neden disk değil
 *
 * Oynatıcı 10 saniyede bir konum yazıyor; arayüz ise her kaydırmada ilerleme çubuğunu
 * okuyor (`watchProgressOf` bir Composable'ın içinden çağrılıyor). Arayüz diske gitseydi
 * her kaydırma bir SQLite sorgusu olurdu. Kural bu yüzden kesin:
 *
 * - **UI yalnız buradaki kopyayı okur** (disk yok),
 * - disk okuması **(a)** açılışta, **(b)** profil değişiminde, **(c)** servisin hazırlama
 *   anında yapılır,
 * - yazma **write-through**: bellek ve disk aynı anda güncellenir, yani `positionOf` yazılan
 *   değeri hemen görür (eski `ResumeStore` yalnız bellekteydi ve süreç ölünce uçuyordu).
 *
 * ## Fail-closed
 *
 * Depo okunamazsa (bozuk dosya, kilit) **boş** kabul edilir: şerit çizilmez, `positionOf` 0
 * döner. "Bilinmiyor ama göster" yok. Yazma başarısız olursa satır bellekte kalır — oynatma
 * durmaz, yalnız kalıcılık kaybolur; oynatma kararı zaten `PolicyEngine`'de (ADR-0001).
 *
 * ## Profil (ADR-0006)
 *
 * Her satır `profile` taşır ve anahtarın parçasıdır: iki kardeş birbirinin geçmişini görmez.
 * **Aktif profil burada tutulur** çünkü hem arayüz okuması hem servisin yazması tek bir
 * cevaba bakmalı; ikinci bir "hangi profil" yolu (yeniden `SharedPreferences` okumak)
 * iki kaynağın kayması demek olurdu. Aktif profili **yalnız** [hydrate] değiştirir ve onu
 * yalnız `AppContainer` çağırır (açılış, profil geçişi, profil silme).
 */
class WatchStore {

    private val lock = Any()

    /** Profil → video → satır. Değerler değişmez (`WatchRow` data class). */
    private val byProfile = HashMap<ProfileId, HashMap<VideoId, WatchRow>>()

    @Volatile
    private var journal: WatchJournal? = null

    /** Güvenilir saat (`TrustedClock`); kurulmamışsa `0`. */
    @Volatile
    private var nowMs: () -> Long = { 0L }

    @Volatile
    private var active: ProfileId = ProfileId.DEFAULT

    /**
     * **Yazma bildirimi** — arayüz türetilmiş durumunu buradan tazeler.
     *
     * Depo `HashMap` (bilinçli: okuma ucuz, kilit kısa). Ama Compose bir `HashMap`'i
     * gözleyemez, yani ilerleme bandı yazılan konumu **kendiliğinden** görmüyordu;
     * kart ancak başka bir sebeple yeniden çizilince tazeleniyordu (denetim
     * `feed-cards.md` #3). Ters yönde abartmamak için bildirim **satır** taşıyor:
     * bir video yazılınca yalnız o kart geçersizleşir, tüm feed değil.
     *
     * `:playback` Compose'a bağlanmıyor (modül sınırı): abone `:app`'te ve state orada.
     * `null` satır = **toplu değişim** (hidratlama, profil silme, temizleme): o zaman
     * okuyucuların hepsi yeniden okumalı.
     */
    @Volatile
    private var onChanged: ((WatchRow?) -> Unit)? = null

    /** Aboneyi bağlar; `null` çözer. Tek abone yeter (`:app` bir tane kurar). */
    fun observeChanges(listener: ((WatchRow?) -> Unit)?) {
        onChanged = listener
        if (listener != null) listener(null)
    }

    /** Kilidin **dışında** çağrılmalı: abone depoyu yeniden okuyabilir. */
    private fun notifyChanged(row: WatchRow?) {
        runCatching { onChanged?.invoke(row) }
    }

    /**
     * Bağlar: depo (SQLite) ve **güvenilir saat**. `PlaybackRuntime.installWatch` çağırır.
     *
     * Defter kurulmadan çalışmak serbest: o zaman yalnız bellek vardır (testte ve henüz
     * bağlanmamış bir süreçte). Kalıcılık yokluğu bir çökme değil.
     */
    fun install(journal: WatchJournal, nowMs: () -> Long) {
        this.journal = journal
        this.nowMs = nowMs
    }

    /** Şu an arayüzün gösterdiği profil. Servis hazırlama anında bunu yakalar. */
    fun activeProfile(): ProfileId = active

    /**
     * Bir profilin satırlarını diskten belleğe alır ve o profili **aktif** yapar.
     *
     * Disk okuması burada ve **yalnız** burada: açılış, profil geçişi, profil silme.
     *
     * Bellek **tek profillik**tir (`clear()`): iki kardeşin satırları aynı anda bellekte
     * dursaydı, yanlış profilin şeridini çizen bir hata sessiz olurdu; burada olmaz —
     * okuma yeni profil hidratlanana kadar boş döner.
     */
    fun hydrate(profile: ProfileId) {
        val loaded = runCatching { journal?.rows().orEmpty() }
            .onFailure { /* fail-closed: bozuk depo = boş geçmiş */ }
            .getOrDefault(emptyList())
        synchronized(lock) {
            byProfile.clear()
            for (row in loaded) {
                byProfile.getOrPut(row.profile) { HashMap() }[row.video] = row
            }
            active = profile
        }
        notifyChanged(null)
    }

    /** Aktif profildeki videonun konumu; yoksa `0` (fail-closed). */
    fun positionOf(video: VideoId): Long = positionOf(active, video)

    /**
     * Videonun bırakıldığı yer. **Bitmiş satır 0 döner**: bitmiş videoya dokunmak onu
     * baştan başlatır (ticket 12 açık sorusu 4 — öneri kabul edildi), son kareye
     * düşürmek videoyu anında bitirirdi.
     *
     * Okuma da **politikadan** geçiyor ([PlaybackResumePolicy.resumeStart]): 300 ms'lik bir
     * bakış, ya da bu politikadan önce yazılmış "bitmeye 2 saniye kala" satırı 0 döner.
     * Yazma ve okuma aynı sözleşmeyi paylaşmazsa okunan değer yazılanı yalanlar
     * (`player-core.md` #6).
     */
    fun positionOf(profile: ProfileId, video: VideoId): Long = synchronized(lock) {
        val row = byProfile[profile]?.get(video) ?: return 0L
        if (row.isFinished) 0L else PlaybackResumePolicy.resumeStart(row.positionMs, row.durationMs)
    }

    fun row(video: VideoId): WatchRow? = row(active, video)

    fun row(profile: ProfileId, video: VideoId): WatchRow? = synchronized(lock) {
        byProfile[profile]?.get(video)
    }

    /** Aktif profilin bütün satırları — **süzülmemiş** (filtre: [continueWatching]). */
    fun rows(): List<WatchRow> = rows(active)

    fun rows(profile: ProfileId): List<WatchRow> = synchronized(lock) {
        byProfile[profile]?.values?.toList().orEmpty()
    }

    /** Diskteki satır sayısı (silme onayı için; profil aktif olmak zorunda değil). */
    fun count(profile: ProfileId): Int =
        runCatching { journal?.count(profile) ?: rows(profile).size }.getOrDefault(0)

    /**
     * Konumu **ve** künyeyi tek satırda yazar (tek `INSERT`).
     *
     * `durationMs = 0` (canlı yayın, henüz çözülmemiş akış) satırı geçmişte tutar ama şeride
     * sokmaz: kural süre bilinmeden karar veremez.
     *
     * **Süre korunur** (denetim `library.md` #3): yeni `durationMs` 0/negatifse satırdaki
     * ölçü **silinmez**. Yazan taraf "bilinmiyor"u 0 ile temsil ediyor; 0'ı olduğu gibi
     * yazmak, gerçek bir oynatmadan gelmiş süreyi ezip satırı "Devam et"ten düşürüyordu
     * (kopya: Flow `ViewHistory.kt:224-236` — *"taking that 0 would erase the length a real
     * playback save had recorded"*). Konum da korunan süreye kırpılır.
     */
    fun record(
        profile: ProfileId,
        video: VideoId,
        channel: ChannelId,
        title: String,
        durationMs: Long,
        positionMs: Long,
    ): WatchRow {
        val row = synchronized(lock) {
            val existing = byProfile[profile]?.get(video)
            val resolvedDuration =
                durationMs.takeIf { it > 0L }
                    ?: existing?.durationMs?.takeIf { it > 0L }
                    ?: 0L
            val written = WatchRow(
                profile = profile,
                video = video,
                channel = channel,
                title = title,
                durationMs = resolvedDuration,
                positionMs = positionMs.coerceAtLeast(0L),
                updatedAtMs = nowMs(),
            ).clamped()
            byProfile.getOrPut(profile) { HashMap() }[video] = written
            written
        }
        runCatching { journal?.write(row) }
        notifyChanged(row)
        return row
    }

    /**
     * Video bitti: satır **silinmez**, konumu süreye çekilir.
     *
     * Böylece tek gerçek kalır (konum) ve şerit kuralı (`≤ %90`) satırı kendiliğinden
     * düşürür — ayrı bir `finished` bayrağı konumla çelişebilirdi.
     */
    fun markFinished(profile: ProfileId, video: VideoId) {
        val updated = synchronized(lock) {
            val map = byProfile[profile] ?: return
            val row = map[video] ?: return
            val finished = row.copy(positionMs = row.durationMs, updatedAtMs = nowMs())
            map[video] = finished
            finished
        }
        runCatching { journal?.write(updated) }
        notifyChanged(updated)
    }

    /** Profil silindi: satırlar diskten **ve** bellekten gider (ADR-0006). */
    fun deleteProfile(profile: ProfileId) {
        synchronized(lock) { byProfile.remove(profile) }
        runCatching { journal?.deleteProfile(profile) }
        notifyChanged(null)
    }

    /**
     * **Tek satır** silme (ticket 20 — kaydır ya da uzun bas).
     *
     * Diskten de siliniyor: yalnız bellekten silinseydi satır uygulama yeniden açıldığında
     * geri gelirdi — "sildim" diyen çocuğa yalan söylemek. Bölümler ayrık olduğu için
     * silinen satır iki listeden de düşer.
     *
     * Oynatmayı etkilemez: oynatma kararı `PolicyEngine`'de, satır yalnız konum taşıyor.
     */
    fun delete(profile: ProfileId, video: VideoId) {
        synchronized(lock) { byProfile[profile]?.remove(video) }
        runCatching { journal?.delete(profile, video) }
        notifyChanged(null)
    }

    fun delete(video: VideoId) = delete(active, video)

    /**
     * **Geçmişi temizle** — yalnız verilen profilin satırları.
     *
     * Üç şey **bilinçli olarak** yapılmıyor:
     * - bütçe defterine dokunulmuyor (ayrı depo: `BudgetJournal`);
     * - kardeş profilin satırları silinmiyor (ADR-0006: "sildim ama kardeşiminki de gitti");
     * - `active` değişmiyor (temizlemek "kim izliyor" sorusunu değiştirmez).
     */
    fun clear(profile: ProfileId) {
        synchronized(lock) { byProfile.remove(profile) }
        runCatching { journal?.clear(profile) }
        notifyChanged(null)
    }

    fun clear() = clear(active)

    /**
     * **Geri al** — silinen satırı *olduğu gibi* geri yazar (geri al şeridi, ticket 20).
     *
     * `record` kullanılmıyor: o `updatedAtMs`'i "şimdi" yapardı, yani geri alınan satır
     * listede en üste fırlardı. Geri alma **geri almaktır**, yeniden izleme değil.
     */
    fun restore(row: WatchRow) {
        val written = synchronized(lock) {
            val existing = byProfile[row.profile]?.get(row.video)
            // **Yeni satır ezilmez** (denetim `library.md` #4): silme ile "geri al" arasında
            // oynatma yeni bir konum yazmış olabilir. Koşulsuz yazmak çocuğun o arada
            // ürettiği ilerlemeyi siler — geri alınan **daha yeni** satırın geri gitmesi
            // demek. Eşitlikte de yazılmıyor: aynı damga "aynı an" demek, ikinci yazım
            // konumu ileri geri oynatmanın anlamı yok.
            //
            // Kopya: Flow (GPL-3.0) `WatchHistoryDao.kt:16-21` `@Insert(onConflict =
            // OnConflictStrategy.IGNORE)` — *"Uses IGNORE so that actual watch-progress
            // records already in the DB are never overwritten by imported stubs"*.
            if (existing != null && existing.updatedAtMs >= row.updatedAtMs) return
            byProfile.getOrPut(row.profile) { HashMap() }[row.video] = row
            true
        }
        if (written) {
            runCatching { journal?.write(row) }
            notifyChanged(row)
        }
    }
}
