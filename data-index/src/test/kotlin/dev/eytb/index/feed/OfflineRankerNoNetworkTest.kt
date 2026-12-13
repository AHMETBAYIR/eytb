package dev.eytb.index.feed

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Yapısal "ağ yok" kanıtı** (ticket 35; ticket 26'nın arama için kullandığı teknik).
 *
 * Bir yorum satırı "çevrimdışı" demek bir kanıt değildir. Kanıt şu: sıralayıcı yolunun
 * **derlenmiş sınıflarında** ağ tiplerinin adı geçmiyor. Bir ağ tipi kullanılsaydı tam
 * nitelikli adı (`java/net/HttpURLConnection`, `okhttp3/…`, `dev/eytb/gate/ContentSource`)
 * sınıf dosyasının sabit havuzuna yazılırdı — KDoc ve yorumlar **derlenmez**, yani
 * burada görünmezler.
 *
 * Korumanın asıl gücü modül sınırıdır: `:data-index` `:net`/`:data-extractor`'a bağlı
 * değil (`data-index/build.gradle.kts`). Bu test o sınırın sıralayıcı yolundaki izini
 * kilitler: biri buraya bir `ContentSource` ya da HTTP istemcisi eklerse kırmızı olur ve
 * kararın **açıkça** verilmesi gerekir (ADR-0008).
 *
 * Sınıf listesi elle tutuluyor: kümeye yeni bir sınıf eklenirse buraya da yazılır, yani
 * "ağı yola sokan yeni dosya" kendini gösterir.
 */
class OfflineRankerNoNetworkTest {

    /** Yasak izler. `Fetcher`/`InnerTube`/`NewPipe` ticket 26'nın listesiyle aynı. */
    private val forbidden = listOf("java/net/", "okhttp", "ContentSource", "Fetcher", "NewPipe", "InnerTube")

    @Test
    fun `derlenmis siralayici siniflarinda ag tipi adi gecmez`() {
        val classes = rankerPathClasses()
        assertTrue(classes.size >= 6, "taranacak sınıf bulunamadı: ${classes.keys}")

        val offenders = classes.flatMap { (name, bytes) ->
            val text = bytes.toString(Charsets.ISO_8859_1)
            forbidden.filter { text.contains(it) }.map { "$name → $it" }
        }

        assertEquals(emptyList<String>(), offenders, "sıralayıcı yolunda ağ izi")
    }

    @Test
    fun `siralayicinin kurucusunda ag nesnesi yok`() {
        // Varsayılan argümanlı kurucu Kotlin'de ikinci (sentetik) bir kurucu üretir:
        // gerçek imza, sentetik olmayan ve en çok parametre alan olandır.
        val constructor = OfflineRanker::class.java.constructors
            .filterNot { it.isSynthetic }
            .maxByOrNull { it.parameterCount }!!

        // Tek parametre: ayarlar (`RankConfig`). Fazlası varsa yol büyümüş.
        assertEquals(listOf(RankConfig::class.java), constructor.parameterTypes.toList())
    }

    @Test
    fun `rank girdisi yalniz yerel tipler`() {
        // Sıralayıcının tek metodu: havuz, geçmiş, allowlist, saat → sıralı liste.
        val rank = OfflineRanker::class.java.declaredMethods.single { it.name == "rank" }
        assertEquals(
            listOf(
                List::class.java,
                List::class.java,
                Set::class.java,
                java.time.Instant::class.java,
            ),
            rank.parameterTypes.toList(),
        )
        assertEquals(RankedFeed::class.java, rank.returnType)
    }

    /**
     * Sıralayıcı yolunun **derlenmiş** sınıfları (ad → baytlar).
     *
     * Birim testlerinde sınıflar bir dizinden değil `classes.jar`'dan gelebiliyor
     * (`runtime_library_classes_jar`); iki biçim de okunuyor.
     */
    private fun rankerPathClasses(): Map<String, ByteArray> {
        val prefixes = listOf(
            "OfflineRanker",
            "RankConfig",
            "RankedFeed",
            "RankMetrics",
            "WatchSignal",
            "WatchState",
            "FeedLanes",
            "FeedAssemblyKt",
            "FeedFiltersKt",
            "FeedCache",
            "ChannelNameRoundKt",
        ).map { "dev/eytb/index/feed/$it" }

        val url = OfflineRanker::class.java.getResource("/dev/eytb/index/feed/OfflineRanker.class")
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
                    .associate { file -> file.name to file.readBytes() }
            }

            else -> emptyMap()
        }
    }
}
