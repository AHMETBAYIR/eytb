package dev.eytb.index.room

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dev.eytb.index.TurkishFold

/**
 * İndeks şemasının göçleri (v1 → v2 → v3 → v4 onarımı) — **satır koruyan**, yıkıcı olmayan.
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
 *
 * ## Adımlar neden SQL listesi değil
 *
 * Göçün bir adımı katlanamaz SQL ile yazılamaz: `channel_name_folded` değeri
 * [TurkishFold.fold] çıktısı olmak zorunda (SQLite'ın `lower()`'ı `ı`/`İ`'yi katlamaz;
 * sorgu tarafı da aynı fonksiyondan geçer). Bu yüzden göç [Step] listesi: sabit SQL adımları
 * ve aralarında Kotlin tarafında koşan **geri doldurma** ([Step.BackfillFoldedChannelNames]).
 *
 * ## v3 → v4 neden var
 *
 * v3'te yayımlanan 2→3 göçü `channel_name_folded` sütununu boş bırakıyordu; ayrıca v2
 * trigger'ları v3 ile adı paylaştığı için `CREATE TRIGGER IF NOT EXISTS` yeni gövdeleri
 * yazmıyordu. Cihaz zaten v3'te olduğundan 2→3'ü düzeltmek yetmez: aynı geri doldurma ve
 * trigger onarımı **3→4** göçü olarak da koşar (veritabanı sürümü 4).
 */
object IndexMigrations {

    private val FTS_SYNC_TRIGGERS = listOf(
        "room_fts_content_sync_video_fts_BEFORE_UPDATE",
        "room_fts_content_sync_video_fts_BEFORE_DELETE",
        "room_fts_content_sync_video_fts_AFTER_UPDATE",
        "room_fts_content_sync_video_fts_AFTER_INSERT",
    )

    /** Göçün bir adımı: sabit SQL ya da Kotlin tarafında katlanan geri doldurma. */
    sealed interface Step {
        class Sql(val sql: String) : Step

        /**
         * `video.channel_name_folded` sütununu `channel.name`'den **katlayarak** doldurur.
         * Sütun eklendikten sonra (`ALTER TABLE`), `video_fts` yeniden kurulmadan **önce**
         * koşmalı: `rebuild` doğru değeri `video`'dan okur. Ayrıntı: [backfillFoldedChannelNames].
         */
        object BackfillFoldedChannelNames : Step
    }

    val MIGRATION_1_2: Migration = migration(1)

    val MIGRATION_2_3: Migration = migration(2)

    val MIGRATION_3_4: Migration = migration(3)

    private fun migration(from: Int): Migration = object : Migration(from, from + 1) {
        override fun migrate(db: SupportSQLiteDatabase) {
            for (step in steps(from)) {
                when (step) {
                    is Step.Sql -> db.execSQL(step.sql)
                    Step.BackfillFoldedChannelNames -> backfillFrom(db)
                }
            }
        }
    }

    /**
     * `EytbIndexDatabase.open` bunları kaydeder; sıra anlamlı (1→2→3→4).
     *
     * **`ALL` en sonda**: Kotlin'de `object` üyeleri yukarıdan aşağı başlatılır, `ALL`
     * yukarıda tanımlansaydı henüz başlatılmamış `MIGRATION_2_3`/`MIGRATION_3_4`'e bakardı
     * (`Variable 'MIGRATION_2_3' must be initialized`).
     */
    val ALL: List<Migration> = listOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)

    /** `from` sürümünden bir sonrakine giden adımlar — **tek doğruluk kaynağı**. */
    fun steps(from: Int): List<Step> = when (from) {
        1 -> listOf(
            // v2: tarama duvarı (ticket 29) — kanal satırına dört sayaç/imleç.
            Step.Sql("ALTER TABLE `channel` ADD COLUMN `index_last_seen_id` TEXT"),
            Step.Sql("ALTER TABLE `channel` ADD COLUMN `index_newest_id` TEXT"),
            Step.Sql("ALTER TABLE `channel` ADD COLUMN `index_swept_pages` INTEGER NOT NULL DEFAULT 0"),
            Step.Sql("ALTER TABLE `channel` ADD COLUMN `index_degraded` INTEGER NOT NULL DEFAULT 0"),
        )

        2 -> buildList {
            // v3: kanal adıyla arama (ticket 47). Sütun eklenir; eski satırlar aşağıdaki
            // geri doldurma adımıyla kanal adından katlanarak doldurulur.
            add(Step.Sql("ALTER TABLE `video` ADD COLUMN `channel_name_folded` TEXT NOT NULL DEFAULT ''"))
            // v2 trigger'ları v3 ile aynı adı taşır ve `DROP TABLE video_fts` onları düşürmez;
            // `CREATE TRIGGER IF NOT EXISTS` eski tek sütunlu gövdeyi bırakmasın diye önce düş.
            addAll(dropFtsSyncTriggers())
            // Sütun varken ve trigger'lar düşmüşken: rebuild doğru değeri `video`'dan okur.
            add(Step.BackfillFoldedChannelNames)
            // Türetilmiş FTS tablosu: iki sütunlu hâliyle yeniden kurulur.
            add(Step.Sql("DROP TABLE IF EXISTS `video_fts`"))
            add(
                Step.Sql(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS `video_fts` USING FTS4(" +
                        "`title_folded` TEXT NOT NULL, `channel_name_folded` TEXT NOT NULL, " +
                        "tokenize=unicode61 `remove_diacritics=1`, content=`video`)",
                ),
            )
            add(rebuildFts())
            // Bkz. şema 3.json `contentSyncTriggers`: yeni sütun olmadan arama eskirdi.
            addAll(createFtsSyncTriggers())
        }

        3 -> buildList {
            // v4: v3'te kalmış cihazların onarımı. Şema değişmez; boş ya da kimlik yazılmış
            // `channel_name_folded` geri doldurulur, tek sütunlu trigger'lar yenilenir.
            addAll(dropFtsSyncTriggers())
            add(Step.BackfillFoldedChannelNames)
            // Trigger'lar düşükken UPDATE FTS'i güncellemez: content=video'dan yeniden kur.
            add(rebuildFts())
            addAll(createFtsSyncTriggers())
        }

        else -> emptyList()
    }

    private fun dropFtsSyncTriggers(): List<Step> =
        FTS_SYNC_TRIGGERS.map { Step.Sql("DROP TRIGGER IF EXISTS `$it`") }

    private fun rebuildFts(): Step =
        Step.Sql("INSERT INTO `video_fts`(`video_fts`) VALUES('rebuild')")

    private fun createFtsSyncTriggers(): List<Step> = listOf(
        Step.Sql(
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_video_fts_BEFORE_UPDATE " +
                "BEFORE UPDATE ON `video` BEGIN DELETE FROM `video_fts` WHERE `docid`=OLD.`rowid`; END",
        ),
        Step.Sql(
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_video_fts_BEFORE_DELETE " +
                "BEFORE DELETE ON `video` BEGIN DELETE FROM `video_fts` WHERE `docid`=OLD.`rowid`; END",
        ),
        Step.Sql(
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_video_fts_AFTER_UPDATE " +
                "AFTER UPDATE ON `video` BEGIN INSERT INTO `video_fts`(`docid`, `title_folded`, " +
                "`channel_name_folded`) VALUES (NEW.`rowid`, NEW.`title_folded`, " +
                "NEW.`channel_name_folded`); END",
        ),
        Step.Sql(
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_video_fts_AFTER_INSERT " +
                "AFTER INSERT ON `video` BEGIN INSERT INTO `video_fts`(`docid`, `title_folded`, " +
                "`channel_name_folded`) VALUES (NEW.`rowid`, NEW.`title_folded`, " +
                "NEW.`channel_name_folded`); END",
        ),
    )

    /** Yalnız sabit SQL adımları — satır koruma denetimi (`goc satirlari korur`) için. */
    fun statements(from: Int): List<String> =
        steps(from).filterIsInstance<Step.Sql>().map { it.sql }

    /**
     * Geri doldurmanın veritabanı adaptörü: `channel` adlarını okur, katlanmışını `video`'ya
     * yazar. Karar tek yerde ([backfillFoldedChannelNames]); burada yalnız gerçek `Cursor`
     * döngüsü ve `execSQL(bindArgs)` var — ikisi de yalnız cihazda koşar.
     */
    private fun backfillFrom(db: SupportSQLiteDatabase) {
        val names = mutableListOf<ChannelNameRow>()
        db.query("SELECT `channel_id`, `name` FROM `channel`").use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow("channel_id")
            val nameColumn = cursor.getColumnIndexOrThrow("name")
            while (cursor.moveToNext()) {
                names += ChannelNameRow(cursor.getString(idColumn), cursor.getString(nameColumn))
            }
        }
        backfillFoldedChannelNames(names) { channelId, folded ->
            db.execSQL(
                "UPDATE `video` SET `channel_name_folded` = ? " +
                    "WHERE `channel_id` = ? AND `channel_name_folded` != ?",
                arrayOf<Any?>(folded, channelId, folded),
            )
        }
    }

    /**
     * Eski `video` satırlarının `channel_name_folded` sütununu `channel.name`'den doldurur —
     * **katlayarak** ([TurkishFold.fold]), tek kaynak.
     *
     * `INSERT OR IGNORE` var olan satırı güncellemediği ve [ChannelNameRefresh] yalnız ad
     * **değişince** yazdığı için göçten önce indekslenmiş satırlar bu sütunu başka hiçbir
     * yoldan kazanamıyordu: kanal adıyla arama onları bulamıyordu.
     *
     * Yazma yüklemi [IndexDao.renameChannelFolded] ile aynı (`!= ?`): zaten doğru satır
     * dokunulmaz, yalnız boş (`''`) ya da yanlış (ticket 71 öncesi taramanın yazdığı kimlik)
     * satırlar yazılır. Adı boş olan kanal için sorgu **koşulmaz** (ticket 71: ad bilinmiyorsa
     * boş yazılır; boşa katlanan hiçbir şey yazmaya değmez).
     *
     * @param write `UPDATE video SET channel_name_folded = ? WHERE channel_id = ? AND …`
     * @return verilen `UPDATE` sayısı (kanal başına en çok bir)
     */
    internal fun backfillFoldedChannelNames(
        channels: List<ChannelNameRow>,
        write: (channelId: String, folded: String) -> Unit,
    ): Int {
        var updates = 0
        for ((channelId, name) in channels) {
            val folded = TurkishFold.fold(name)
            if (folded.isEmpty()) continue
            write(channelId, folded)
            updates++
        }
        return updates
    }
}

/** `channel` satırının geri doldurma için gereken iki alanı. */
internal data class ChannelNameRow(val channelId: String, val name: String)
