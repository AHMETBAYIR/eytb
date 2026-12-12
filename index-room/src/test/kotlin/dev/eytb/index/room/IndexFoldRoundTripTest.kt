package dev.eytb.index.room

import dev.eytb.gate.VideoSummary
import dev.eytb.index.TurkishFold
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll

/**
 * **Yazma ve sorgu yolu aynı katlamadan geçiyor mu?**
 *
 * Bu dosya indeksin en kritik sessiz hatasını kovalıyor: indekslenen metin ile sorgunun
 * farklı fonksiyonlardan geçmesi. `unicode61` `ı ↔ i` eşlemesini yapmadığı için
 * `Kılıç` indekste `kılıc` kalır ve çocuk `kilic` yazınca hiçbir şey bulamaz
 * (`docs/research/ticket-06-local-index.md` §2.1).
 *
 * Room gerekmiyor: FTS4'ün `tok* AND tok*` semantiği katlanmış metin üzerinde
 * burada birebir taklit ediliyor; gerçek `MATCH` cihazda ayrıca doğrulandı
 * (`androidTest/LocalSqliteFtsTest`).
 */
class IndexFoldRoundTripTest {

    private val channel = ChannelId("UC" + "a".repeat(22))

    /** Gerçek Türkçe başlıklar — rapor §2.1 ve ticket'taki örnekler. */
    private val titles = listOf(
        "Kılıç Ustası",
        "Şişli'de Bir Gün",
        "İĞDIR'da Kış",
        "IŞIK Hızı",
        "ÖĞÜN Vakti",
        "Çocuklar İçin Kodlama",
        "ıspanak sevmeyen çocuk",
    )

    @Test
    fun `indekslenen sutun katlanmis basliktir`() {
        val entities = titles.map { summary(it).toEntity(channel, verified = false, now = 1_000) }

        assertAll(
            titles.zip(entities) { title, entity ->
                assertEquals(TurkishFold.fold(title), entity.titleFolded, "katlama: $title")
            },
            // Gösterim başlığı **orijinal** kalır: çocuk "Kılıç" yazısını bozuk görmez.
            { assertEquals("Kılıç Ustası", entities[0].title) },
        )
    }

    @Test
    fun `cocugun yazdigi dort farkli kilic varyanti da bulur`() {
        val indexed = TurkishFold.fold("Kılıç Ustası")

        assertAll(
            { assertTrue(matches(indexed, "kilic"), "kilic") },
            { assertTrue(matches(indexed, "kılıç"), "kılıç") },
            { assertTrue(matches(indexed, "KILIC"), "KILIC") },
            { assertTrue(matches(indexed, "KİLİÇ"), "KİLİÇ") },
            { assertTrue(matches(indexed, "kilic ust"), "önek + ikinci kelime") },
            // Ekler: `kılıçlar` → `kiliclar`, `kilic*` eşleşir (sondaki `*` şart).
            { assertTrue(matches(indexed, "kılıçlar")) },
            { assertFalse(matches(indexed, "kalkan")) },
        )
    }

    @Test
    fun `diger turkce basliklar da ascii klavyeden bulunur`() {
        assertAll(
            { assertTrue(matches(TurkishFold.fold("Şişli'de Bir Gün"), "sisli")) },
            { assertTrue(matches(TurkishFold.fold("İĞDIR'da Kış"), "igdir")) },
            { assertTrue(matches(TurkishFold.fold("IŞIK Hızı"), "isik")) },
            { assertTrue(matches(TurkishFold.fold("ÖĞÜN Vakti"), "ogun")) },
            { assertTrue(matches(TurkishFold.fold("Çocuklar İçin Kodlama"), "cocuklar")) },
            { assertTrue(matches(TurkishFold.fold("ıspanak sevmeyen çocuk"), "ispanak")) },
        )
    }

    @Test
    fun `bos ve tek harfli sorgu calistirilmaz`() {
        assertAll(
            { assertNull(RoomVideoSearchIndex.searchMatchQuery("")) },
            { assertNull(RoomVideoSearchIndex.searchMatchQuery("   ")) },
            { assertNull(RoomVideoSearchIndex.searchMatchQuery("\"*()-")) },
        )
    }

    @Test
    fun `kullanici girdisinden fts operatoru sizamaz`() {
        // Tehlikeli girdiler: tırnak, yıldız, NEAR, OR, eksi, SQL yorumu, noktalı virgül.
        val hostile = listOf(
            "NEAR(",
            "a\"b*",
            "cocuk OR sark*",
            "\"*()-",
            "' OR 1=1 --",
            "kilic; DROP TABLE video;--",
            "title_folded:kilic",
            "^kilic",
        )

        val safe = Regex("[a-z0-9]+\\*")

        for (input in hostile) {
            val query = RoomVideoSearchIndex.searchMatchQuery(input)
            if (query == null) continue
            // Tek geçerli biçim: `tok*` parçaları, aralarında tam olarak ` AND `.
            for (token in query.split(" AND ")) {
                assertTrue(safe.matches(token), "sızan operatör: '$input' → '$query'")
            }
        }

        assertAll(
            { assertEquals("near*", RoomVideoSearchIndex.searchMatchQuery("NEAR(")) },
            { assertEquals("a* AND b*", RoomVideoSearchIndex.searchMatchQuery("a\"b*")) },
            // `OR` operatör değil, sıradan bir terim olur: indekste "or" geçen başlık varsa bulunur.
            { assertEquals("cocuk* AND or* AND sark*", RoomVideoSearchIndex.searchMatchQuery("cocuk OR sark*")) },
            // SQL parçası da FTS operatörü de terimleşir: 'drop' bir arama kelimesi olur.
            { assertEquals("kilic* AND drop* AND table* AND video*", RoomVideoSearchIndex.searchMatchQuery("kilic; DROP TABLE video;--")) },
        )
    }

    @Test
    fun `sql parametresi olarak baglanir - metin sorguya gomulmez`() {
        // Sorguya gömülseydi bu tek tırnak SQL'i kırardı; bağlı parametrede zararsız.
        val typed = "'; DELETE FROM video_fts; --"
        val query = RoomVideoSearchIndex.searchMatchQuery(typed)

        assertEquals("delete* AND from* AND video* AND fts*", query)
    }

    private fun summary(title: String): VideoSummary = VideoSummary(
        videoId = VideoId("vid-" + title.hashCode()),
        channelId = channel,
        title = title,
        durationSeconds = 300,
        thumbnailUrl = null,
        isShort = null,
    )

    /** FTS4 `tok1* AND tok2*` semantiğinin katlanmış metin üzerindeki modeli. */
    private fun matches(foldedIndexText: String, typed: String): Boolean {
        val query = RoomVideoSearchIndex.searchMatchQuery(typed) ?: return false
        val tokens = foldedIndexText.split(" ").filter { it.isNotEmpty() }
        return query.split(" AND ").all { term ->
            val prefix = term.removeSuffix("*")
            tokens.any { it.startsWith(prefix) }
        }
    }
}
