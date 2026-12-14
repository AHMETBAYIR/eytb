package dev.eytb.index.room

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

/** Arama sonucu satırı — FTS isabetinden gelen, gösterim için gereken en az alan. */data class SearchRow(
    @ColumnInfo(name = "video_id")
    val videoId: String,
    @ColumnInfo(name = "channel_id")
    val channelId: String,
    val title: String,
    @ColumnInfo(name = "duration_s")
    val durationSeconds: Long?,
    @ColumnInfo(name = "thumbnail_url")
    val thumbnailUrl: String?,
    @ColumnInfo(name = "is_short")
    val isShort: Boolean?,
    /** Epoch saniye; `NULL` = kaynak tarih vermedi. */
    @ColumnInfo(name = "uploaded_at")
    val uploadedAt: Long? = null,
)

/**
 * Bir kanalın tarama durumu — ebeveyn ekranının "120/500 indeksleniyor" satırı.
 *
 * Yalnız **izlenen** (tombstone olmayan) kanallar döner. Sayılar depodan, metinlerden
 * (`index_state`) bağımsız okunur; arayüz durum metnine hiç bakmaz.
 */
data class ChannelSweepRow(
    @ColumnInfo(name = "channel_id") val channelId: String,
    val name: String,
    @ColumnInfo(name = "index_state") val indexState: String,
    @ColumnInfo(name = "indexed_count") val indexedCount: Int,
    @ColumnInfo(name = "index_target") val indexTarget: Int,
    @ColumnInfo(name = "index_last_seen_id") val lastSeenVideoId: String?,
    @ColumnInfo(name = "index_newest_id") val newestVideoId: String?,
    @ColumnInfo(name = "index_swept_pages") val sweptPages: Int,
    @ColumnInfo(name = "index_degraded") val degraded: Boolean,
    @ColumnInfo(name = "last_refresh_at") val lastSweepAt: Long?,
    @ColumnInfo(name = "index_error") val error: String?,
)

/**
 * İndeksin tek SQL yüzeyi.
 *
 * Yazma yolu **daima `video` tablosundan** geçer; `video_fts`'e doğrudan yazılmaz —
 * Room'un harici-içerik senkron trigger'ları indeksi kendisi günceller.
 *
 * `ON CONFLICT … DO UPDATE` **kullanılmıyor**: upsert sözdizimi SQLite **3.24.0**
 * (2018) ile geldi, API 26 ise **3.18.2** taşıyor (rapor §1.1b) → minSdk 26'da
 * sözdizimi hatası olurdu. Idempotens `INSERT OR IGNORE` ile sağlanıyor; bu komut
 * her API seviyesinde var.
 */
@Dao
interface IndexDao {

    /**
     * **kanal allowlist** içindeki videolarda yerel arama.
     *
     * `:matchQuery` mutlaka [dev.eytb.index.TurkishFold.toMatchQuery]'den geçmiş olmalı:
     * katlama çıktısı yalnızca `[a-z0-9 ]` içerdiği için FTS operatörleri (`*`, `"`,
     * `NEAR`, `OR`, `-`) kullanıcı girdisinden **yapısal olarak** sızamaz.
     * Değer ayrıca bağlı parametre (`:matchQuery`) — SQL enjeksiyonu da mümkün değil.
     *
     * Filtre yok, JOIN yok, "removed_at IS NULL" yok: allowlist dışı kanalın videoları
     * zaten silinmiş durumda (rapor §6.2 — filtre, kapıyı atlamayı kolaylaştırırdı).
     */
    @Query(
        """
        SELECT v.video_id, v.channel_id, v.title, v.duration_s, v.thumbnail_url, v.is_short,
               v.uploaded_at
        FROM video_fts
        JOIN video AS v ON v.id = video_fts.rowid
        WHERE video_fts MATCH :matchQuery
        ORDER BY v.uploaded_at DESC, v.id DESC
        LIMIT :limit
        """,
    )
    fun search(matchQuery: String, limit: Int): List<SearchRow>

    /**
     * **Arama ekranı**'nın sorgusu (ticket 26): aynı arama, ama sonuç kümesi **aktif
     * profilin allowlist'i** ile sınırlı.
     *
     * Neden [search] yerine bu: indeks kanal başına değil *cihaz* başına tektir; iki
     * profilin allowlist'i farklıdır (ADR-0006). Süzme **SQL'de** yapılıyor, Kotlin'de
     * değil — `results.filter { }` satırı bir gün silinirse sonuç sessizce allowlist
     * dışına taşardı; `WHERE` cümlesi silinirse sorgu **hiç satır** döndürmez (fail-closed).
     *
     * `:channelIds` **boş olamaz** (SQLite'ta `x IN ()` sözdizimi hatasıdır): boş allowlist
     * çağrılmadan önce `VideoSearch` tarafından `NoChannels` durumuna çevrilir.
     *
     * `:limit` kesme sınırının **kendisidir**, `limit + 1` değil: bir fazlasını istemek
     * çağıranın işi (`VideoSearch`, kesmeyi görebilmek için). SQL tek sınır tanır.
     *
     * `:matchQuery` [dev.eytb.index.TurkishFold.toMatchQuery]'den geçmiş olmalı — [search]
     * ile aynı sözleşme (yalnız `[a-z0-9]` + `*`, bağlı parametre, `AND` yok).
     *
     * **Sütun adı yazılmıyor** (`WHERE video_fts MATCH …`): `MATCH` tablonun **bütün**
     * sütunlarını arar, yani başlık (`title_folded`) *ve* kanal adı
     * (`channel_name_folded`) eşleşmesi yeter. Kanal adıyla arama bu yüzden SQL'de
     * ikinci bir sorgu değil, aynı `MATCH`'in ikinci sütunu (`search.md` #5).
     */
    @Query(
        """
        SELECT v.video_id, v.channel_id, v.title, v.duration_s, v.thumbnail_url, v.is_short,
               v.uploaded_at
        FROM video_fts
        JOIN video AS v ON v.id = video_fts.rowid
        WHERE video_fts MATCH :matchQuery AND v.channel_id IN (:channelIds)
        ORDER BY v.uploaded_at DESC, v.id DESC
        LIMIT :limit
        """,
    )
    fun searchScoped(matchQuery: String, channelIds: List<String>, limit: Int): List<SearchRow>
    /**
     * Kapının **isteksiz ret** yolu: sahip oynatma yanıtıyla teyit edilmişse kanal kimliği.
     *
     * Yalnız `owner_verified = 1` satırlar döner; kanal listesinden yazılmış (teyitsiz)
     * bir satır buradan **görünmez**, çünkü hatalı atıf hızlı-ret yolunda *yanlış ret*
     * üretirdi (rapor §7.2).
     */
    @Query("SELECT channel_id FROM video WHERE video_id = :videoId AND owner_verified = 1 LIMIT 1")
    fun verifiedChannelOf(videoId: String): String?

    /**
     * **Akış havuzu** (ticket 35): allowlist'teki kanalların indekslenmiş bütün videoları,
     * yeniden eskiye. Sıralama kararı burada **verilmiyor**: bu sorgu "aday havuzu"
     * döndürür, sıra yenilik eksenindedir ([dev.eytb.index.feed.OfflineRanker] bunu
     * kendi kurallarıyla yeniden sıralar — ölçülebilir olsun diye tek yerde).
     *
     * Neden `searchScoped`'un kardeşi: aynı iki güvence — `channel_id IN (:channelIds)`
     * ve **sınır yok** (sessiz kesme yasağı, ticket 29: cihazdaki izinli havuzun tamamı).
     * `LIMIT` bilinçli olarak yok: `x IN ()` gibi boş liste çağrılmadan önce elenir.
     *
     * `uploaded_at` `NULL` olanlar sonda: tarihli satırlar kendi aralarında yeniden eskiye
     * sıralanır, tarihsizler sona kalır (uydurma tarih yok — ticket 22).
     */
    @Query(
        """
        SELECT v.video_id, v.channel_id, v.title, v.duration_s, v.thumbnail_url, v.is_short,
               v.uploaded_at
        FROM video AS v
        WHERE v.channel_id IN (:channelIds)
        ORDER BY v.uploaded_at IS NULL, v.uploaded_at DESC, v.id DESC
        """,
    )
    fun feedPool(channelIds: List<String>): List<SearchRow>

    /** Aynı sayfada daha önce indekslenmiş satırları tek sorguda bulur (durdurma kuralı). */
    @Query("SELECT video_id FROM video WHERE video_id IN (:videoIds)")
    fun knownAmong(videoIds: List<String>): List<String>

    /**
     * Idempotent toplu yazma. Var olan `video_id` sessizce atlanır (`INSERT OR IGNORE`),
     * yani aynı sayfayı iki kez indekslemek satır sayısını değiştirmez.
     *
     * `IGNORE` **her** kısıt ihlalini yutar — buna foreign key de dahil. Bu yüzden kanal
     * satırı çağrıdan önce var olmak zorunda; [RoomVideoSearchIndex.upsert] bunu açıkça
     * kontrol eder ve kanal izlenmiyorsa/çıkarılmışsa **hiç satır yazmaz**.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertVideos(rows: List<VideoEntity>): List<Long>

    /** Kapının geri yazması: sahip oynatma yanıtından öğrenildi (izin değil, olgu). */
    @Query("UPDATE video SET owner_verified = 1 WHERE video_id IN (:videoIds)")
    fun markVerified(videoIds: List<String>): Int

    /**
     * Kanal **yeniden adlandırıldı**: o kanalın videolarının katlanmış adını tazele
     * (ticket 47).
     *
     * ## `AND channel_name_folded != :folded` neden burada
     *
     * Bir tarama binlerce satıra dokunabilir; kör bir `UPDATE` her turda her satırı yazar ve
     * `video_fts` senkron trigger'larını (`AFTER UPDATE` → DELETE + INSERT) boşuna çalıştırır.
     * Eşitsizlik yüklemi **yalnız gerçekten eski** satırları günceller; dönen sayı da "kaç
     * satır yazıldı"dır (`0` = hiçbir şey değişmedi). `track()` ayrıca ad hiç değişmediyse bu
     * sorguyu **hiç** çağırmıyor — iki katmanlı kapı, tek yazma yolu.
     *
     * ## FTS tarafı neden ayrıca yazılmıyor
     *
     * `video_fts` **harici içerik** tablosu (`content = video`) ve Room'un ürettiği
     * `room_fts_content_sync_video_fts_*` trigger'ları `video` üzerindeki her `UPDATE`te
     * indeks satırını silip yeniden yazıyor. Yani bu tek sorgu **iki tarafı** da tazeliyor;
     * `video_fts`'e doğrudan yazmak (çift yazma) indeksi ikinci bir doğruluk kaynağı yapardı.
     * `video_fts`'in `channel_name_folded` sütununu da taşıması şart (v3 şeması).
     */
    @Query(
        """
        UPDATE video SET channel_name_folded = :folded
        WHERE channel_id = :channelId AND channel_name_folded != :folded
        """,
    )
    fun renameChannelFolded(channelId: String, folded: String): Int

    // --- kanal durumu -------------------------------------------------------

    @Query("SELECT * FROM channel WHERE channel_id = :channelId")
    fun channel(channelId: String): ChannelEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertChannel(row: ChannelEntity): Long

    @Update
    fun updateChannel(row: ChannelEntity)

    @Query("SELECT index_state FROM channel WHERE channel_id = :channelId")
    fun indexStateName(channelId: String): String?

    /**
     * Ebeveyn ekranının tarama satırları (ticket 29): izlenen kanallar, eklenme sırasıyla.
     *
     * Tombstone'lar (`removed_at IS NOT NULL`) **sayılmaz**: allowlist'ten çıkmış bir kanal
     * için "indeksleniyor" demek, olmayan bir işi varmış gibi göstermek olurdu.
     */
    @Query(
        """
        SELECT channel_id, name, index_state, indexed_count, index_target,
               index_last_seen_id, index_newest_id, index_swept_pages, index_degraded,
               last_refresh_at, index_error
        FROM channel
        WHERE removed_at IS NULL
        ORDER BY added_at ASC, channel_id ASC
        """,
    )
    fun sweepRows(): List<ChannelSweepRow>

    @Query("DELETE FROM video WHERE channel_id = :channelId")
    fun deleteVideosOf(channelId: String): Int

    /**
     * **İndeksi tamamen boşalt** (ticket 29 doğrulaması) — yalnız türetilmiş veri.
     *
     * Kanal allowlist'i `:policy`/SharedPreferences'ta yaşıyor; buradaki satırlar
     * yeniden üretilebilir bir önbellek. Köprü bu op'u "0'dan N'e" kanıtını tekrar
     * edilebilir kılmak için kullanıyor; üründe çağıran yok.
     */
    @Query("DELETE FROM video")
    fun deleteAllVideos(): Int

    @Query("DELETE FROM channel")
    fun deleteAllChannels(): Int

    @Query(
        """
        UPDATE channel
        SET removed_at = :removedAt, index_state = 'removed',
            index_cursor = NULL, index_cursor_at = NULL
        WHERE channel_id = :channelId
        """,
    )
    fun markRemoved(channelId: String, removedAt: Long): Int

    // --- "indeks boş" ile "sonuç yok" ayrımı (rapor §5.3) -------------------

    @Query("SELECT COUNT(*) FROM video")
    fun videoCount(): Int

    @Query("SELECT COUNT(*) FROM video WHERE channel_id = :channelId")
    fun videoCountOf(channelId: String): Int

    @Query("SELECT COUNT(*) FROM channel WHERE removed_at IS NULL")
    fun trackedChannelCount(): Int

    @Query("SELECT COUNT(*) FROM channel WHERE removed_at IS NULL AND index_state IN ('pending', 'indexing')")
    fun preparingChannelCount(): Int

    /**
     * İzlenen ama **hedef derinliğine ulaşmamış** kanal sayısı — `IndexStatus.partial`.
     *
     * `preparingChannelCount`'tan farkı: `failed` (ve tanınmayan her durum) da sayılır.
     * "Hazırlanıyor" bir ilerleme rozeti, "tamam değil" ise bir **iddia**dır; ikincisi daha
     * geniştir ve arama ekranının alan altı satırını o belirler (ticket 26).
     */
    @Query("SELECT COUNT(*) FROM channel WHERE removed_at IS NULL AND index_state != 'ready'")
    fun incompleteChannelCount(): Int
}
