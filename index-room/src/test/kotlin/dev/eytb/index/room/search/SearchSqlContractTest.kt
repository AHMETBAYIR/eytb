package dev.eytb.index.room.search

import dev.eytb.index.room.IndexDigest
import dev.eytb.index.room.SearchPage
import dev.eytb.index.room.SearchState
import dev.eytb.index.room.SearchStore
import dev.eytb.index.room.VideoSearch
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll
import org.junit.jupiter.api.Assumptions.assumeTrue

/**
 * Arama yolunun **iki yapısal değişmezi** — çalıştırmadan, biçimden:
 *
 * 1. **Sorgu allowlist ile süzülür.** Süzme Kotlin'de değil `WHERE` cümlesinde; cümle
 *    kaybolursa sorgu *hiç satır* döndürmez (fail-closed), Kotlin `filter { }` satırı
 *    kaybolursa sonuç sessizce allowlist dışına taşardı.
 * 2. **Ağ katmanı arama yolundan erişilemez.** [VideoSearch]'ün kurucusunda ağ nesnesi
 *    alacak parametre yok, [SearchStore]'un tek metodu yalnız özet döndürür, ve derlenmiş
 *    sınıflarda ağ tipinin **adı bile geçmez**.
 *
 * Neden derleme zamanında değil de testte: Kotlin'de "bu sınıf şu türü görmesin" diye bir
 * dil kuralı yok. Asıl koruma modül sınırıdır (`:index-room`, `:net` ve `:data-extractor`'a
 * bağlı değil — `index-room/build.gradle.kts`); bu test o sınırın arama yolundaki izini
 * kilitler. Bir gün biri aramaya bir `ContentSource` eklerse burası kırmızı olur ve kararın
 * **açıkça** verilmesi gerekir (ADR-0003).
 *
 * SQL, `@Query` anotasyonundan **okunamaz**: Room'un anotasyonu `RetentionPolicy.CLASS`
 * (ölçüldü: `room-common-jvm-2.8.5.jar`), yani çalışma anında görünmez. Bu yüzden KSP'nin
 * ürettiği `IndexDao_Impl` okunuyor — test edilen şey zaten **çalışan** SQL.
 */
class SearchSqlContractTest {

    // -------------------------------------------------------------------- 1. kapsam

    @Test
    fun `uretilen sorgu kanal allowlisti ile suzulur`() {
        val scoped = generatedDaoSource().also { assumeTrue(it != null, "KSP çıktısı yok") }!!
            .let(::methodBodyOf).getValue("searchScoped")

        assertAll(
            { assertTrue(scoped.contains("WHERE video_fts MATCH"), scoped) },
            // Süzme SQL'de: kanal kimliği tek `IN` listesi, tek bağlı parametre kümesi.
            { assertTrue(scoped.contains("AND v.channel_id IN ("), scoped) },
            { assertTrue(scoped.contains("ORDER BY"), scoped) },
            { assertTrue(scoped.contains("LIMIT"), scoped) },
            // FTS ifadesine `AND` **yazılmıyor**; buradaki `AND` süzme cümlesinin SQL'i.
            { assertFalse(scoped.contains("MATCH ? AND"), "MATCH'e AND sızmış") },
        )
    }

    @Test
    fun `kapsamsiz arama yolu ayrica duruyor`() {
        val plain = generatedDaoSource().also { assumeTrue(it != null, "KSP çıktısı yok") }!!
            .let(::methodBodyOf).getValue("search")

        assertAll(
            { assertTrue(plain.contains("WHERE video_fts MATCH"), plain) },
            // Kapsamsız sorgu yalnız yazma/backfill tarafının aracı; arama ekranı onu kullanmıyor.
            { assertFalse(plain.contains("channel_id IN ("), "kapsamsız sorgu arama ekranında kullanılmamalı") },
        )
    }

    // ------------------------------------------------------------------ 2. ağ yok

    @Test
    fun `arama yolunun kurucusunda ag nesnesi yok`() {
        // Varsayılan argümanlı kurucu Kotlin'de ikinci (sentetik) bir kurucu üretir:
        // gerçek imza, sentetik olmayan ve en çok parametre alan olandır.
        val constructor = VideoSearch::class.java.constructors
            .filterNot { it.isSynthetic }
            .maxByOrNull { it.parameterCount }!!
        val parameterTypes = constructor.parameterTypes.toList()

        // Tek depo yüzeyi + canlı allowlist + canlı sayaç + sınır. Fazlası varsa yol büyümüş.
        assertEquals(
            listOf(SearchStore::class.java, Function0::class.java, Function0::class.java, Int::class.javaPrimitiveType),
            parameterTypes,
        )

        // Depo yüzeyi **tek** metot: `search`. Genişlerse ağ için bir kapı açılmış olabilir.
        val storeMethods = SearchStore::class.java.declaredMethods.filterNot { it.isSynthetic }
        assertEquals(1, storeMethods.size, "SearchStore genişledi: ${storeMethods.map { it.name }}")
        assertAll(
            { assertEquals(List::class.java, storeMethods.single().returnType) },
            {
                assertEquals(
                    listOf(String::class.java, List::class.java, Int::class.javaPrimitiveType),
                    storeMethods.single().parameterTypes.toList(),
                )
            },
        )
    }

    @Test
    fun `derlenmis arama yolunda ag tipi adi gecmez`() {
        // Bir ağ tipi kullanılsaydı tam nitelikli adı (`java/net/HttpURLConnection`,
        // `dev/eytb/gate/ContentSource`, `okhttp3/…`) sınıf dosyasının sabit havuzuna
        // yazılırdı. KDoc ve yorumlar derlenmez; yani burada görünmezler.
        val forbidden = listOf("java/net/", "okhttp", "ContentSource", "Fetcher", "NewPipe", "InnerTube")

        val classes = searchPathClasses()
        assertTrue(classes.size >= 6, "taranacak sınıf bulunamadı: ${classes.keys}")

        val offenders = classes.flatMap { (name, bytes) ->
            val text = bytes.toString(Charsets.ISO_8859_1)
            forbidden.filter { text.contains(it) }.map { "$name → $it" }
        }

        assertTrue(offenders.isEmpty(), "arama yolunda ağ izi: $offenders")
    }

    // ------------------------------------------------- 3. modül sınırı (yokluk kanıtı)

    @Test
    fun `arama modulu ag modullerine bagli degil`() {
        // Ağ yasağı en sert yerde: **bağımlılık listesinde**. `:index-room` yalnız
        // `:data-index` + Room'a bağlı; `:net`/`:data-extractor`/`okhttp` girerse arama
        // sessizce çevrimdışı olmaktan çıkar (ADR-0003). Aşağıdaki "derlenmiş sınıflarda
        // ağ tipi adı geçmez" testi o günün *sonucunu*, bu test *niyeti* kilitliyor.
        val module = listOfNotNull(System.getProperty("user.dir"), System.getProperty("basedir"))
            .map { File(it, "build.gradle.kts") }
            .firstOrNull { it.isFile }
        assumeTrue(module != null, "modül build dosyası yok")

        val forbidden = listOf(":net", ":data-extractor", "okhttp", "jsoup", "HttpURLConnection")
        val offenders = forbidden.filter { module!!.readText().contains(it) }
        assertTrue(offenders.isEmpty(), "index-room'a ağ bağımlılığı girmiş: $offenders")
    }

    // --- yardımcılar --------------------------------------------------------

    /** KSP'nin ürettiği DAO gövdesi; iki olası varyant dizini denenir. */
    private fun generatedDaoSource(): String? {
        val roots = listOf(
            "build/generated/ksp/debug/kotlin/dev/eytb/index/room/IndexDao_Impl.kt",
            "build/generated/ksp/debug/java/dev/eytb/index/room/IndexDao_Impl.java",
        )
        // `user.dir` Gradle test JVM'inde modül dizinidir.
        val bases = listOfNotNull(System.getProperty("user.dir"), System.getProperty("basedir"))
        return roots.firstNotNullOfOrNull { relative ->
            bases.map { File(it, relative) }.firstOrNull { it.isFile }?.readText()
        }
    }

    /**
     * Üretilen DAO'daki metot gövdeleri: `search` ve `searchScoped`.
     *
     * SQL'in kendisi gövdede parça parça birleştiriliyor (`_stringBuilder.append(...)`),
     * ama **test edilen şey** tam olarak bu: çalışan sorgunun hangi cümlelerden oluştuğu.
     */
    private fun methodBodyOf(source: String): Map<String, String> {
        val markers = listOf("searchScoped", "search")
        return markers.associateWith { name ->
            val start = source.indexOf("fun $name(")
            if (start < 0) return@associateWith ""
            val rest = source.substring(start + 1)
            val nextMethod = Regex("\\n  (public|private|internal) override fun ").find(rest)
            val end = nextMethod?.range?.first ?: rest.length
            rest.substring(0, end).replace(Regex("\\s+"), " ")
        }
    }

    /**
     * Arama yolunun **derlenmiş** sınıfları (ad → baytlar).
     *
     * Liste elle tutuluyor: kümeye yeni bir sınıf eklenirse buraya da yazılır, yani "ağı
     * yola sokan yeni dosya" kendini gösterir. Birim testlerinde sınıflar bir dizinden
     * değil `classes.jar`'dan geliyor (`runtime_library_classes_jar`), iki biçim de okunuyor.
     */
    private fun searchPathClasses(): Map<String, ByteArray> {
        val prefixes = listOf(
            VideoSearch::class.java.simpleName,
            SearchStore::class.java.simpleName,
            "RoomSearchStore",
            SearchPage::class.java.simpleName,
            IndexDigest::class.java.simpleName,
            "SearchState",
            "SearchKey",
            "SearchView",
            "SearchScreenState",
        ).map { "dev/eytb/index/room/$it" }

        val url = SearchStore::class.java.getResource("/dev/eytb/index/room/SearchStore.class")
            ?: return emptyMap()

        return when (url.protocol) {
            "jar" -> {
                val connection = (url.openConnection() as java.net.JarURLConnection).apply { useCaches = false }
                connection.jarFile.use { jar ->
                    jar.entries().asSequence()
                        .filter { !it.isDirectory }
                        .filter { entry -> prefixes.any { entry.name.startsWith(it) } }
                        .associate { entry -> entry.name to jar.getInputStream(entry).use { it.readBytes() } }
                }
            }

            "file" -> {
                val dir = File(url.toURI()).parentFile ?: return emptyMap()
                dir.listFiles().orEmpty()
                    .filter { it.isFile && it.name.endsWith(".class") }
                    .filter { file -> prefixes.any { file.name.startsWith(it.substringAfterLast('/')) } }
                    .associate { file -> file.name to file.readBytes() }
            }

            else -> emptyMap()
        }
    }
}
