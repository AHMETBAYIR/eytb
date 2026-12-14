package dev.eytb.index.room

import dev.eytb.index.TurkishFold
import dev.eytb.policy.ChannelId
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll

/**
 * Kanal **yeniden adlandırması** (ticket 47) — `video.channel_name_folded` tazelemesi.
 *
 * ## Neden JVM'de, ve neyin doğru olduğu nerede kanıtlanıyor
 *
 * Gerçek `UPDATE … AND channel_name_folded != ?` ve `video_fts` senkron trigger'ları yalnız
 * Android SQLite'ında koşar: Room `android.database.sqlite` ister, JVM'de xerial'ın yerel
 * kütüphanesi bionic JVM'e yüklenmiyor (`NativeLibraryCall` ölçümü:
 * `VideoSearchTest` sınıf KDoc'u). Bu yüzden kanıt **üç parçaya** bölünüyor ve hiçbiri
 * diğerinin yerine geçmiyor:
 *
 * 1. **Karar** (bu dosya, [FakeVideoTable]): `ChannelNameRefresh.apply` — üretimde
 *    `RoomVideoSearchIndex.track()`'in çağırdığı sınıf. "Ad değişti mi", "katlanmış ad
 *    nedir", "kaç satır yazılır" burada koşuyor.
 * 2. **SQL** ([denetim testleri]): KSP'nin ürettiği `IndexDao_Impl`'den okunan **çalışan**
 *    sorgu — `!=` yükleminin orada olduğu, yani kör bir `UPDATE` olmadığı.
 * 3. **FTS senkronu**: Room'un `schemas/…/3.json`'a yazdığı gerçek trigger DDL'i —
 *    `AFTER UPDATE ON video` indeks satırını `channel_name_folded` ile birlikte yeniden
 *    yazıyor, yani tablo ile `video_fts` ayrışamıyor.
 *
 * Cihazdaki uçtan uca kanıt debug köprüsüyle alınıyor (`allow` ile ad yazma → `index`
 * taraması → `search`): eski adla 0, yeni adla N sonuç.
 */
class ChannelNameRefreshTest {

    private val kanal = ChannelId("UC" + "k".repeat(22))

    // ------------------------------------------------------------------ 1. karar

    @Test
    fun `kanal adi degisince eski adla arama bulmaz yeni adla bulur`() {
        // Ticket'ın senaryosu: `INSERT OR IGNORE` videoları güncellemiyor, ad `channel`'da
        // değişiyor. Çocuk yeni adı yazınca eskiden **hiçbir şey** bulmuyordu.
        val index = FakeVideoTable()
        index.seed(kanal, "Lezzet Okulu", listOf("Mercimek Çorbası", "Börek"))

        assertEquals(2, index.search("lezzet").size, "başlangıç: eski adla bulunuyor")

        val yazilan = index.refresh.apply(kanal, previousName = "Lezzet Okulu", newName = "Mutfak Atölyesi")

        assertEquals(2, yazilan, "kanalın iki videosu da tazelenmeli")
        assertAll(
            { assertEquals(emptyList<String>(), index.search("lezzet"), "eski ad artık bulmamalı") },
            {
                assertEquals(
                    listOf("Börek", "Mercimek Çorbası"),
                    index.search("mutfak atolyesi").sorted(),
                    "yeni adla bulunmalı — kanal adı eşleşmesi tek keşif yolu (#7)",
                )
            },
            // Tek terim de yeter: FTS iki sütunu birden arıyor.
            { assertEquals(2, index.search("mutfak").size) },
        )
    }

    @Test
    fun `ad degismediyse yazma yok`() {
        val index = FakeVideoTable()
        index.seed(kanal, "Lezzet Okulu", listOf("Mercimek Çorbası", "Börek"))

        // Katman 1: `track()` her turda çağrılıyor; ad aynıysa DAO'ya hiç gidilmiyor.
        val sonuc = index.refresh.apply(kanal, previousName = "Lezzet Okulu", newName = "Lezzet Okulu")

        assertNull(sonuc, "ad değişmedi: yazma denenmemeli")
        assertEquals(0, index.statements, "tek bir UPDATE bile koşmamalı")

        // Katman 2: ad "değişti" görünüyor ama satırlar zaten doğru (kısmi kayma sonrası
        // onarım turu). `AND channel_name_folded != ?` yüklemi yazmayı engelliyor.
        val onarim = index.refresh.apply(kanal, previousName = "Başka Ad", newName = "Lezzet Okulu")

        assertEquals(0, onarim, "satırlar zaten güncel: yazılan satır sayısı 0")
        assertEquals(1, index.statements, "sorgu koştu ama yazmadı")
        assertEquals(0, index.rowsWritten, "yazma fırtınası yok")
    }

    @Test
    fun `ad degisince fts ve tablo ayni adi tasir`() {
        // FTS **harici içerik**: iki taraf ayrışırsa arama, tabloda olmayan (ya da tersi)
        // adı eşler. Trigger'ın JVM aynası burada; gerçek DDL aşağıdaki denetim testinde.
        val index = FakeVideoTable()
        index.seed(kanal, "Lezzet Okulu", listOf("Mercimek Çorbası", "Börek"))

        index.refresh.apply(kanal, previousName = "Lezzet Okulu", newName = "Mutfak Atölyesi")

        assertTrue(index.consistent(), "tablo ile video_fts ayrıştı: ${index.dump()}")
        assertEquals(2, index.ftsDocs, "her video satırı için tek FTS belgesi")
        assertEquals(TurkishFold.fold("Mutfak Atölyesi"), index.foldedNames().single())
    }

    // ------------------------------------------------------- 2./3. SQL ve şema

    @Test
    fun `sql yalniz degisen satirlari yazar`() {
        val govde = generatedDaoBody("renameChannelFolded", "channel")
            .also { assumeTrue(it.isNotEmpty(), "KSP çıktısı yok") }

        assertAll(
            // Yön: yalnız bu kanalın satırları.
            { assertTrue(govde.contains("UPDATE video SET channel_name_folded"), govde) },
            { assertTrue(govde.contains("WHERE channel_id = ?"), govde) },
            // **Kör update değil**: eşitsizlik yüklemi çalışan SQL'de.
            { assertTrue(govde.contains("AND channel_name_folded != ?"), govde) },
        )
    }

    @Test
    fun `gercek semada fts guncellemede tazeleniyor`() {
        val schema = schemaText().also { assumeTrue(it != null, "şema dosyası yok") }!!

        // Room'un kurduğu trigger: `video` güncellenince indeks satırı silinip **iki**
        // sütunla (başlık + katlanmış kanal adı) yeniden yazılır.
        assertTrue(
            schema.contains("AFTER UPDATE ON `video`"),
            "FTS senkron trigger'ı yok — video_fts güncellenmez",
        )
        assertNotNull(
            Regex("AFTER UPDATE ON `video`[^\"]*channel_name_folded")
                .find(schema),
            "AFTER UPDATE trigger'ı channel_name_folded'ı yazmıyor: indeks ile tablo ayrışır",
        )
    }

    // ---------------------------------------------------------------- yardımcılar

    /** KSP'nin ürettiği DAO'da tek bir metodun gövdesi (çalışan SQL burada). */
    private fun generatedDaoBody(name: String, next: String): String {
        val roots = listOf(
            "build/generated/ksp/debug/kotlin/dev/eytb/index/room/IndexDao_Impl.kt",
            "build/generated/ksp/debug/java/dev/eytb/index/room/IndexDao_Impl.java",
        )
        val bases = listOfNotNull(System.getProperty("user.dir"), System.getProperty("basedir"))
        val source = roots.firstNotNullOfOrNull { relative ->
            bases.map { File(it, relative) }.firstOrNull { it.isFile }?.readText()
        } ?: return ""

        val start = source.indexOf("fun $name(")
        if (start < 0) return ""
        val end = source.indexOf("fun $next(", start + 1).takeIf { it > start } ?: source.length
        return source.substring(start, end).replace(Regex("\\s+"), " ")
    }

    /** `exportSchema` çıktısı: gerçek DDL, cihazdaki veritabanıyla aynı. */
    private fun schemaText(): String? =
        listOfNotNull(System.getProperty("user.dir"), System.getProperty("basedir"))
            .map { File(it, "schemas/dev.eytb.index.room.EytbIndexDatabase/3.json") }
            .firstOrNull { it.isFile }
            ?.readText()
}

/**
 * `video` + `video_fts` çiftinin **JVM kopyası** — SQL yazma yolunun aynası.
 *
 * Gerçek SQLite bionic JVM'de yüklenmiyor (bkz. test sınıfı KDoc'u), o yüzden burada iki
 * tablo elle tutuluyor ve semantiği iki cümleye indirgeniyor:
 *
 * - `UPDATE video SET channel_name_folded = ? WHERE channel_id = ? AND channel_name_folded != ?`
 *   → eşit olan satıra **yazma yok**, dönen sayı yazılan satır sayısı.
 * - `AFTER UPDATE ON video` trigger'ı → o satırın `video_fts` belgesi yeni adla yeniden yazılır.
 *
 * Arama tarafı gerçek yolu kullanıyor: [TurkishFold.toMatchQuery] (üretimdeki tek sorgu
 * kurucu) ve `unicode61` + `tok*` önek semantiği (iki sütun birlikte).
 */
private class FakeVideoTable {

    private data class Row(val id: Long, val channelId: String, val title: String, var folded: String)

    private data class Doc(val id: Long, val titleFolded: String, var channelFolded: String)

    private val rows = mutableListOf<Row>()
    private val fts = mutableListOf<Doc>()

    /** Kaç `UPDATE` cümlesi koştu ([ChannelNameRefresh] kaç kez yazmaya gitti). */
    var statements = 0
        private set

    /** Kaç satır gerçekten yazıldı (SQL'in döndürdüğü sayı). */
    var rowsWritten = 0
        private set

    val ftsDocs: Int get() = fts.size

    val refresh: ChannelNameRefresh = ChannelNameRefresh { channelId, folded ->
        statements++
        var yazilan = 0
        rows.filter { it.channelId == channelId && it.folded != folded }.forEach { row ->
            row.folded = folded
            // FTS4 harici içerik senkronu: BEFORE UPDATE doc'u siler, AFTER UPDATE yeniden yazar.
            fts.first { it.id == row.id }.channelFolded = folded
            yazilan++
        }
        rowsWritten += yazilan
        yazilan
    }

    fun seed(channel: ChannelId, name: String, titles: List<String>) {
        titles.forEachIndexed { index, title ->
            val id = rows.size + 1L
            rows += Row(id = id, channelId = channel.value, title = title, folded = TurkishFold.fold(name))
            fts += Doc(id = id, titleFolded = TurkishFold.fold(title), channelFolded = TurkishFold.fold(name))
        }
    }

    /** `video_fts MATCH :q` (sütun adı yok) + `JOIN video`, tek sorguda. */
    fun search(query: String): List<String> {
        val match = TurkishFold.toMatchQuery(query) ?: return emptyList()
        val terms = match.split(' ').map { it.removeSuffix("*") }
        return rows
            .mapNotNull { row ->
                val doc = fts.firstOrNull { it.id == row.id } ?: return@mapNotNull null
                val words = (doc.titleFolded + " " + doc.channelFolded).split(' ')
                if (terms.all { term -> words.any { it.startsWith(term) } }) row.title else null
            }
    }

    fun foldedNames(): Set<String> = rows.mapTo(LinkedHashSet()) { it.folded }

    fun consistent(): Boolean =
        rows.size == fts.size &&
            rows.all { row -> fts.first { it.id == row.id }.channelFolded == row.folded }

    fun dump(): String = "rows=${rows.map { it.folded }}, fts=${fts.map { it.channelFolded }}"
}
