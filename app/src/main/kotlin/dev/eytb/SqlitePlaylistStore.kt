package dev.eytb

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.eytb.lists.Playlist
import dev.eytb.lists.PlaylistId
import dev.eytb.lists.PlaylistItem
import dev.eytb.lists.PlaylistRules
import dev.eytb.lists.PlaylistStore
import dev.eytb.lists.SavedChannelPlaylist
import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId

/**
 * [PlaylistStore]'un SQLite uyarlaması — **ayrı dosya**, gerçek göç, açık yabancı anahtar.
 *
 * ## Neden `eytb-index.db` değil, `eytb_playlists.db`
 *
 * `eytb-index.db` `fallbackToDestructiveMigration` ile **silinebilir**
 * (`EytbIndexDatabase.kt`): oradaki veri yeniden üretilebilir bir indeks. Kullanıcı verisi
 * (bütçe, geçmiş, listeler) oraya konmaz — bütçe de bu yüzden ayrı dosyada
 * (`SqliteBudgetJournal`). Liste silmek, çocuğun kendi kurduğu bir şeyi silmek olurdu.
 *
 * ## Şema (v2)
 *
 * ```
 * playlists(id, profile_id, name, position, created_at)
 * playlist_items(playlist_id → playlists(id) ON DELETE CASCADE, profile_id, video_id,
 *                channel_id, title, duration_seconds, thumbnail_url, position, added_at,
 *                PRIMARY KEY (playlist_id, video_id))
 * ```
 *
 * `PRIMARY KEY (playlist_id, video_id)` **yapısal** dedupe: "aynı video iki kez eklenmez"
 * bir `if` değil, şemanın söylediği şey (Flow'un `PlaylistVideoCrossRef`'i aynı fikri
 * Room'da kuruyor).
 *
 * v2 (ticket 36) `saved_channel_playlists` tablosunu ekliyor: kanaldan **kitaplığa
 * kaydedilen** listeler. Ayrı tablo, çünkü o satırlar düzenlenebilir yerel listeler değil;
 * `(profile_id, playlist_id)` birincil anahtarı çift kaydı yapısal olarak engelliyor — ikon
 * iki kez dokunulsa da tek satır kalır.
 *
 * ## `PRAGMA foreign_keys=ON` neden burada
 *
 * Android'in varsayılanı **kapalı**. Açılmazsa `ON DELETE CASCADE` sessizce hiçbir şey
 * yapmaz: liste silinir, öğeleri kalır (yetim satırlar). Bu, hiç hata vermeyen bir hata
 * sınıfı — o yüzden `onConfigure`'da ve yorumuyla birlikte duruyor.
 *
 * ## Fail-closed
 *
 * Okuma/yazma hataları yutulmaz, yukarı fırlatılır: "liste kayboldu" ile "liste okunamadı"
 * aynı görünmemeli (`SqliteWatchJournal` KDoc'undaki kuralın aynısı).
 */
class SqlitePlaylistStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION),
    PlaylistStore {

    private val appContext: Context = context.applicationContext

    /** **Sıfırlama** (ticket 45): bağlantı kapanır, `eytb_playlists.db` silinir. */
    fun wipeForGood(): Boolean {
        runCatching { close() }
        return appContext.deleteDatabase(DB_NAME)
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        // Yabancı anahtarlar bağlantı başına: Android varsayılanı KAPALI, `ON DELETE
        // CASCADE` açılmazsa hiçbir şey yapmaz.
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE $TABLE_PLAYLISTS (" +
                "id TEXT PRIMARY KEY, " +
                "profile_id TEXT NOT NULL, " +
                "name TEXT NOT NULL, " +
                "position INTEGER NOT NULL, " +
                "created_at INTEGER NOT NULL)",
        )
        db.execSQL(
            "CREATE INDEX $INDEX_PLAYLISTS_ORDER ON $TABLE_PLAYLISTS (profile_id, position)",
        )
        db.execSQL(
            "CREATE TABLE $TABLE_ITEMS (" +
                "playlist_id TEXT NOT NULL REFERENCES $TABLE_PLAYLISTS(id) ON DELETE CASCADE, " +
                "profile_id TEXT NOT NULL, " +
                "video_id TEXT NOT NULL, " +
                "channel_id TEXT NOT NULL, " +
                "title TEXT NOT NULL, " +
                "duration_seconds INTEGER NOT NULL, " +
                "thumbnail_url TEXT, " +
                "position INTEGER NOT NULL, " +
                "added_at INTEGER NOT NULL, " +
                "PRIMARY KEY (playlist_id, video_id))",
        )
        db.execSQL(
            "CREATE INDEX $INDEX_ITEMS_ORDER ON $TABLE_ITEMS (playlist_id, position)",
        )
        createSavedChannelPlaylists(db)
    }

    /**
     * Kanal listeleri kitaplığı (ticket 36). Birincil anahtar `(profile_id, playlist_id)`:
     * aynı liste aynı profilde **tek** satırdır (çift dokunma satır çoğaltmaz).
     */
    private fun createSavedChannelPlaylists(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE $TABLE_SAVED (" +
                "profile_id TEXT NOT NULL, " +
                "playlist_id TEXT NOT NULL, " +
                "channel_id TEXT NOT NULL, " +
                "channel_name TEXT NOT NULL, " +
                "name TEXT NOT NULL, " +
                "video_count INTEGER, " +
                "saved_at INTEGER NOT NULL, " +
                "PRIMARY KEY (profile_id, playlist_id))",
        )
        db.execSQL(
            "CREATE INDEX $INDEX_SAVED_ORDER ON $TABLE_SAVED (profile_id, saved_at)",
        )
    }

    /**
     * Göç — **asla drop**. Liste silmek çocuğun kurduğu şeyi silmek olur; desen
     * `SqliteBudgetJournal.onUpgrade` ile aynı: yeni tabloyu kur, taşı, eskiyi bırak.
     *
     * v1'den başka sürüm yok; yeni bir sürüm gerekirse buraya açıkça yazılır.
     */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1 → v2: yalnız **yeni tablo**. Var olan liste/öğe satırlarına dokunulmuyor —
        // "asla drop" kuralı (yukarıdaki KDoc).
        if (oldVersion < 2) createSavedChannelPlaylists(db)
    }

    // ------------------------------------------------------------------ listeler

    override fun playlists(profile: ProfileId): List<Playlist> {
        val playlists = ArrayList<Playlist>()
        readableDatabase.query(
            TABLE_PLAYLISTS,
            PLAYLIST_COLUMNS,
            "profile_id = ?",
            arrayOf(profile.value),
            null,
            null,
            "position ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                playlists += Playlist(
                    id = PlaylistId(cursor.getString(0)),
                    profileId = ProfileId(cursor.getString(1)),
                    name = cursor.getString(2),
                    position = cursor.getInt(3),
                    createdAtMs = cursor.getLong(4),
                )
            }
        }
        return playlists
    }

    override fun playlist(profile: ProfileId, id: PlaylistId): Playlist? =
        readableDatabase.query(
            TABLE_PLAYLISTS,
            PLAYLIST_COLUMNS,
            "profile_id = ? AND id = ?",
            arrayOf(profile.value, id.value),
            null,
            null,
            null,
            "1",
        ).use { cursor ->
            if (!cursor.moveToFirst()) {
                null
            } else {
                Playlist(
                    id = PlaylistId(cursor.getString(0)),
                    profileId = ProfileId(cursor.getString(1)),
                    name = cursor.getString(2),
                    position = cursor.getInt(3),
                    createdAtMs = cursor.getLong(4),
                )
            }
        }

    override fun create(playlist: Playlist) {
        writableDatabase.insertWithOnConflict(
            TABLE_PLAYLISTS,
            null,
            ContentValues().apply {
                put("id", playlist.id.value)
                put("profile_id", playlist.profileId.value)
                put("name", playlist.name)
                put("position", playlist.position)
                put("created_at", playlist.createdAtMs)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    override fun rename(profile: ProfileId, id: PlaylistId, name: String) {
        writableDatabase.update(
            TABLE_PLAYLISTS,
            ContentValues().apply { put("name", name) },
            "profile_id = ? AND id = ?",
            arrayOf(profile.value, id.value),
        )
    }

    override fun delete(profile: ProfileId, id: PlaylistId) {
        // Öğeler `ON DELETE CASCADE` ile gider — `foreign_keys=ON` sayesinde.
        writableDatabase.delete(
            TABLE_PLAYLISTS,
            "profile_id = ? AND id = ?",
            arrayOf(profile.value, id.value),
        )
    }

    /**
     * Listelerin sırası **tek işlemde**: ara durumda iki liste aynı pozisyonu gösterirse,
     * sıralama sorgusu kararsız olur ve liste "kendi kendine yer değiştiriyor" gibi görünür
     * (Flow `PlaylistDao.kt:191-200`'deki gerekçenin aynısı).
     */
    override fun reorder(profile: ProfileId, ordered: List<Playlist>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            ordered.forEachIndexed { index, playlist ->
                db.update(
                    TABLE_PLAYLISTS,
                    ContentValues().apply { put("position", index) },
                    "profile_id = ? AND id = ?",
                    arrayOf(profile.value, playlist.id.value),
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // -------------------------------------------------------------------- öğeler

    override fun items(profile: ProfileId, id: PlaylistId): List<PlaylistItem> {
        val items = ArrayList<PlaylistItem>()
        readableDatabase.query(
            TABLE_ITEMS,
            ITEM_COLUMNS,
            "profile_id = ? AND playlist_id = ?",
            arrayOf(profile.value, id.value),
            null,
            null,
            "position ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                items += cursor.toItem()
            }
        }
        return items
    }

    /**
     * Sona ekleme. Pozisyon **bu işlemin içinde** hesaplanıyor (`MAX(position)+1`,
     * `PlaylistRules.appendPosition` ile aynı kural): çağıranın okuduğu liste bayat olabilir.
     *
     * `INSERT OR IGNORE`: `(playlist_id, video_id)` çakışırsa satır yazılmaz ve `false`
     * döner. Ölü satır üretmez, pozisyonları bozmaz.
     */
    override fun insert(item: PlaylistItem): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val position = PlaylistRules.appendPosition(items(item.profileId, item.playlistId))
            val rowId = db.insertWithOnConflict(
                TABLE_ITEMS,
                null,
                item.values(position),
                SQLiteDatabase.CONFLICT_IGNORE,
            )
            db.setTransactionSuccessful()
            return rowId != -1L
        } finally {
            db.endTransaction()
        }
    }

    /**
     * **Geri alma** — çıkarılan satır eski pozisyonuyla, tek işlemde.
     *
     * Kopya: Flow (GPL-3.0) `PlaylistDao.kt:140-157` + `:183-189`. İki adım (yaz + numarala)
     * ayrı transaction'larda olsaydı, arada bir çökme satırı listenin **sonuna** düşürürdü:
     * geri alma yapılmış görünüp sıra bozulurdu. `CONFLICT_IGNORE` ikinci satır üretmez —
     * çocuk aynı videoyu geri almadan önce yeniden eklediyse iki satır olmaz.
     */
    override fun restore(item: PlaylistItem, ordered: List<PlaylistItem>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.insertWithOnConflict(
                TABLE_ITEMS,
                null,
                item.values(item.position),
                SQLiteDatabase.CONFLICT_IGNORE,
            )
            ordered.forEachIndexed { index, entry ->
                db.update(
                    TABLE_ITEMS,
                    ContentValues().apply { put("position", index) },
                    "profile_id = ? AND playlist_id = ? AND video_id = ?",
                    arrayOf(item.profileId.value, item.playlistId.value, entry.videoId.value),
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Satır → `ContentValues`; `insert` ve [restore] aynı alanları yazsın diye tek yerde. */
    private fun PlaylistItem.values(position: Int): ContentValues =
        ContentValues().apply {
            put("playlist_id", playlistId.value)
            put("profile_id", profileId.value)
            put("video_id", videoId.value)
            put("channel_id", channelId.value)
            put("title", title)
            put("duration_seconds", durationSeconds)
            put("thumbnail_url", thumbnailUrl)
            put("position", position)
            put("added_at", addedAtMs)
        }

    override fun remove(profile: ProfileId, id: PlaylistId, video: VideoId) {
        writableDatabase.delete(
            TABLE_ITEMS,
            "profile_id = ? AND playlist_id = ? AND video_id = ?",
            arrayOf(profile.value, id.value, video.value),
        )
    }

    override fun rewritePositions(profile: ProfileId, id: PlaylistId, items: List<PlaylistItem>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            items.forEachIndexed { index, item ->
                db.update(
                    TABLE_ITEMS,
                    ContentValues().apply { put("position", index) },
                    "profile_id = ? AND playlist_id = ? AND video_id = ?",
                    arrayOf(profile.value, id.value, item.videoId.value),
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override fun count(profile: ProfileId): Int =
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM $TABLE_PLAYLISTS WHERE profile_id = ?",
            arrayOf(profile.value),
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }

    /**
     * Profil silme: listeler **ve** öğeleri.
     *
     * Öğeler ayrıca siliniyor çünkü `playlist_items` kendi `profile_id`'sini taşıyor:
     * cascade `playlists` üzerinden çalışır, ama savunmacı ikinci silme, göç sırasında
     * yetim kalmış bir satırı da temizler ("profil silindi, öğeleri duruyor" olmasın).
     */
    override fun deleteProfile(profile: ProfileId) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE_ITEMS, "profile_id = ?", arrayOf(profile.value))
            db.delete(TABLE_PLAYLISTS, "profile_id = ?", arrayOf(profile.value))
            db.delete(TABLE_SAVED, "profile_id = ?", arrayOf(profile.value))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override fun playlistIdsContaining(profile: ProfileId, video: VideoId): Set<PlaylistId> {
        val ids = LinkedHashSet<PlaylistId>()
        readableDatabase.rawQuery(
            "SELECT DISTINCT playlist_id FROM $TABLE_ITEMS WHERE profile_id = ? AND video_id = ?",
            arrayOf(profile.value, video.value),
        ).use { cursor ->
            while (cursor.moveToNext()) ids += PlaylistId(cursor.getString(0))
        }
        return ids
    }

    // ------------------------------------------- kanaldan kaydedilen listeler

    override fun savedChannelPlaylists(profile: ProfileId): List<SavedChannelPlaylist> {
        val saved = ArrayList<SavedChannelPlaylist>()
        readableDatabase.query(
            TABLE_SAVED,
            SAVED_COLUMNS,
            "profile_id = ?",
            arrayOf(profile.value),
            null,
            null,
            "saved_at DESC",
        ).use { cursor ->
            while (cursor.moveToNext()) saved += cursor.toSavedChannelPlaylist()
        }
        return saved
    }

    override fun savedChannelPlaylist(profile: ProfileId, playlistId: String): SavedChannelPlaylist? =
        readableDatabase.query(
            TABLE_SAVED,
            SAVED_COLUMNS,
            "profile_id = ? AND playlist_id = ?",
            arrayOf(profile.value, playlistId),
            null,
            null,
            null,
            "1",
        ).use { cursor -> if (cursor.moveToFirst()) cursor.toSavedChannelPlaylist() else null }

    override fun isChannelPlaylistSaved(profile: ProfileId, playlistId: String): Boolean =
        readableDatabase.rawQuery(
            "SELECT 1 FROM $TABLE_SAVED WHERE profile_id = ? AND playlist_id = ?",
            arrayOf(profile.value, playlistId),
        ).use { cursor -> cursor.moveToFirst() }

    /**
     * `CONFLICT_REPLACE`: aynı `(profil, liste)` ikinci kez yazılırsa satır **güncellenir**,
     * çoğalmaz. Ad/sayı kaynakta değişmiş olabilir; kayıt tazelenir.
     */
    override fun saveChannelPlaylist(entry: SavedChannelPlaylist) {
        val values =
            ContentValues().apply {
                put("profile_id", entry.profileId.value)
                put("playlist_id", entry.playlistId)
                put("channel_id", entry.channelId.value)
                put("channel_name", entry.channelName)
                put("name", entry.name)
                if (entry.videoCount == null) putNull("video_count") else put("video_count", entry.videoCount)
                put("saved_at", entry.savedAtMs)
            }
        writableDatabase.insertWithOnConflict(
            TABLE_SAVED,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    override fun removeChannelPlaylist(profile: ProfileId, playlistId: String): Boolean =
        writableDatabase.delete(
            TABLE_SAVED,
            "profile_id = ? AND playlist_id = ?",
            arrayOf(profile.value, playlistId),
        ) > 0

    private fun android.database.Cursor.toSavedChannelPlaylist(): SavedChannelPlaylist =
        SavedChannelPlaylist(
            playlistId = getString(0),
            profileId = ProfileId(getString(1)),
            channelId = ChannelId(getString(2)),
            channelName = getString(3),
            name = getString(4),
            videoCount = if (isNull(5)) null else getInt(5),
            savedAtMs = getLong(6),
        )

    private fun android.database.Cursor.toItem(): PlaylistItem = PlaylistItem(
        playlistId = PlaylistId(getString(0)),
        profileId = ProfileId(getString(1)),
        videoId = VideoId(getString(2)),
        channelId = ChannelId(getString(3)),
        title = getString(4),
        durationSeconds = getLong(5),
        thumbnailUrl = if (isNull(6)) null else getString(6),
        position = getInt(7),
        addedAtMs = getLong(8),
    )

    private companion object {
        const val DB_NAME = "eytb_playlists.db"
        const val DB_VERSION = 2
        const val TABLE_PLAYLISTS = "playlists"
        const val TABLE_ITEMS = "playlist_items"
        const val TABLE_SAVED = "saved_channel_playlists"
        const val INDEX_PLAYLISTS_ORDER = "playlists_order"
        const val INDEX_ITEMS_ORDER = "playlist_items_order"
        const val INDEX_SAVED_ORDER = "saved_channel_playlists_order"

        val PLAYLIST_COLUMNS = arrayOf("id", "profile_id", "name", "position", "created_at")

        val SAVED_COLUMNS = arrayOf(
            "playlist_id",
            "profile_id",
            "channel_id",
            "channel_name",
            "name",
            "video_count",
            "saved_at",
        )

        val ITEM_COLUMNS = arrayOf(
            "playlist_id",
            "profile_id",
            "video_id",
            "channel_id",
            "title",
            "duration_seconds",
            "thumbnail_url",
            "position",
            "added_at",
        )
    }
}
