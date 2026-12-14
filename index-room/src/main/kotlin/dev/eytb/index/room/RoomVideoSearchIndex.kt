package dev.eytb.index.room

import dev.eytb.gate.VideoSummary
import dev.eytb.index.IndexState
import dev.eytb.index.TurkishFold
import dev.eytb.index.VideoSearchIndex
import dev.eytb.index.backfill.BackfillJournal
import dev.eytb.index.backfill.BackfillProgress
import dev.eytb.index.backfill.BackfillRules
import dev.eytb.index.backfill.BackfillState
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId

/**
 * [VideoSearchIndex]'in Room implementasyonu — arama ve kapı haritası.
 *
 * Şema ve gerekçeler: `docs/research/ticket-06-local-index.md` §3, §6, §7, §8.
 *
 * ## Değişmezler
 *
 * 1. **Arama yalnız katlanmış sütun üzerinden.** Sorgu, indekslenen metinle **aynı**
 *    fonksiyondan ([TurkishFold]) geçer; FTS ifadesi tek bir bağlı parametredir.
 * 2. **Allowlist dışı içerik depoda yok.** Kanal allowlist'ten çıkarıldığında videoları
 *    silinir; `WHERE removed_at IS NULL` gibi bir filtreye güvenilmez (rapor §6.2).
 * 3. **İzlenmeyen/çıkarılmış kanal için yazma yok.** [upsert] kanal satırı yoksa veya
 *    tombstone ise hiçbir şey yazmaz: böylece bir hata "allowlist dışı kanalın videoları
 *    aramada görünür" hâline dönüşemez.
 * 4. **`owner_verified` yalnızca oynatıcı yanıtından.** Kanaldan listelenen satır
 *    `verified = false` kalır ve kapının hızlı-ret yolunu kullanamaz ([Ownership]).
 */
class RoomVideoSearchIndex(
    private val db: EytbIndexDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() / 1000 },
) : VideoSearchIndex, BackfillJournal {

    private val dao: IndexDao = db.indexDao()

    /**
     * Kanal adı tazelemesi (ticket 47): `track()` bir **yeniden adlandırma** gördüğünde
     * videoların katlanmış adını da çeker. Tek yazma yolu [ChannelNameRefresh];
     * `track()` başka hiçbir yerde ad yazmıyor.
     */
    private val channelNameRefresh = ChannelNameRefresh { channelId, folded ->
        dao.renameChannelFolded(channelId, folded)
    }

    /**
     * Çok adımlı okuma/yazmanın **tek penceresi** ([AtomicUnit]).
     *
     * `load()` iki sorgu (kanal satırı + satır sayısı), `save()` oku-değiştir-yaz, `status()`
     * dört sayım yapıyor. Bunlar ayrı koşarsa araya düşen bir yazma tutarsız çift üretir:
     * "500 video indekslendi" diyen bir sayaç, 480 satırlık depoyla birlikte görünür.
     */
    private val atomic = AtomicUnit { block -> db.runInTransaction(java.lang.Runnable { block() }) }

    // --- VideoSearchIndex ---------------------------------------------------

    /**
     * Yerel arama. Boş/anlamsız sorguda **sorgu çalıştırılmaz** (boş `MATCH` SQLite'ta
     * hata verir) ve boş liste döner; ekran bu durumda "son videolar" gösterir.
     */
    override fun search(query: String, limit: Int): List<VideoSummary> {
        val matchQuery = searchMatchQuery(query) ?: return emptyList()
        val safeLimit = limit.coerceIn(1, MAX_SEARCH_LIMIT)
        return dao.search(matchQuery, safeLimit).map { it.toSummary() }
    }

    /**
     * **Ret yönünde** yetkili sahip sorgusu; `null` = "izin var" değil, "bilinmiyor".
     * Ayrıntı ve gerekçe: [Ownership].
     */
    override fun verifiedChannelOf(video: VideoId): ChannelId? =
        dao.verifiedChannelOf(video.value)?.let { ChannelId(it) }

    /** Kapının kullanacağı zengin biçim: `null` yerine açık [Ownership.Unknown]. */
    fun ownershipOf(video: VideoId): Ownership =
        when (val channel = verifiedChannelOf(video)) {
            null -> Ownership.Unknown
            else -> Ownership.Verified(channel)
        }

    /**
     * Videoları indeksler. Idempotent: var olan `video_id` atlanır (`INSERT OR IGNORE`).
     *
     * @param verified `true` **yalnızca** kanal kimliği oynatma yanıtından geldiyse
     *   (`streams().channelId`). Kanal listesinden gelen yazma `false` olmalı — hızlı-ret
     *   yolu hatalı atıfla *yanlış ret* üretmesin (rapor §7.2).
     */
    override fun upsert(channel: ChannelId, videos: List<VideoSummary>, verified: Boolean) {
        if (videos.isEmpty()) return

        db.runInTransaction {
            val row = dao.channel(channel.value)
            // İzlenmeyen ya da çıkarılmış kanal: yazma yok. Sessiz bir "başarı" değil,
            // bilinçli bir ret: allowlist dışı kanalın videoları aramada görünmemeli.
            if (row == null || row.removedAt != null) return@runInTransaction

            val now = clock()
            val entities = videos
                // Aynı sayfada tekrar eden kimlik (sabitlenmiş video) tekilleştirilir.
                .distinctBy { it.videoId.value }
                // Sayfa kanalı ile öğenin iddia ettiği kanal çelişiyorsa öğe **yazılmaz**.
                // Yanlış atıf, aramanın "hepsi allowlist'teki kanallardan" sözünü bozar;
                // öğe kendi kanalı yürününce zaten indekslenecek.
                .filter { it.channelId == channel }
                .map { it.toEntity(channel, channelName = row.name, verified = verified, now = now) }

            if (entities.isEmpty()) return@runInTransaction

            // Dönen -1'ler yazılmayan (zaten var olan) satırlar: yalnız onların
            // `owner_verified` bayrağı güncellenir, böylece FTS trigger'ı boşuna çalışmaz.
            val rowIds = dao.insertVideos(entities)

            if (verified) {
                val alreadyThere = rowIds.mapIndexedNotNull { index, id ->
                    if (id == -1L) entities[index].videoId else null
                }
                if (alreadyThere.isNotEmpty()) dao.markVerified(alreadyThere)
            }
        }
    }

    /**
     * Kanal **kanal allowlist**'ten çıktı: satırları **silinir** (türetilmiş veri),
     * kanal satırı tombstone olarak kalır. Tek işlem.
     *
     * Silmek, filtrelemekten farklı olarak unutulamaz: satır yoksa sonuç da yok
     * (ADR-0001 "kapıyı atlayan yol bir bug'dır"; rapor §6.2).
     */
    override fun removeChannel(channel: ChannelId) {
        val now = clock()
        db.runInTransaction {
            dao.deleteVideosOf(channel.value) // FTS senkron trigger'ları indeksi de boşaltır
            dao.markRemoved(channel.value, now)
        }
    }

    /**
     * Kanalın indeks durumu.
     *
     * `MISSING` hem "hiç indekslenmedi" hem "allowlist'ten çıkarıldı" için döner:
     * ikisinde de aramada o kanaldan video yok.
     */
    override fun state(channel: ChannelId): IndexState =
        indexStateOf(dao.indexStateName(channel.value))

    // --- arka plan doldurma (BackfillJournal + yazma) -----------------------

    /**
     * Kanalı izlemeye alır (ebeveyn kanal eklediğinde) ve ilerlemeyi döner.
     *
     * Idempotent. Tombstone bir kanal yeniden eklenirse **canlandırılır**: `removed_at`
     * temizlenir, durum `pending`'e döner ve imleç atılır — çünkü çıkarılırken videoları
     * silinmişti, ilk sayfadan yürünmesi gerekir.
     *
     * **Ad değiştiyse** o kanalın videolarının katlanmış adı da tazelenir (ticket 47):
     * `INSERT OR IGNORE` var olan satırları güncellemediği için, ad değişimi aksi hâlde
     * aramada hiç görünmezdi. Tek transaction; ayrıntı [ChannelNameRefresh].
     *
     * @param target plan derinliği; [BackfillRules.depth] ile 1..2000 aralığına sıkışır.
     */
    fun track(
        channel: ChannelId,
        name: String,
        avatarUrl: String? = null,
        handle: String? = null,
        target: Int = BackfillRules.DEFAULT_DEPTH,
    ): BackfillProgress {
        val now = clock()
        val depth = BackfillRules.depth(target)
        val existing = dao.channel(channel.value)

        if (existing == null) {
            dao.insertChannel(
                ChannelEntity(
                    channelId = channel.value,
                    name = name,
                    avatarUrl = avatarUrl,
                    handle = handle,
                    addedAt = now,
                    removedAt = null,
                    indexState = BackfillState.PENDING.stored,
                    indexTarget = depth,
                    indexedCount = 0,
                    indexCursor = null,
                    indexCursorAt = null,
                    indexStartedAt = null,
                    indexError = null,
                    indexAttempts = 0,
                    lastRefreshAt = null,
                    lastSuccessAt = null,
                    indexLastSeenId = null,
                    indexNewestId = null,
                    indexSweptPages = 0,
                    indexDegraded = false,
                ),
            )
            return load(channel) ?: error("kanal yazılamadı: ${channel.value}")
        }

        val revived = if (existing.removedAt == null) {
            existing
        } else {
            existing.copy(
                removedAt = null,
                indexState = BackfillState.PENDING.stored,
                indexedCount = 0,
                indexCursor = null,
                indexCursorAt = null,
                indexError = null,
                indexAttempts = 0,
                lastRefreshAt = null,
                // Videoları silinmişti: duvar ve sayfa sayacı da sıfırlanır. Yoksa "300
                // videoya kadar gördüm" iddiası, elinde tek satır yokken dururdu.
                indexLastSeenId = null,
                indexNewestId = null,
                indexSweptPages = 0,
                indexDegraded = false,
            )
        }

        // Derinlik artırıldıysa hazır kanal yeniden doldurulur ("daha eskisini indeksle").
        val needsMore = revived.indexState == BackfillState.READY.stored &&
            revived.indexedCount < depth

        val updated = revived.copy(
            name = name,
            avatarUrl = avatarUrl ?: revived.avatarUrl,
            handle = handle ?: revived.handle,
            indexTarget = depth,
            indexState = if (needsMore) BackfillState.PENDING.stored else revived.indexState,
            indexCursor = if (needsMore) null else revived.indexCursor,
            indexCursorAt = if (needsMore) null else revived.indexCursorAt,
        )

        // **Tek transaction**: kanal satırının adı ile videoların katlanmış adı birlikte
        // değişiyor. Ayrı yazılsalardı bir çökme arada kalır ve tam da bu ticket'ın
        // düzelttiği durum doğardı (ad yeni, videolar eski).
        db.runInTransaction {
            dao.updateChannel(updated)
            channelNameRefresh.apply(channel, previousName = existing.name, newName = name)
        }

        return load(channel) ?: error("kanal okunamadı: ${channel.value}")
    }

    /** "İndeks boş" ile "sonuç yok" ayrımı + "indeksleniyor · N video" (rapor §5.3). */
    fun status(): IndexStatus = atomic.run {
        IndexStatus(
            videoCount = dao.videoCount(),
            trackedChannels = dao.trackedChannelCount(),
            preparingChannels = dao.preparingChannelCount(),
            // "Tamam mı?" sorusunun tek cevabı: hedef derinliğine ulaşmayan kanal kaldı mı?
            incompleteChannels = dao.incompleteChannelCount(),
        )
    }

    /**
     * Ebeveyn ekranının **tarama satırları** (ticket 29) — kanal başına ilerleme.
     *
     * `running` **depodan değil bellekten** gelir: "şu anda tarıyor" bilgisi süreçle
     * birlikte doğar ve ölür, doğru olan da bu (ölü süreçten kalan bir "tarıyor" bayrağı
     * yalan olurdu).
     */
    fun sweeps(running: Set<ChannelId> = emptySet()): List<ChannelSweep> {
        val runningIds = running.mapTo(HashSet()) { it.value }
        return dao.sweepRows().map { it.toSweep(it.channelId in runningIds) }
    }

    /** Bu `videoId`'lerden indekste zaten olanlar — sayfa başına tek sorgu. */
    fun knownAmong(videoIds: List<String>): Set<String> =
        if (videoIds.isEmpty()) emptySet() else dao.knownAmong(videoIds).toSet()

    /**
     * **Tüm indeksi boşaltır** — kanal satırları ve videolar; tek işlemde.
     *
     * Sildiği şey **türetilmiş veri**: kanal allowlist'i burada değil (`:policy`).
     * Yeniden doldurmak için sürücünün bir geçiş yapması yeterli. Debug köprüsü
     * "indeks 0 → N" kanıtını tekrar edilebilir kılmak için çağırıyor; üründe çağıran yok.
     */
    fun forgetAll() {
        db.runInTransaction {
            dao.deleteAllVideos() // FTS trigger'ları arama indeksini de boşaltır
            dao.deleteAllChannels()
        }
    }

    /**
     * Doldurmanın yazma yolu: **idempotent**, `owner_verified` daima `false`.
     *
     * Kanaldan listelenen satır teyitli değildir; teyit ilk oynatmada kazanılır
     * (rapor §7.2). Yazılan satır sayısı döner.
     */
    fun store(channel: ChannelId, items: List<VideoSummary>): Int {
        if (items.isEmpty()) return 0
        var inserted = 0
        val now = clock()

        db.runInTransaction {
            val row = dao.channel(channel.value)
            if (row == null || row.removedAt != null) return@runInTransaction

            val entities = items
                .asSequence()
                .filter { it.channelId == channel } // bkz. upsert: yanlış atıf yazılmaz
                .filter { it.videoId.value.isNotBlank() }
                .distinctBy { it.videoId.value }
                .map { it.toEntity(channel, channelName = row.name, verified = false, now = now) }
                .toList()

            if (entities.isNotEmpty()) {
                inserted = dao.insertVideos(entities).count { it != -1L }
            }
        }
        return inserted
    }

    // --- BackfillJournal ----------------------------------------------------

    /**
     * Kayıtlı ilerleme; kanal izlenmiyorsa `null` (indekslenecek bir şey yok).
     *
     * `indexedCount` depodaki gerçek satır sayısından okunur: sayaç kayarsa kendini onarır.
     */
    override fun load(channel: ChannelId): BackfillProgress? = atomic.run {
        val row = dao.channel(channel.value) ?: return@run null
        row.toProgress(dao.videoCountOf(channel.value))
    }

    override fun save(progress: BackfillProgress) {
        // Oku-değiştir-yaz **tek pencere**: `indexedCount` iki güncelleme arasında kaymasın.
        atomic.run {
            val row = dao.channel(progress.channel.value) ?: return@run
            dao.updateChannel(progress.applyTo(row))
        }
    }

    companion object {
        /** Tek sorguda dönecek en fazla sonuç; UI 30 kullanıyor (rapor §3). */
        const val MAX_SEARCH_LIMIT = 100

        /**
         * Kullanıcının yazdığı metni FTS4 `MATCH` ifadesine çevirir; `null` = çalıştırma.
         *
         * **Tek giriş noktası burasıdır** ve katlama/sorgu kurma fonksiyonunu ([TurkishFold])
         * çağırır: katlama + parçalama + 2 karakterden kısa parçaları atma + `tok*` üretme +
         * terimleri birleştirme kuralları tek yerde, `:data-index`'te kalır. Burada
         * yeniden uygulanmaz (iki kopya = iki farklı arama davranışı).
         *
         * **Boşluk = örtük AND, ve `AND` kullanılmıyor.** Android'in platform SQLite'ında
         * (API 36, 3.50.6) FTS4 `SQLITE_ENABLE_FTS3_PARENTHESIS` olmadan derlenmiş:
         * `AND` bir **operatör değil, aranan düz bir kelime**. Ölçüm (cihaz):
         * `MATCH 'kilic* AND ustasi*'` → **0 satır**, `MATCH 'kilic* ustasi*'` → **1 satır**.
         * Masaüstü SQLite 3.55'te `AND` çalışıyor → bu fark **platforma özgü**, JVM testiyle
         * yakalanamaz; bu yüzden sözleşme burada ve `LocalFtsIndexDeviceTest`'te ayrıca
         * kilitli. `OR`/`NOT`/`NEAR` operatör olarak çalışır, ama katlama çıktısı
         * `[a-z0-9]` + `*` olduğu için kullanıcı girdisi bu kelimeleri **terim** olarak üretir
         * (`near*`), operatör olarak değil.
         *
         * Çıktı: `tok1* tok2* tok3*` — boşlukla ayrılmış, her biri zorunlu, önek aramalı.
         */
        fun searchMatchQuery(raw: String): String? = TurkishFold.toMatchQuery(raw)
    }
}
