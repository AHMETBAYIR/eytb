package dev.eytb.index.room

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * İndeks şemasının göçleri (v1 → v2 → v3) — **satır koruyan**, yıkıcı olmayan.
 *
 * ## Neden artık göç var
 *
 * Modülün başlığı "indeks türetilebilir, göç gerekmez" diyordu ve
 * `fallbackToDestructiveMigration(dropAllTables = true)` kullanılıyordu. Ama türetilebilirlik
 * "veri kaybı sorun değil" demek değil: kullanıcı bir kanalı 500 videoya kadar taratmış
 * olabilir ve şema değişiminde o tarama **sıfırlanıyordu** — arama boşalıyor, "indeksleniyor"
 * sıfırdan başlıyor. Üstelik yıkıcı göç, cihazda **ölçülemez**: hangi satırın kaybolduğunu
 * söyleyen bir test yazılamaz. Bu yüzden göçler burada **açık** ve **additive**:
 * `ALTER TABLE … ADD COLUMN` dışında `video`/`channel` satırlarına dokunan bir ifade yok
 * (`goc satirlari korur` testi bunu şema JSON'larıyla karşılaştırıyor).
 *
 * ## FTS tablosu neden düşüp yeniden kuruluyor (v2 → v3)
 *
 * `video_fts` **türetilmiş** bir tablodur (`content=video`): kaynağı `video` satırlarıdır ve
 * FTS4'te sütun eklenemez. Yeniden kurulum `INSERT INTO video_fts(video_fts) VALUES('rebuild')`
 * ile **kaynaktan** dolduruluyor; yani satır kaybı yok, indeks `video`'dan yeniden üretiliyor.
 * Trigger'lar da yeni iki sütunlu tabloya göre yeniden yazılıyor; yazılmasaydı arama sessizce
 * eskir (eklenen video aramada görünmez).
 */
object IndexMigrations {

    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            statements(1).forEach(db::execSQL)
        }
    }

    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            statements(2).forEach(db::execSQL)
        }
    }

    /**
     * `EytbIndexDatabase.open` bunları kaydeder; sıra anlamlı (1→2→3).
     *
     * **`ALL` en sonda**: Kotlin'de `object` üyeleri yukarıdan aşağı başlatılır, `ALL`
     * yukarıda tanımlansaydı henüz başlatılmamış `MIGRATION_2_3`'e bakardı
     * (`Variable 'MIGRATION_2_3' must be initialized`).
     */
    val ALL: List<Migration> = listOf(MIGRATION_1_2, MIGRATION_2_3)

    /** `from` sürümünden bir sonrakine giden SQL — **tek doğruluk kaynağı**. */
    fun statements(from: Int): List<String> = when (from) {
        1 -> listOf(
            // v2: tarama duvarı (ticket 29) — kanal satırına dört sayaç/imleç.
            "ALTER TABLE `channel` ADD COLUMN `index_last_seen_id` TEXT",
            "ALTER TABLE `channel` ADD COLUMN `index_newest_id` TEXT",
            "ALTER TABLE `channel` ADD COLUMN `index_swept_pages` INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE `channel` ADD COLUMN `index_degraded` INTEGER NOT NULL DEFAULT 0",
        )

        2 -> listOf(
            // v3: kanal adıyla arama (ticket 47). Varsayılan boş: eski satırlar kanal adı
            // katlanmışı olmadan geçerli kalır ve bir sonraki `track()` tazeler.
            "ALTER TABLE `video` ADD COLUMN `channel_name_folded` TEXT NOT NULL DEFAULT ''",
            // Türetilmiş FTS tablosu: iki sütunlu hâliyle yeniden kurulur.
            "DROP TABLE IF EXISTS `video_fts`",
            "CREATE VIRTUAL TABLE IF NOT EXISTS `video_fts` USING FTS4(" +
                "`title_folded` TEXT NOT NULL, `channel_name_folded` TEXT NOT NULL, " +
                "tokenize=unicode61 `remove_diacritics=1`, content=`video`)",
            "INSERT INTO `video_fts`(`video_fts`) VALUES('rebuild')",
            // Bkz. şema 3.json `contentSyncTriggers`: yeni sütun olmadan arama eskirdi.
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_video_fts_BEFORE_UPDATE " +
                "BEFORE UPDATE ON `video` BEGIN DELETE FROM `video_fts` WHERE `docid`=OLD.`rowid`; END",
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_video_fts_BEFORE_DELETE " +
                "BEFORE DELETE ON `video` BEGIN DELETE FROM `video_fts` WHERE `docid`=OLD.`rowid`; END",
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_video_fts_AFTER_UPDATE " +
                "AFTER UPDATE ON `video` BEGIN INSERT INTO `video_fts`(`docid`, `title_folded`, " +
                "`channel_name_folded`) VALUES (NEW.`rowid`, NEW.`title_folded`, " +
                "NEW.`channel_name_folded`); END",
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_video_fts_AFTER_INSERT " +
                "AFTER INSERT ON `video` BEGIN INSERT INTO `video_fts`(`docid`, `title_folded`, " +
                "`channel_name_folded`) VALUES (NEW.`rowid`, NEW.`title_folded`, " +
                "NEW.`channel_name_folded`); END",
        )

        else -> emptyList()
    }
}
