package dev.eytb.index.room

import dev.eytb.index.TurkishFold
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll
import org.junit.jupiter.api.fail

/**
 * Göç **2→3'ün geri doldurması** (`channel_name_folded`) ve FTS trigger'larının yeniden
 * kurulması — denetim bulgusu.
 *
 * ## Bulgu
 *
 * 2→3 göçü sütunu `DEFAULT ''` ile ekliyor ve `video_fts`'i `video`'dan `rebuild` ediyordu:
 * eski satırlar hem tabloda hem indekste **boş** kanal adıyla kalıyordu. Tek onarım yolu
 * ([ChannelNameRefresh]) yalnız ad *değişince* yazıyor; `track()` her turda aynı adı geçtiği
 * için hiç yazmıyor. `store()`/`upsert()` ise `INSERT OR IGNORE`. Sonuç: göçten önce
 * indekslenmiş videolar kanal adıyla **aranamıyordu** (başlık araması çalışıyordu).
 *
 * İkinci kusur, aynı göçde: v2 trigger'ları v3 ile **aynı adı** taşıyor (`2.json`) ve
 * `DROP TABLE video_fts` yalnız *o tablodaki* trigger'ları düşürür; `video` üzerindekiler
 * kalır. `CREATE TRIGGER IF NOT EXISTS` bu yüzden hiçbir şey yapmıyor, tek sütunlu
 * `AFTER_UPDATE/INSERT` hayatta kalıyor: göçten **sonra** yazılan her satır da indekste
 * boş kanal adı alıordu. Üstelik sütun göç sırasında doldurulmadığı için onarım yolu yok.
 *
 * ## Neden JVM'de yorumlayıcı, SQLite değil
 *
 * Room `android.database.sqlite` ister; JVM'de xerial'ın yerel kütüphanesi bionic'e
 * yüklenmiyor (`ChannelNameRefreshTest` KDoc'u). Burada şema-2 veritabanının **küçük bir
 * modeli** tutuluyor ve `IndexMigrations.steps(…)` bu modelde **adım adım** çalıştırılıyor:
 * sabit SQL tanınan biçimleriyle yorumlanıyor, geri doldurma adımı üretimdeki saf fonksiyonu
 * ([IndexMigrations.backfillFoldedChannelNames]) çağırıyor. Cihazda kanıtlanamayan tek
 * parça: gerçek `Cursor` döngüsü + `execSQL(bindArgs)` adaptörü.
 */
class IndexMigrationBackfillTest {

    private val lezzet = "UC" + "a".repeat(22)
    private val kilic = "UC" + "b".repeat(22)

    // ------------------------------------------------------------ 2 → 3

    @Test
    fun `goc oncesi satirlar kanal adiyla aranabilir`() {
        val db = SchemaDb()
        db.seedV2(lezzet, "Lezzet Okulu", listOf("Mercimek Çorbası", "Börek", "Köfte"))
        db.seedV2(kilic, "Kılıç Ustası", listOf("Kılıç Yapımı", "Bileme"))
        assertEquals(listOf("Mercimek Çorbası"), db.search("mercimek"), "v2'de başlık araması çalışıyor")

        db.apply(IndexMigrations.steps(2))

        assertAll(
            { assertEquals(3, db.search("lezzet").size, "göçten önceki satırlar kanal adıyla bulunmalı") },
            { assertEquals(2, db.search("kilic ustasi").size, "ikinci kanal da") },
            { assertEquals(2, db.search("KıLIç").size, "sorgu aynı katlamadan geçer: ı→i, İ→i") },
            { assertEquals(listOf("Mercimek Çorbası"), db.search("mercimek"), "başlık araması bozulmaz") },
        )
    }

    @Test
    fun `geri doldurma adi tek kaynaktan katlar ve indeks tabloyla ayni kalir`() {
        val db = SchemaDb()
        db.seedV2(lezzet, "Lezzet Okulu", listOf("Mercimek Çorbası", "Börek", "Köfte"))
        db.seedV2(kilic, "Kılıç Ustası", listOf("Kılıç Yapımı", "Bileme"))

        db.apply(IndexMigrations.steps(2))

        assertAll(
            { assertEquals(setOf("lezzet okulu"), db.foldedNames(lezzet), "TurkishFold.fold(name)") },
            { assertEquals(setOf("kilic ustasi"), db.foldedNames(kilic), "ı katlanır, boşluk tek") },
            { assertEquals(5, db.rowsWritten, "beş eski satırın beşi yazılır") },
            { assertTrue(db.ftsConsistent(), "video ile video_fts ayrıştı: ${db.dumpFts()}") },
        )
    }

    @Test
    fun `goc sonrasi yazlanan satirlar da kanal adiyla bulunur - eski triggerlar yeniden kurulur`() {
        val db = SchemaDb()
        db.seedV2(lezzet, "Lezzet Okulu", listOf("Mercimek Çorbası", "Börek"))
        db.apply(IndexMigrations.steps(2))

        // Göçten sonra `store()`: üretim `toEntity` adı katlar; FTS satırı **trigger** yazar.
        db.storeNew(lezzet, "Yeni Tarif")

        assertAll(
            { assertEquals(3, db.search("lezzet").size, "AFTER_INSERT hâlâ tek sütunlu: yeni satır indekste adsız") },
            { assertTrue(db.ftsConsistent(), "tablo ile indeks ayrıştı: ${db.dumpFts()}") },
        )
    }

    @Test
    fun `geri doldurma sütun varken rebuild den once ve triggerlar dusmusken kosar`() {
        val steps = IndexMigrations.steps(2)
        fun pos(pred: (IndexMigrations.Step) -> Boolean) = steps.indexOfFirst(pred)

        val alter = pos { it.sqlOrNull()?.startsWith("ALTER TABLE `video` ADD COLUMN `channel_name_folded`") == true }
        val lastDropTrigger = steps.indexOfLast { it.sqlOrNull()?.startsWith("DROP TRIGGER") == true }
        val backfill = steps.indexOfFirst { it is IndexMigrations.Step.BackfillFoldedChannelNames }
        val dropFts = pos { it.sqlOrNull()?.startsWith("DROP TABLE IF EXISTS `video_fts`") == true }
        val rebuild = pos { it.sqlOrNull()?.contains("VALUES('rebuild')") == true }
        val firstCreateTrigger = steps.indexOfFirst { it.sqlOrNull()?.startsWith("CREATE TRIGGER") == true }

        assertAll(
            { assertTrue(alter >= 0, "ALTER TABLE yok") },
            {
                assertTrue(
                    lastDropTrigger > alter && lastDropTrigger < backfill,
                    "dört eski senkron trigger'ı geri doldurmadan ÖNCE düşmeli: UPDATE satır satır FTS'e " +
                        "yazar, sonra tablo zaten düşüyor (boşuna churn) — konumlar alter=$alter " +
                        "dropTrigger=$lastDropTrigger backfill=$backfill",
                )
            },
            { assertTrue(backfill > alter && backfill < dropFts, "geri doldurma sütun varken, FTS düşmeden önce: $backfill") },
            { assertTrue(dropFts < rebuild && rebuild < firstCreateTrigger, "rebuild yeni tabloda, yeni trigger'lardan önce") },
            {
                val dropped = steps.mapNotNull { it.sqlOrNull()?.dropTriggerName() }.toSet()
                assertEquals(roomFtsSyncTriggerNames(), dropped, "v2'deki dört trigger'ın dördü düşürülmeli")
            },
        )
    }

    // ------------------------------------------------------------ 3 → 4 (onarım)

    @Test
    fun `zaten v3 e gecmis cihazlar icin onarim gocu var`() {
        // Gerçek cihaz: 2→3 geçilmiş; eski satırlar `''`, ticket 71 öncesi taramanın dokunduğu
        // kanalın satırları katlanmış **kimlik**, trigger'lar tek sütunlu kalmış.
        val steps = IndexMigrations.steps(3)
        assertTrue(steps.isNotEmpty(), "3→4 onarım göçü tanımlı olmalı")
        assertAll(
            { assertTrue(steps.none { it.sqlOrNull()?.startsWith("ALTER TABLE") == true }, "sütun zaten var: ALTER yok") },
            { assertTrue(steps.any { it is IndexMigrations.Step.BackfillFoldedChannelNames }, "onarım geri doldurmayı içerir") },
            { assertEquals(listOf(1 to 2, 2 to 3, 3 to 4), IndexMigrations.ALL.map { it.startVersion to it.endVersion }) },
        )

        val db = SchemaDb().corruptV3(lezzet, "Lezzet Okulu", kilic, "Kılıç Ustası")
        assertEquals(
            0,
            db.search("lezzet").size + db.search("kilic ustasi").size,
            "başlangıç: gerçek cihazdaki durum",
        )

        db.apply(steps)

        db.storeNew(lezzet, "Yeni Tarif")
        assertAll(
            { assertEquals(3, db.search("lezzet").size, "eski satırlar + göçten sonra yazılan satır") },
            { assertEquals(2, db.search("kilic ustasi").size, "kimlik yazılmış kanal da gerçek ada döner") },
            { assertEquals(setOf("lezzet okulu"), db.foldedNames(lezzet)) },
            { assertEquals(setOf("kilic ustasi"), db.foldedNames(kilic)) },
            { assertTrue(db.ftsConsistent(), db.dumpFts()) },
        )
    }

    // ------------------------------------------------------------ saf karar

    @Test
    fun `bos adli kanal icin update kosmaz - kimlik degil bos`() {
        val writes = mutableListOf<Pair<String, String>>()
        val updates = IndexMigrations.backfillFoldedChannelNames(
            listOf(
                ChannelNameRow("UCa", ""),
                ChannelNameRow("UCb", "   "),
                ChannelNameRow("UCc", "🎬"),
                ChannelNameRow("UCd", "Kılıç & Ustası"),
            ),
        ) { channelId, folded -> writes += channelId to folded }

        assertEquals(listOf("UCd" to "kilic ustasi"), writes, "yalnız katlanabilir ad yazılır; değer TurkishFold")
        assertEquals(1, updates)
    }

    // --- yardımcılar --------------------------------------------------------

    /** Şema 2.json'daki dört senkron trigger'ının adı; dosya yoksa Room'un sabit adları. */
    private fun roomFtsSyncTriggerNames(): Set<String> {
        val schema = listOfNotNull(System.getProperty("user.dir"), System.getProperty("basedir"))
            .map { File(it, "schemas/dev.eytb.index.room.EytbIndexDatabase/2.json") }
            .firstOrNull { it.isFile }
            ?.readText()
            ?: return setOf(
                "room_fts_content_sync_video_fts_BEFORE_UPDATE",
                "room_fts_content_sync_video_fts_BEFORE_DELETE",
                "room_fts_content_sync_video_fts_AFTER_UPDATE",
                "room_fts_content_sync_video_fts_AFTER_INSERT",
            )
        return Regex("CREATE TRIGGER IF NOT EXISTS `?(room_fts_content_sync_video_fts_\\w+)`?")
            .findAll(schema).map { it.groupValues[1] }.toSet()
    }

    /**
     * `channel` + `video` + `video_fts` + dört senkron trigger'ının **JVM kopyası**.
     *
     * - `channelFolded == null`: sütun henüz yok (v2) ya da trigger indekse yazmadı.
     * - `apply(steps)`: her sabit SQL tanınan biçimiyle yorumlanır; tanınmayan biçim testi düşürür
     *   (taşıyan tablo düşüren/silen bir göç sessizce geçmesin).
     */
    private class SchemaDb {
        private class Video(val id: Long, val channelId: String, val title: String, val titleFolded: String, var channelFolded: String?)

        private class Doc(val titleFolded: String, val channelFolded: String?)

        private val channels = mutableListOf<ChannelNameRow>()
        private val videos = mutableListOf<Video>()
        private val fts = linkedMapOf<Long, Doc>()
        private var ftsColumns = 1

        /** trigger adı → `INSERT INTO video_fts`'e yazdığı sütun sayısı (0 = yalnız siler). */
        private val triggers = linkedMapOf<String, Int>()

        /** Geri doldurma/UPDATE ile gerçekten yazılan `video` satırı sayısı. */
        var rowsWritten = 0
            private set

        init {
            triggers["room_fts_content_sync_video_fts_BEFORE_UPDATE"] = 0
            triggers["room_fts_content_sync_video_fts_BEFORE_DELETE"] = 0
            triggers["room_fts_content_sync_video_fts_AFTER_UPDATE"] = 1
            triggers["room_fts_content_sync_video_fts_AFTER_INSERT"] = 1
        }

        fun seedV2(channelId: String, name: String, titles: List<String>) {
            channels += ChannelNameRow(channelId, name)
            titles.forEach { insert(videos.size + 1L, channelId, it, channelFolded = null) }
        }

        /** Gerçek cihazın v3 hâli: sütun var ama boş/kimlik, indeks iki sütunlu, trigger'lar tek. */
        fun corruptV3(idA: String, nameA: String, idB: String, nameB: String): SchemaDb = apply {
            ftsColumns = 2
            channels += ChannelNameRow(idA, nameA)
            channels += ChannelNameRow(idB, nameB)
            insert(1, idA, "Mercimek Çorbası", channelFolded = "")
            insert(2, idA, "Börek", channelFolded = "")
            insert(3, idB, "Kılıç Yapımı", channelFolded = idB.lowercase())
            insert(4, idB, "Bileme", channelFolded = idB.lowercase())
            // Eski `rebuild` tablodan okumuş: indeks de aynı boş/kimlik değerlerini taşır.
            videos.forEach { v -> fts[v.id] = Doc(v.titleFolded, v.channelFolded) }
        }

        /** Göçden sonra `store()` ile yazılan satır (`toEntity` adı katlar; FTS'i trigger yazar). */
        fun storeNew(channelId: String, title: String) {
            val name = channels.single { it.channelId == channelId }.name
            insert(videos.size + 1L, channelId, title, channelFolded = TurkishFold.fold(name))
        }

        private fun insert(id: Long, channelId: String, title: String, channelFolded: String?) {
            val video = Video(id, channelId, title, TurkishFold.fold(title), channelFolded)
            videos += video
            triggers["room_fts_content_sync_video_fts_AFTER_INSERT"]?.let { columns ->
                fts[id] = Doc(video.titleFolded, if (columns >= 2) video.channelFolded else null)
            }
        }

        /** `UPDATE … SET channel_name_folded = ? WHERE channel_id = ? AND channel_name_folded != ?` + trigger'lar. */
        private fun updateFolded(channelId: String, folded: String) {
            for (video in videos.filter { it.channelId == channelId && it.channelFolded != folded }) {
                if ("room_fts_content_sync_video_fts_BEFORE_UPDATE" in triggers) fts.remove(video.id)
                video.channelFolded = folded
                triggers["room_fts_content_sync_video_fts_AFTER_UPDATE"]?.let { columns ->
                    fts[video.id] = Doc(video.titleFolded, if (columns >= 2) folded else null)
                }
                rowsWritten++
            }
        }

        /** `video_fts MATCH tok1* tok2*` (sütun adı yok, örtük AND) + `JOIN video`. */
        fun search(raw: String): List<String> {
            val terms = TurkishFold.toMatchQuery(raw)?.split(' ')?.map { it.removeSuffix("*") } ?: return emptyList()
            return videos.mapNotNull { video ->
                val doc = fts[video.id] ?: return@mapNotNull null
                val words = (doc.titleFolded + " " + (doc.channelFolded ?: "")).split(' ')
                if (terms.all { term -> words.any { it.startsWith(term) } }) video.title else null
            }
        }

        fun foldedNames(channelId: String): Set<String?> =
            videos.filter { it.channelId == channelId }.map { it.channelFolded }.toSet()

        fun ftsConsistent(): Boolean =
            videos.size == fts.size && videos.all { v -> fts[v.id]?.channelFolded == v.channelFolded }

        fun dumpFts(): String = "video=${videos.map { it.channelFolded }} fts=${fts.map { it.value.channelFolded }}"

        fun apply(steps: List<IndexMigrations.Step>) {
            for (step in steps) {
                val sql = step.sqlOrNull()
                if (sql == null) {
                    if (step !is IndexMigrations.Step.BackfillFoldedChannelNames) fail("bilinmeyen adım: $step")
                    IndexMigrations.backfillFoldedChannelNames(channels) { id, folded -> updateFolded(id, folded) }
                    continue
                }
                val dropTrigger = sql.dropTriggerName()
                when {
                    dropTrigger != null -> triggers.remove(dropTrigger)

                    sql.startsWith("ALTER TABLE `video` ADD COLUMN `channel_name_folded`") ->
                        videos.forEach { it.channelFolded = "" } // `TEXT NOT NULL DEFAULT ''`

                    sql.startsWith("DROP TABLE IF EXISTS `video_fts`") -> fts.clear()

                    sql.startsWith("CREATE VIRTUAL TABLE") -> {
                        assertTrue(sql.contains("`channel_name_folded`"), "iki sütunlu FTS bekleniyordu: $sql")
                        ftsColumns = 2
                    }

                    sql.startsWith("INSERT INTO `video_fts`(`video_fts`) VALUES('rebuild')") -> {
                        fts.clear()
                        videos.forEach { v -> fts[v.id] = Doc(v.titleFolded, if (ftsColumns >= 2) v.channelFolded ?: "" else null) }
                    }

                    sql.startsWith("CREATE TRIGGER IF NOT EXISTS") -> {
                        val name = Regex("""CREATE TRIGGER IF NOT EXISTS `?(\w+)`?""").find(sql)!!.groupValues[1]
                        // SQLite: aynı adla var olan trigger durur, yenisi **yazılmaz**.
                        if (name !in triggers) triggers[name] = if (sql.contains("channel_name_folded")) 2 else 1
                    }

                    else -> fail("tanınmayan göç ifadesi: $sql")
                }
            }
        }
    }
}

private fun IndexMigrations.Step.sqlOrNull(): String? = (this as? IndexMigrations.Step.Sql)?.sql

private fun String.dropTriggerName(): String? =
    Regex("""DROP TRIGGER IF EXISTS `?(\w+)`?""").find(this)?.groupValues?.get(1)
