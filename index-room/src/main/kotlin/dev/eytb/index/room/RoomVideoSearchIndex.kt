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
                .map { it.toEntity(channel, verified, now) }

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
        dao.updateChannel(updated)
        return load(channel) ?: error("kanal okunamadı: ${channel.value}")
    }

    /** "İndeks boş" ile "sonuç yok" ayrımı + "indeksleniyor · N video" (rapor §5.3). */
    fun status(): IndexStatus = IndexStatus(
        videoCount = dao.videoCount(),
        trackedChannels = dao.trackedChannelCount(),
        preparingChannels = dao.preparingChannelCount(),
    )

    /** Bu `videoId`'lerden indekste zaten olanlar — sayfa başına tek sorgu. */
    fun knownAmong(videoIds: List<String>): Set<String> =
        if (videoIds.isEmpty()) emptySet() else dao.knownAmong(videoIds).toSet()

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
                .map { it.toEntity(channel, verified = false, now = now) }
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
    override fun load(channel: ChannelId): BackfillProgress? {
        val row = dao.channel(channel.value) ?: return null
        return row.toProgress(dao.videoCountOf(channel.value))
    }

    override fun save(progress: BackfillProgress) {
        val row = dao.channel(progress.channel.value) ?: return
        dao.updateChannel(progress.applyTo(row))
    }

    companion object {
        /** Tek sorguda dönecek en fazla sonuç; UI 30 kullanıyor (rapor §3). */
        const val MAX_SEARCH_LIMIT = 100

        /**
         * `TurkishFold.toMatchQuery` iki terimi `" AND "` ile bağlıyor (data-index'in sözleşmesi).
         * `:data-index` bu modüle ait değil; ayrıştırma burada, **FTS4 gerçeğine** göre yapılıyor.
         */
        private const val FOLD_TOKEN_SEPARATOR = " AND "

        /**
         * Kullanıcının yazdığı metni FTS4 `MATCH` ifadesine çevirir; `null` = çalıştırma.
         *
         * **Tek giriş noktası burasıdır** ve katlama fonksiyonunu ([TurkishFold]) çağırır:
         * katlama + parçalama + 2 karakterden kısa parçaları atma + `tok*` üretme kuralları
         * `:data-index`'te kalır (tek kaynak).
         *
         * **Neden `AND` yerine boşluk (örtük AND):** Android'in platform SQLite'ında
         * (API 36, 3.50.6) FTS4 **standart** sorgu sözdizimi kullanılıyor ve burada `AND`
         * bir **operatör değil**: terim sayılıyor. `MATCH 'kilic* AND ustasi*'` → **0 satır**,
         * `MATCH 'kilic* ustasi*'` → **1 satır** (cihazda ölçüldü, `verify.sql` §6 ve
         * `LocalFtsIndexDeviceTest`). Masaüstü SQLite 3.55'te `AND` çalışıyor — yani bu
         * fark platforma özgü ve JVM testiyle yakalanamaz. `OR`/`NOT`/`NEAR` ise operatör
         * olarak çalışır, ama katlama çıktısı `[a-z0-9]` + `*` olduğu için kullanıcı girdisi
         * bu kelimeleri terim olarak üretir (`near*`), operatör olarak değil.
         *
         * Çıktı böylece `tok1* tok2* tok3*` biçimindedir: boşlukla ayrılmış terimler,
         * her biri zorunlu (örtük AND) ve önek aramalı.
         */
        fun searchMatchQuery(raw: String): String? =
            TurkishFold.toMatchQuery(raw)
                ?.split(FOLD_TOKEN_SEPARATOR)
                ?.joinToString(" ")
    }
}
