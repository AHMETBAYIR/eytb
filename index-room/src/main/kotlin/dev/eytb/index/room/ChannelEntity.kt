package dev.eytb.index.room

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * İndekslenen kanal ve **indeksleme durumu**. Şema taslağı:
 * `docs/research/ticket-06-local-index.md` §8 (cihazda ölçülmüş DDL).
 *
 * **Bu tablo allowlist değildir.** İzin kaynağı `:policy`'deki **kanal allowlist**'tir;
 * burada yalnızca "hangi kanalı indeksledik, nereye kadar" duruyor. Tek başına içerik
 * sunamaz: kanal çıkarıldığında [VideoEntity] satırları silinir (bkz. `IndexDao.removeChannel`),
 * dolayısıyla yanlışlıkla okunan bir `channel` satırı elinde **hiç video** bırakmaz.
 *
 * Tombstone: `removed_at IS NOT NULL` → kanal allowlist'ten çıkarıldı, videoları silindi.
 * Satır silinmez çünkü (a) denetim kaydında "şu kanal çıkarıldığı için reddedildi"
 * yazılabilsin, (b) kanal yeniden eklendiğinde ad/avatar hazır olsun (rapor §6.1).
 */
@Entity(tableName = "channel")
data class ChannelEntity(
    @PrimaryKey
    @ColumnInfo(name = "channel_id")
    val channelId: String,
    val name: String,
    @ColumnInfo(name = "avatar_url")
    val avatarUrl: String?,
    /** Ebeveynin yapıştırdığı `@handle`/URL; yalnız ebeveyn modunda gösterilir. */
    val handle: String?,
    @ColumnInfo(name = "added_at")
    val addedAt: Long,
    /** `NULL` = hâlâ **kanal allowlist**'te. */
    @ColumnInfo(name = "removed_at")
    val removedAt: Long?,
    /** [BackfillState.stored]: `pending` | `indexing` | `ready` | `error` | `removed`. */
    @ColumnInfo(name = "index_state")
    val indexState: String,
    /** Plan: kaç video hedefliyoruz. Varsayılan ve tavan 2000 (2026-12-14'e dek 500; bkz. `BackfillRules.DEFAULT_DEPTH`). */
    @ColumnInfo(name = "index_target")
    val indexTarget: Int,
    /** Gerçekten indekslenmiş satır sayısı — "kanalın toplam video sayısı" **değil** (rapor §5.2). */
    @ColumnInfo(name = "indexed_count")
    val indexedCount: Int,
    /**
     * Opak devam imlecinin metin kodlaması ([CursorCodec]) ve yazıldığı an.
     *
     * Imleç **güvenilmez**: continuation token'ları süresi dolar. [BackfillRules]
     * 6 saatten eski imleci kullanmaz, baştan yürür (idempotent upsert).
     */
    @ColumnInfo(name = "index_cursor")
    val indexCursor: String?,
    @ColumnInfo(name = "index_cursor_at")
    val indexCursorAt: Long?,
    @ColumnInfo(name = "index_started_at")
    val indexStartedAt: Long?,
    @ColumnInfo(name = "index_error")
    val indexError: String?,
    /** Üst üste başarısız deneme sayısı; [BackfillRules.MAX_FAILED_ATTEMPTS]'ta `error`. */
    @ColumnInfo(name = "index_attempts")
    val indexAttempts: Int,
    /** Tazeleme damgası: kanal başına 12 saatte birden sık tazeleme yapılmaz. */
    @ColumnInfo(name = "last_refresh_at")
    val lastRefreshAt: Long?,
    @ColumnInfo(name = "last_success_at")
    val lastSuccessAt: Long?,
    /**
     * **Konumsal duvar** (ticket 29): şu ana kadar görülen **en eski** video kimliği.
     *
     * "En son ne zaman taradım" değil "hangi videoya kadar gördüm": tamlık
     * `nextPage == null`'dır, `lastSweepAt` değil (`docs/research/indexing-pinchflat.md` §8).
     * Duvar derinleşmeyi (bir sonraki geçişin nereden devam edeceğini) anlatır; `ready`
     * damgasını **vermez**.
     */
    @ColumnInfo(name = "index_last_seen_id")
    val indexLastSeenId: String? = null,
    /** Son geçişte görülen en yeni video kimliği — RSS tazelik karşılaştırması. */
    @ColumnInfo(name = "index_newest_id")
    val indexNewestId: String? = null,
    /** Duvara kadar okunmuş sayfa sayısı (yeniden yürüme ölçüsü). */
    @ColumnInfo(name = "index_swept_pages")
    val indexSweptPages: Int = 0,
    /** Son geçiş bozuk bir sayfa gördü: kanal **kısmi**, `ready` iddia edilmez. */
    @ColumnInfo(name = "index_degraded")
    val indexDegraded: Boolean = false,
)
