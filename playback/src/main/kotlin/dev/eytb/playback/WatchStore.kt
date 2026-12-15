package dev.eytb.playback

import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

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
 * - yazma **write-through**: bellek hemen güncellenir (yani `positionOf` yazılan değeri
 *   anında görür), disk yazması sıralı bir yürütücüye verilir ([persist]) — çağıran thread
 *   (oynatma servisinde ana thread) `INSERT`/`fsync` beklemez; kenar yolları
 *   ([flush]) son yazmanın diske düştüğünü garantiler.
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

    /**
     * **Yazma yürütücüsü** — sözleşme: tek iş parçacıklı, sıralı.
     *
     * Neden var: `record()` on saniyede bir **ana iş parçacığından** çağrılıyor
     * (`PlaybackService.recordResume`), ve `journal.write` bir `INSERT` + `fsync` demek
     * (`SqliteWatchJournal`, autocommit). 16 ms'lik kare bütçesinin tamamını yiyebilecek
     * bu iş artık çağıranın thread'inde değil, burada koşuyor. Desen kopyalanmadı ama
     * gerekçe aynı: NewPipe `HistoryRecordManager.kt:281-289` de yazmayı açıkça
     * `Dispatchers.IO`'ya veriyor.
     *
     * **Sıra korunur**, çünkü yürütücü tek iş parçacıklı: `record` A, `record` B, `delete`
     * bu sırayla koşar. Paralel olsaydı bir silme, kuyrukta ondan önce duran bir yazmadan
     * sonra diske düşer ve silinen satır **geri gelirdi**.
     *
     * Varsayılan **çağıran thread** (`DIRECT`): testler ve henüz bağlanmamış bir süreç
     * (yürütücü yok) determinist kalsın. `:app` bunu tek iş parçacıklı disk yürütücüsüyle
     * değiştirir (`PlaybackRuntime.installWatch`).
     */
    @Volatile
    private var writer: Executor = DIRECT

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
    fun install(
        journal: WatchJournal,
        nowMs: () -> Long,
        writer: Executor = DIRECT,
    ) {
        this.journal = journal
        this.nowMs = nowMs
        this.writer = writer
    }

    /**
     * **Kuyruktaki yazmaları bekler** — durdurma, arka plan, kilit kenarları.
     *
     * Sıra korunuyor ama *bekleme* ayrı bir soru: kuyruğa alınmış son konum, süreç
     * ölmeden önce diske düşmezse "kaldığım yer" bir önceki on saniyeye geri döner.
     * Bu yüzden kenar yolları yazdıktan sonra burayı çağırıyor. Bekleme **sınırlı**: disk
     * yavaşsa oynatmayı kilitlemek, kaybetmekten daha büyük bir sorun olurdu.
     *
     * `false` = süre doldu (yazma hâlâ sırada). Fırlatmaz.
     */
    fun flush(timeoutMs: Long = FLUSH_TIMEOUT_MS): Boolean {
        val latch = CountDownLatch(1)
        val queued = runCatching { writer.execute { latch.countDown() } }.isSuccess
        if (!queued) {
            latch.countDown()
        }
        return runCatching { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)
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
        val loaded = runCatching { readAllPages(profile) }
            .onFailure { /* fail-closed: bozuk depo = boş geçmiş */ }
            .getOrDefault(emptyList())
        synchronized(lock) {
            byProfile.clear()
            for (row in loaded) {
                // Savunmacı süzgeç: sözleşme profili süzer, ama sözleşmeyi bozan bir depo
                // kardeşin satırını bellege sokamasın (ADR-0006).
                if (row.profile == profile) {
                    byProfile.getOrPut(row.profile) { HashMap() }[row.video] = row
                }
            }
            active = profile
        }
        notifyChanged(null)
    }

    /**
     * Verilen profilin bütün satırlarını **keyset sayfalarıyla** okur ([WatchJournal.page]).
     *
     * Disk okuması tek profile sınırlı: kardeş profilin satırları ne sorguya girer ne
     * belleğe alınır.
     *
     * Tek `Cursor` yerine sayfa: bütün tabloyu tek sorguda okumak `CursorWindow`'u taşırır
     * ve taşma `runCatching` ile yutulduğu için kullanıcıya "geçmişim tamamen boş" olarak
     * görünür (denetim `library.md` #2). İlerlemeyen bir imleç **sonsuz döngü kurmaz**:
     * ikinci kez aynı anahtar gelirse okuma biter (bozuk uyarlama, doğru sayı uydurmaktan
     * iyidir).
     */
    private fun readAllPages(profile: ProfileId): List<WatchRow> {
        val source = journal ?: return emptyList()
        val all = ArrayList<WatchRow>()
        var after: WatchCursor? = null
        while (true) {
            val page = source.page(profile, after, WatchCursor.PAGE_SIZE)
            if (page.isEmpty()) return all
            all.addAll(page)
            if (page.size < WatchCursor.PAGE_SIZE) return all
            val last = page.last()
            val next = WatchCursor(last.updatedAtMs, last.video.value)
            if (next == after) return all
            after = next
        }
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
        persist { it.write(row) }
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
        persist { it.write(updated) }
        notifyChanged(updated)
    }

    /** Profil silindi: satırlar diskten **ve** bellekten gider (ADR-0006). */
    fun deleteProfile(profile: ProfileId) {
        synchronized(lock) { byProfile.remove(profile) }
        persist { it.deleteProfile(profile) }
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
        persist { it.delete(profile, video) }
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
        persist { it.clear(profile) }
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
            persist { it.write(row) }
            notifyChanged(row)
        }
    }

    /**
     * Disk yazmasını **yürütücüye** verir; hata yutulur ve bellekteki satır kalır.
     *
     * Çağrı **kilidin dışında** yapılır: yürütücü hemen koşarsa (testte `DIRECT`) kilitli
     * bir bölgede disk beklemek kilitlenme sırası üretirdi.
     */
    private fun persist(block: (WatchJournal) -> Unit) {
        val target = journal ?: return
        runCatching { writer.execute { runCatching { block(target) } } }
    }

    private companion object {
        /** Çağıran thread'de koşan yürütücü — test/henüz-bağlanmamış varsayılanı. */
        val DIRECT: Executor = Executor { runnable -> runnable.run() }

        /** Kenar yazmasının bekleme sınırı: yavaş disk oynatmayı kilitlemesin. */
        const val FLUSH_TIMEOUT_MS: Long = 500L
    }
}
