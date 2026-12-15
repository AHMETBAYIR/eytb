package dev.eytb

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.eytb.playback.WatchCursor
import dev.eytb.playback.WatchJournal
import dev.eytb.playback.WatchRow
import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId

/**
 * [WatchJournal]'ın SQLite uyarlaması — **tek satır = tek gerçek**.
 *
 * ## Neden SQLite, neden Room değil
 *
 * `SqliteBudgetJournal`'ın gerekçesinin aynısı: `:app`'te Room yok (yalnız `:index-room`'da)
 * ve Room'un buradaki tek getirisi olan "tek transaction" platformun `SQLiteDatabase`'iyle
 * zaten var. Burada tek satır **tek `INSERT OR REPLACE`** ile yazılıyor: konum ile
 * başlık/süre asla ayrı düşemez (ticket 12 §3 "tek transaction").
 *
 * ## Şema (v1 — dosya yeni, göç yok)
 *
 * ```
 * watch_history(profile_id, video_id, channel_id, title, duration_ms, position_ms, updated_at_ms)
 *   PRIMARY KEY (profile_id, video_id)
 *   INDEX watch_recent (profile_id, updated_at_ms DESC)
 * ```
 *
 * Alan kararları `WatchRow` KDoc'unda: URL yok, thumbnail yok, `finished` bayrağı yok
 * (bitirme = `position_ms = duration_ms`), `is_short` yok (güvenilir biçimde bilinmiyor).
 * `updated_at_ms` **güvenilir saat**tir: \"en son yarıda kalan\" sırası cihaz saatiyle
 * oynanarak bozulmamalı.
 *
 * ## Fail-closed
 *
 * Okuma/yazma hataları burada yutulmaz ama **yukarıya fırlatılır**; kararı çağıran verir
 * ([dev.eytb.playback.WatchStore] okuma hatasında **boş** geçmiş kabul eder — \"bilinmiyor
 * ama göster\" yok). Bu sınıf hatayı gizleyip boş liste döndürseydi, \"geçmişim kayboldu\"
 * ile \"geçmiş okunamadı\" aynı görünürdü.
 *
 * ## Göç notu
 *
 * Dosya yeni olduğu için `onCreate` v1 şemasını `profile_id` ile doğuruyor. Gelecekte bir
 * göç gerekirse desen `SqliteBudgetJournal.onUpgrade`: **rename + kopyala, asla drop** —
 * drop, çocuğun geçmişini silmek olurdu.
 */
class SqliteWatchJournal(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION), WatchJournal {

    private val appContext: Context = context.applicationContext

    /** **Sıfırlama** (ticket 45): bağlantı kapanır, `eytb_watch.db` silinir. */
    fun wipeForGood(): Boolean {
        runCatching { close() }
        return appContext.deleteDatabase(DB_NAME)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE $TABLE_WATCH (" +
                "profile_id TEXT NOT NULL, " +
                "video_id TEXT NOT NULL, " +
                "channel_id TEXT NOT NULL, " +
                "title TEXT NOT NULL, " +
                "duration_ms INTEGER NOT NULL, " +
                "position_ms INTEGER NOT NULL, " +
                "updated_at_ms INTEGER NOT NULL, " +
                "PRIMARY KEY (profile_id, video_id))",
        )
        db.execSQL(
            "CREATE INDEX $INDEX_RECENT ON $TABLE_WATCH (profile_id, updated_at_ms DESC)",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1'den başka sürüm yok. Gelecekteki göç burada açıkça yazılır (rename + kopyala).
    }

    /**
     * **Tek profilin tek keyset sayfası** — `(updated_at_ms, video_id)` imleci.
     *
     * `WHERE profile_id = ?` her zaman var: tablo `(profile_id, video_id)` ile anahtarlı ve
     * indeks `(profile_id, updated_at_ms DESC)`; profilsiz sorgu hem yanlış profilin
     * satırlarını belleğe alırdı (ADR-0006) hem de iki profilde aynı `(updated_at_ms,
     * video_id)` çifti olduğunda imleci atlatıp satır kaybettirebilirdi.
     *
     * Eski hâli `query(..., null, null, ...)` idi: `WHERE` yok, `LIMIT` yok, yani bütün
     * profillerin bütün satırları tek `Cursor`'a. `CursorWindow` taşınca okuma düşer ve
     * `runCatching` onu yuttuğu için kullanıcı "geçmişim tamamen boş" görürdü (denetim
     * `library.md` #2). Keyset sorgusu Flow'dan (`WatchHistoryDao.kt:44-65`):
     *
     * ```sql
     * WHERE updated_at_ms < :a OR (updated_at_ms = :a AND video_id > :v)
     * ORDER BY updated_at_ms DESC, video_id ASC LIMIT :limit
     * ```
     *
     * İkinci anahtar (`video_id`) şart: aynı milisaniyeye düşen iki satırda tek başına
     * `updated_at_ms <` kullanmak, eşitliktekilerin **bir kısmını atlar**.
     */
    override fun page(profile: ProfileId, after: WatchCursor?, limit: Int): List<WatchRow> {
        val selection =
            if (after == null) {
                "profile_id = ?"
            } else {
                "profile_id = ? AND (updated_at_ms < ? OR (updated_at_ms = ? AND video_id > ?))"
            }
        val args =
            if (after == null) {
                arrayOf(profile.value)
            } else {
                arrayOf(
                    profile.value,
                    after.updatedAtMs.toString(),
                    after.updatedAtMs.toString(),
                    after.videoId,
                )
            }
        val rows = ArrayList<WatchRow>(limit)
        readableDatabase.query(
            TABLE_WATCH,
            COLUMNS,
            selection,
            args,
            null,
            null,
            "updated_at_ms DESC, video_id ASC",
            limit.toString(),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows += cursor.toRow()
            }
        }
        return rows
    }

    override fun write(row: WatchRow) {
        // Sıfırlama kapısı: oynatma servisinin duruş flush'ı silmeden sonra gelirse
        // kapanmış `SQLiteOpenHelper`'ı yeniden açıp `eytb_watch.db`'yi geri yaratmasın.
        ResetGate.process.guard {
            val values = ContentValues().apply {
                put("profile_id", row.profile.value)
                put("video_id", row.video.value)
                put("channel_id", row.channel.value)
                put("title", row.title)
                put("duration_ms", row.durationMs)
                put("position_ms", row.positionMs)
                put("updated_at_ms", row.updatedAtMs)
            }
            // Çakışmada REPLACE: (profil, video) birincil anahtar, yani satır sayısı artmaz.
            writableDatabase.insertWithOnConflict(
                TABLE_WATCH,
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }

    override fun count(profile: ProfileId): Int =
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM $TABLE_WATCH WHERE profile_id = ?",
            arrayOf(profile.value),
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }

    override fun deleteProfile(profile: ProfileId) {
        ResetGate.process.guard {
            writableDatabase.delete(TABLE_WATCH, "profile_id = ?", arrayOf(profile.value))
        }
    }

    /** Tek satır: `(profil, video)` birincil anahtarın yarısı kadar silme. */
    override fun delete(profile: ProfileId, video: VideoId) {
        ResetGate.process.guard {
            writableDatabase.delete(
                TABLE_WATCH,
                "profile_id = ? AND video_id = ?",
                arrayOf(profile.value, video.value),
            )
        }
    }

    /**
     * **Geçmişi temizle** — yalnız bu profilin satırları.
     *
     * `DELETE FROM watch_history WHERE profile_id = ?`; dosya adı `eytb_watch.db`, yani
     * bütçe tabloları (`eytb_budget.db`) bu bağlantıda **hiç yok**. "Geçmişi temizle bütçeyi
     * sıfırlamaz" iddiası bir dikkat meselesi değil, şema ayrılığıdır.
     */
    override fun clear(profile: ProfileId) {
        ResetGate.process.guard {
            writableDatabase.delete(TABLE_WATCH, "profile_id = ?", arrayOf(profile.value))
        }
    }

    private fun android.database.Cursor.toRow(): WatchRow =
        WatchRow(
            profile = ProfileId(getString(0)),
            video = VideoId(getString(1)),
            channel = ChannelId(getString(2)),
            title = getString(3),
            durationMs = getLong(4),
            positionMs = getLong(5),
            updatedAtMs = getLong(6),
        )

    private companion object {
        const val DB_NAME = "eytb_watch.db"
        const val DB_VERSION = 1
        const val TABLE_WATCH = "watch_history"
        const val INDEX_RECENT = "watch_recent"

        val COLUMNS = arrayOf(
            "profile_id",
            "video_id",
            "channel_id",
            "title",
            "duration_ms",
            "position_ms",
            "updated_at_ms",
        )
    }
}
