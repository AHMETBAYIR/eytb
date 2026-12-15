package dev.eytb.index.room

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.fail

/**
 * #16 — **tek transaction**: çok adımlı yazma/okuma ya bütünüyle görünür ya hiç.
 *
 * ## Neden `AtomicUnit`, neden `RoomVideoSearchIndex` değil
 *
 * Gerçek `db.runInTransaction` yalnız Android SQLite'ında koşar; `index-room` JVM
 * testlerinde Room açılamıyor (`ChannelNameRefreshTest` KDoc'u: bionic JVM'de yerel
 * kütüphane yüklenmiyor). Bu yüzden kanıt **sözleşme düzeyinde**: üretimde
 * `RoomVideoSearchIndex` (`removeChannel`/`store`/`upsert`/`track` ve artık `load`/`save`/
 * `status`) ile `SqliteBudgetJournal.read()` aynı başlangıç/bitiş sözleşmesini kullanıyor;
 * buradaki sahte çalıştırıcı o sözleşmenin **ne** yaptığını kilitliyor.
 */
class AtomicUnitTest {

    /**
     * Sahte depo: pencere içindeki değişiklikler `pending`'de birikir, pencere **başarıyla**
     * kapanırsa görünür olur; blok hata verirse hiçbiri kalmaz (rollback).
     */
    private class FakeStore {
        val committed = mutableListOf<String>()

        val window: (() -> Unit) -> Unit = { block ->
            val pending = mutableListOf<String>()
            pendingSink = pending
            try {
                block()
                committed += pending
            } finally {
                pendingSink = null
            }
        }

        private var pendingSink: MutableList<String>? = null

        fun write(step: String) {
            pendingSink?.add(step) ?: error("pencere dışında yazma: $step")
        }
    }

    /**
     * `removeChannel()` iki yazmadır (videoları sil + kanalı tombstone'la). Ayrı ayrı
     * yazılsalardı bir çökme arada kalır, "kanal gitti ama videolar duruyor" hâli doğardı.
     */
    @Test
    fun `cok adimli yazim tek transaction`() {
        val store = FakeStore()
        val atomic = AtomicUnit(store.window)

        atomic.run {
            store.write("videolar silindi")
            store.write("kanal tombstone")
        }

        assertEquals(listOf("videolar silindi", "kanal tombstone"), store.committed)
        assertEquals(1, atomic.windows, "iki adım **tek** pencerede koşmalı")
    }

    /** İkinci adım patlarsa birinci adım **kalmaz**: yarım göç/yazma yok. */
    @Test
    fun `cok adimli yazim yarim kalmaz`() {
        val store = FakeStore()
        val atomic = AtomicUnit(store.window)

        val failed = runCatching {
            atomic.run {
                store.write("videolar silindi")
                error("ikinci adım düştü")
            }
        }

        assertTrue(failed.isFailure, "hata yukarı gitmeli (sessizce yutulmamalı)")
        assertTrue(store.committed.isEmpty(), "yarım yazma görünür olmamalı: ${store.committed}")
    }

    /**
     * Bütçe defteri okuması: **çıpa** ve **dakika satırları** iki ayrı sorgudur. Ayrı
     * koşarlarsa arada düşen bir `commit()` tutarsız çift üretir — çıpa eski oturumdan,
     * dakikalar yeni oturumdan. Pencerede okunan çift **aynı ana** aittir.
     */
    @Test
    fun `butce defteri okumasi tek transaction`() {
        var anchor = 100L
        var minutes = 5L
        var inWindow = false
        val deferred = mutableListOf<() -> Unit>()

        val window: (() -> Unit) -> Unit = { block ->
            inWindow = true
            try {
                block()
            } finally {
                inWindow = false
                deferred.forEach { it() }
                deferred.clear()
            }
        }

        fun commit() {
            val write = { anchor += 1; minutes += 5 }
            // Pencere açıkken yazma **bekler**: okunan çift bölünmez.
            if (inWindow) deferred += write else write()
        }

        val atomic = AtomicUnit(window)
        val pair = atomic.run {
            val readAnchor = anchor // 1. sorgu
            commit() // araya giren bütçe yazımı
            val readMinutes = minutes // 2. sorgu
            readAnchor to readMinutes
        }

        assertEquals(100L to 5L, pair, "okunan çift aynı ana ait olmalı (torn read yok)")
        assertEquals(1, atomic.windows)
        // Yazma kaybolmadı, pencere kapandıktan sonra uygulandı.
        assertEquals(101L, anchor)
        assertEquals(10L, minutes)
    }

    /** Pencere dışı yazma sessizce kabul edilmez: sözleşme çağıranın sorumluluğu. */
    @Test
    fun `pencere disi yazma hata verir`() {
        val store = FakeStore()
        val atomic = AtomicUnit(store.window)

        assertTrue(
            runCatching { store.write("pencere dışı") }.isFailure,
            "pencere dışı yazma sessizce kabul edilmemeli",
        )
        assertEquals(0, atomic.windows)
    }

    companion object {
        /** Şema JSON'larının test çalışma dizinine göre yeri (Gradle modül dizininden koşar). */
        val SCHEMA_DIR = java.io.File("schemas/dev.eytb.index.room.EytbIndexDatabase")
    }
}

/**
 * #16 — **göç testleri**: `goc satirlari korur`.
 *
 * Üç göç (v1→v2, v2→v3, v3→v4) için aynı ölçüt: bir satırın **bütün eski sütunları** göçten
 * sonra da aynı değerle durur; hiçbir satır taşıyan tablo düşmez. "İstisna fırlatmadı" demek
 * kanıt değil — yıkıcı göç de istisna fırlatmaz, satırları siler.
 */
class IndexMigrationTest {

    private val schemaDir = AtomicUnitTest.SCHEMA_DIR

    private fun columnsByTable(version: Int): Map<String, Set<String>> {
        val file = java.io.File(schemaDir, "$version.json")
        require(file.isFile) { "şema yok: ${file.absolutePath}" }
        val parts = file.readText().split("\"tableName\": \"")
        val result = LinkedHashMap<String, MutableSet<String>>()
        for (part in parts.drop(1)) {
            val table = part.substringBefore('"')
            val columns = result.getOrPut(table) { LinkedHashSet() }
            Regex("\"columnName\": \"(\\w+)\"").findAll(part).forEach { columns += it.groupValues[1] }
        }
        return result
    }

    /**
     * Göç ifadelerini **satırlara** uygular ve satırları döner.
     *
     * Yalnız tanınan ifade biçimleri: `ADD COLUMN`, türetilmiş FTS tablosunun
     * `DROP TABLE`, `CREATE VIRTUAL TABLE`/`INSERT … rebuild`, `CREATE TRIGGER` ve
     * `DROP TRIGGER` (trigger'lar türetilmiş FTS senkronunu yönetir, satır taşımaz). Başka
     * bir ifade (ör. `DELETE FROM video`) testi **düşürür**: satır koruyup korumadığı
     * bilinmeyen bir göç sessizce geçmemeli.
     */
    private fun applyStatements(
        rows: Map<String, List<Map<String, String?>>>,
        statements: List<String>,
    ): Map<String, List<Map<String, String?>>> {
        val current: MutableMap<String, MutableList<Map<String, String?>>> =
            rows.mapValues { it.value.toMutableList() }.toMutableMap()
        val add = Regex("""ALTER TABLE `?(\w+)`? ADD COLUMN `?(\w+)`?""")
        val drop = Regex("""DROP TABLE IF EXISTS `?(\w+)`?""")

        for (statement in statements) {
            when {
                add.containsMatchIn(statement) -> {
                    val match = add.find(statement)!!
                    val table = match.groupValues[1]
                    val column = match.groupValues[2]
                    val notNull = statement.contains("NOT NULL")
                    val default = Regex("""DEFAULT '([^']*)'""").find(statement)?.groupValues?.get(1)
                    val tableRows = current[table] ?: fail("göç var olmayan tabloya yazıyor: $table")
                    tableRows.replaceAll { row -> row + (column to if (notNull) default else null) }
                }

                drop.containsMatchIn(statement) -> {
                    val table = drop.find(statement)!!.groupValues[1]
                    // Yalnız **türetilmiş** indeks tablosu düşebilir; kaynağı `video` duruyor
                    // ve `rebuild` ile yeniden üretiliyor.
                    assertTrue(
                        table == "video_fts",
                        "satır taşıyan tablo düşürülmemeli: $table",
                    )
                    current.remove(table)
                }

                statement.startsWith("CREATE VIRTUAL TABLE") ||
                    statement.startsWith("INSERT INTO") ||
                    statement.startsWith("CREATE TRIGGER") ||
                    statement.startsWith("DROP TRIGGER") -> Unit

                else -> fail("tanınmayan göç ifadesi: $statement")
            }
        }
        return current
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = [1, 2, 3])
    fun `goc satirlari korur`(from: Int) {
        val statements = IndexMigrations.statements(from)
        assertTrue(statements.isNotEmpty(), "v$from → v${from + 1} göçü tanımlı olmalı")

        val before = columnsByTable(from)
        val after = columnsByTable(from + 1)

        // 1) Şema düzeyinde: hiçbir tablo/sütun kaybolmaz.
        for ((table, columns) in before) {
            val next = after[table] ?: fail("v${from + 1}'te tablo düştü: $table")
            assertTrue(
                next.containsAll(columns),
                "v${from + 1} $table eski sütunları korumalı, eksik: ${columns - next}",
            )
        }

        // 2) Satır düzeyinde: v$from satırı göçten sonra aynı değerlerle durur.
        val rows = before.mapValues { (table, columns) ->
            listOf(columns.associateWith<String, String?> { "$table::$it" })
        }
        val migrated = applyStatements(rows, statements)

        val surviving = migrated.filterKeys { it != "video_fts" }
        assertEquals(
            before.keys - "video_fts",
            surviving.keys,
            "satır taşıyan tablolar korunmalı",
        )
        for ((table, tableRows) in surviving) {
            assertEquals(1, tableRows.size, "$table satır sayısı korunmalı")
            for ((column, value) in rows.getValue(table).single()) {
                assertEquals(
                    value,
                    tableRows.single()[column],
                    "$table.$column değeri korunmalı",
                )
            }
        }

        // 3) Eklenen her sütun **hedef şemada** olmalı: uydurma sütun yazılmıyor.
        val added = migrated.flatMap { (table, tableRows) ->
            (tableRows.single().keys - rows.getValue(table).single().keys).map { table to it }
        }
        for ((table, column) in added) {
            assertTrue(
                after.getValue(table).contains(column),
                "göç v${from + 1} şemasında olmayan sütun ekliyor: $table.$column",
            )
        }
    }

    /** Göç zinciri kayıtlı: `EytbIndexDatabase.open` bunları Room'a veriyor. */
    @Test
    fun `goc zinciri eksiksiz`() {
        assertEquals(
            listOf(1 to 2, 2 to 3, 3 to 4),
            IndexMigrations.ALL.map { it.startVersion to it.endVersion },
        )
    }
}
