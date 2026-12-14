package dev.eytb.index.room.search

import dev.eytb.gate.VideoSummary
import dev.eytb.index.TurkishFold
import dev.eytb.index.room.IndexDigest
import dev.eytb.index.room.IndexStatus
import dev.eytb.index.room.SearchPage
import dev.eytb.index.room.SearchState
import dev.eytb.index.room.SearchStore
import dev.eytb.index.room.SearchView
import dev.eytb.index.room.VideoSearch
import dev.eytb.index.room.searchNote
import dev.eytb.index.room.searchView
import dev.eytb.index.room.toEntity
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll

/**
 * Arama ekranının **sorgu yolu** — JVM'de, emülatörsüz.
 *
 * ## Neden FTS4 burada taklit ediliyor, ve bu neden yeterli
 *
 * Cihaz olmadan gerçek `MATCH` çalıştırılamaz: Room `android.database.sqlite` ister, JVM'de
 * xerial/glibc yerel kütüphanesi bionic JVM'e yüklenmez (ölçüldü: `NativeLibraryNotFoundException:
 * os.name=Linux-Android, os.arch=aarch64`). Gerçek SQLite kanıtı bu yüzden iki yerde duruyor:
 *
 * 1. `androidTest/LocalFtsIndexDeviceTest` — gerçek Android SQLite'ı, `MATCH`, trigger'lar.
 * 2. Bu dosyanın `FTS4` yardımcısı: yazma yolu (`VideoSummary.toEntity` → `title_folded`)
 *    ile sorgu yolu ([VideoSearch] → [TurkishFold.toMatchQuery]) arasındaki **turu** koşar;
 *    ölçüt olarak aşağıda kaydedilmiş gerçek SQLite çıktısı kullanılır.
 *
 * Ölçüm (gerçek SQLite 3.55.0, `fts4` + `tokenize=unicode61 'remove_diacritics=1'`, aynı
 * katlanmış sütun, 2026-12-13):
 *
 * ```
 * 'kilic'              → 'kilic*'                  → 2 satır (Kılıç Ustası, Kılıçlar Vadisi)
 * 'KİLİÇ' / 'kılıç'    → 'kilic*'                  → 2 satır  (simetrik katlama)
 * 'kilic ust'          → 'kilic* ust*'             → 1 satır  (örtük AND)
 * 'kilic ustasi'       → 'kilic* ustasi*'          → 1 satır
 * 'kilic ustasi balik' → 'kilic* ustasi* balik*'   → 0 satır  (terimlerin **hepsi** zorunlu)
 * 'sisli gun'          → 'sisli* gun*'             → 1 satır
 * ```
 *
 * Not: masaüstü SQLite'ta `'kilic* AND ustasi*'` **1** satır döner (AND operatör olarak
 * çalışıyor); Android platform SQLite'ında 0 döner. Bu fark **platforma özgüdür** ve JVM
 * testiyle yakalanamaz — bu yüzden `AND` yasağı ayrıca cihaz testinde ve
 * `room.SearchSqlContractTest`'te kilitli.
 */
class VideoSearchTest {

    private val alpha = ChannelId("UC" + "a".repeat(22))
    private val beta = ChannelId("UC" + "b".repeat(22))

    /** Gerçek Türkçe başlıklar — katlama turunun malzemesi. */
    private val titles = listOf(
        "Kılıç Ustası",
        "Kılıçlar Vadisi",
        "Şişli'de Bir Gün",
        "İĞDIR'da Kış",
        "ıspanak sevmeyen çocuk",
    )

    // -----------------------------------------------------------------------------
    // 1. Türkçe katlama turu: yazma yolu → indeks sütunu → sorgu yolu → isabet
    // -----------------------------------------------------------------------------

    @Test
    fun `kilic yazan cocuk Kilic Ustasi ve Kiliclar Vadisi bulur`() {
        val search = searchOf(rows = indexRows(alpha, titles), allowList = setOf(alpha))

        // Ekranda **orijinal** başlıklar görünür: çocuk "Kilic" değil "Kılıç" okur.
        assertEquals(
            listOf("Kılıç Ustası", "Kılıçlar Vadisi"),
            (search.search("kilic").state as SearchState.Results).videos.map { it.title },
        )
    }

    @Test
    fun `dort yazim da ayni sonucu verir`() {
        val search = searchOf(rows = indexRows(alpha, titles), allowList = setOf(alpha))
        val hits = listOf("kilic", "KILIC", "KİLİÇ", "kılıç").map { text ->
            (search.search(text).state as SearchState.Results).videos.map { it.videoId.value }
        }
        assertEquals(1, hits.distinct().size, "yazımlar ayrıştı: $hits")
        assertEquals(2, hits.first().size)
    }

    @Test
    fun `unicode61 in katlamadigi harfler de bulunur`() {
        val search = searchOf(rows = indexRows(alpha, titles), allowList = setOf(alpha))

        assertAll(
            { assertEquals(listOf("Şişli'de Bir Gün"), titlesOf(search, "sisli")) },
            { assertEquals(listOf("İĞDIR'da Kış"), titlesOf(search, "igdir")) },
            { assertEquals(listOf("ıspanak sevmeyen çocuk"), titlesOf(search, "ispanak")) },
            { assertEquals(emptyList<String>(), titlesOf(search, "igdir kis sevmez")) },
        )
    }

    // -----------------------------------------------------------------------------
    // 2. Çok kelime = örtük AND (FTS4'te `AND` operatörü yok)
    // -----------------------------------------------------------------------------

    @Test
    fun `cok kelimeli sorgu terimlerin hepsini arar`() {
        val search = searchOf(rows = indexRows(alpha, titles), allowList = setOf(alpha))

        assertEquals(listOf("Kılıç Ustası"), titlesOf(search, "kilic ust"))
        assertEquals(listOf("Kılıç Ustası"), titlesOf(search, "kilic ustasi"))
        // İkinci kelime hiçbir başlıkta yok → AND sağlanmaz.
        assertEquals(emptyList<String>(), titlesOf(search, "kilic balik"))
    }

    @Test
    fun `FTS ifadesi boslukla birlesir ve AND yazilmaz`() {
        val store = RecordingStore(rows = indexRows(alpha, titles))
        val search = VideoSearch(
            store = store,
            allowList = { setOf(alpha) },
            status = { readyStatus(rows = 5, channels = 1) },
        )

        search.search("Kılıç Ustası")

        val emitted = store.queries.single()
        assertEquals("kilic* ustasi*", emitted)
        assertFalse(emitted.contains("AND"), "AND platformda terim sayılıyor: $emitted")
        assertFalse(emitted.contains("\""), "tırnak önek aramasını bozar: $emitted")
        // Yalnız `tok*` parçaları: FTS operatörü girdiden sızamaz.
        assertTrue(emitted.split(' ').all { Regex("[a-z0-9]+\\*").matches(it) }, emitted)
    }

    // -----------------------------------------------------------------------------
    // 3. Profil sınırı: aktif profilin allowlist'i
    // -----------------------------------------------------------------------------

    @Test
    fun `sorgu yalniz aktif profilin kanallarina gider`() {
        val store = RecordingStore(rows = indexRows(alpha, titles) + indexRows(beta, listOf("Kılıç Ustası")))
        // Profil yalnız `beta`'yı izliyor: alfa'nın satırları depoda olsa bile sorguya girmemeli.
        val search = VideoSearch(
            store = store,
            allowList = { setOf(beta) },
            status = { readyStatus(rows = 6, channels = 2) },
        )

        val page = search.search("kilic")

        assertEquals(listOf(beta.value), store.lastChannelIds)
        assertEquals(listOf(beta.value), (page.state as SearchState.Results).videos.map { it.channelId.value })
    }

    @Test
    fun `allowlist bos ise sorgu hic calismaz`() {
        val store = RecordingStore(rows = indexRows(alpha, titles))
        val search = VideoSearch(
            store = store,
            allowList = { emptySet() },
            status = { readyStatus(rows = 5, channels = 0) },
        )

        assertEquals(SearchState.NoChannels, search.search("kilic").state)
        // `IN ()` SQLite'ta sözdizimi hatasıdır: boş kümeyle sorgu **atılmamalı**.
        assertEquals(0, store.queries.size)
    }

    @Test
    fun `kanal allowlistten cikarilinca sonuclar ayni anda duser`() {
        val rows = indexRows(alpha, titles) + indexRows(beta, listOf("Kılıç Ustası"))
        val store = RecordingStore(rows = rows)
        // Tedarikçi: her çağrıda okunan canlı allowlist (uygulamada `store.allowlistIds()`).
        var allowed: Set<ChannelId> = setOf(alpha, beta)
        val search = VideoSearch(
            store = store,
            allowList = { allowed },
            status = { IndexStatus(videoCount = rows.size, trackedChannels = 2, preparingChannels = 0, incompleteChannels = 0) },
        )

        assertEquals(3, titlesOf(search, "kilic").size) // 2 alfa + 1 beta

        // Veli `beta`'yı çıkardı → aynı `VideoSearch` örneği, bir sonraki sorgu yeni kümeyle.
        allowed = setOf(alpha)

        assertEquals(
            listOf("Kılıç Ustası", "Kılıçlar Vadisi"),
            titlesOf(search, "kilic"),
            "çıkarılan kanalın sonuçları hâlâ görünüyor",
        )
        assertEquals(listOf(alpha.value), store.lastChannelIds)
    }

    // -----------------------------------------------------------------------------
    // 4. Boş sorgu / boş indeks / sonuç yok — üç ayrı cümle, üç ayrı durum
    // -----------------------------------------------------------------------------

    @Test
    fun `bos sorguda SQL calismaz`() {
        val store = RecordingStore(rows = indexRows(alpha, titles))
        val search = VideoSearch(
            store = store,
            allowList = { setOf(alpha) },
            status = { readyStatus(rows = 5, channels = 1) },
        )

        assertAll(
            { assertEquals(SearchState.Idle, search.search("").state) },
            { assertEquals(SearchState.Idle, search.search("   ").state) },
            // Tek harf: FTS4 tek karakterli önek için anlamlı değil, sorgu da anlamsız.
            { assertEquals(SearchState.Idle, search.search("k").state) },
            { assertEquals(SearchState.Idle, search.search("\"*()-").state) },
        )
        assertEquals(0, store.queries.size)
    }

    @Test
    fun `indeks bos iken sonuc yok denmez`() {
        val store = RecordingStore(rows = emptyList())
        val search = VideoSearch(
            store = store,
            allowList = { setOf(alpha) },
            // Kanal izleniyor ama hiç video indekslenmemiş: hazırlanıyor.
            status = { IndexStatus(videoCount = 0, trackedChannels = 1, preparingChannels = 1, incompleteChannels = 1) },
        )

        val page = search.search("kilic")

        assertEquals(SearchState.Preparing, page.state)
        assertEquals(0, store.queries.size)
        assertTrue(page.index.partial, "hazırlanan kanal varken indeks tam sayılamaz")
    }

    @Test
    fun `isabet yoksa sorgu metni geri gelir`() {
        val search = searchOf(rows = indexRows(alpha, titles), allowList = setOf(alpha))

        val page = search.search("  dinozor  ")

        assertEquals(SearchState.NothingFound("dinozor"), page.state)
        assertFalse(page.index.partial)
    }

    @Test
    fun `kismi indeks her durumda isaretlenir`() {
        val rows = indexRows(alpha, titles)
        val partial = VideoSearch(
            store = RecordingStore(rows),
            allowList = { setOf(alpha) },
            status = { IndexStatus(videoCount = rows.size, trackedChannels = 2, preparingChannels = 1, incompleteChannels = 1) },
        )

        assertAll(
            { assertTrue(partial.search("kilic").index.partial, "sonuçlu arama") },
            { assertTrue(partial.search("dinozor").index.partial, "sonuçsuz arama") },
            { assertTrue(partial.search("").index.partial, "boş sorgu") },
        )
    }

    // -----------------------------------------------------------------------------
    // 5. Sınır: tek sorguda dönen satır sayısı
    // -----------------------------------------------------------------------------

    @Test
    fun `limit sorguya gecer`() {
        val store = RecordingStore(rows = indexRows(alpha, titles))
        VideoSearch(
            store = store,
            allowList = { setOf(alpha) },
            status = { readyStatus(rows = 5, channels = 1) },
            limit = 12,
        ).search("kilic")

        // Sınırın kendisi `VideoSearch`'te: arayüz `take(n)` ile ikinci bir sınır yazmıyor.
        // Depodan **bir fazlası** isteniyor: kesmeyi görmenin tek yolu (`LIMIT+1`).
        assertEquals(13, store.lastLimit)
    }

    private fun readyStatus(rows: Int, channels: Int) = IndexStatus(
        videoCount = rows,
        trackedChannels = channels,
        preparingChannels = 0,
        incompleteChannels = 0,
    )

    @Test
    fun `denenmemis girdide FTS ifadesi uretilmez`() {
        // `toMatchQuery` sözleşmesi: 2 karakterden kısa parçalar atılır, kalan yoksa `null`.
        assertAll(
            { assertNull(TurkishFold.toMatchQuery("k")) },
            { assertNull(TurkishFold.toMatchQuery(" »» ")) },
            { assertEquals("ab*", TurkishFold.toMatchQuery("ab")) },
        )
    }

    // -----------------------------------------------------------------------------
    // 6. Kanal adıyla arama (ikinci FTS sütunu)
    // -----------------------------------------------------------------------------

    @Test
    fun `kanal adiyla arama bulur`() {
        // Kanal adı indekse giren **ikinci** sütun: çocuk "lezzet" yazınca videonun adı
        // "Ev Yapımı Pasta" olsa da bulmalı (kopya: `SubscriptionDAO.kt:27-33`, ad üzerinden
        // süzme). Katlama yazma yolunda (`toEntity`), yani bu test turu da kilitliyor.
        val rows = indexRows(alpha, listOf("Ev Yapımı Pasta"), channelName = "Lezzet Okulu") +
            indexRows(beta, listOf("Kılıç Ustası"), channelName = "Tarih Kanalı")
        val search = searchOf(rows = rows, allowList = setOf(alpha, beta))

        assertAll(
            { assertEquals(listOf("Ev Yapımı Pasta"), titlesOf(search, "lezzet")) },
            // Başlık ve kanal adı aynı `MATCH` içinde birlikte aranıyor.
            { assertEquals(listOf("Ev Yapımı Pasta"), titlesOf(search, "lezzet pasta")) },
            { assertEquals(listOf("Kılıç Ustası"), titlesOf(search, "tarih")) },
            // Terimlerin hepsi bir yerde geçmeli: iki kanal karışmıyor.
            { assertEquals(emptyList<String>(), titlesOf(search, "lezzet kilic")) },
        )
    }

    @Test
    fun `allowlist disi satir donmez`() {
        // İki kanalın adı da "Lezzet Okulu": ad eşleşmesi kapsamı **genişletmez**, süzgeç
        // SQL'de kalır (`channel_id IN`) — allowlist dışındaki kanalın satırı gelmez.
        val rows = indexRows(alpha, listOf("Kılıç Ustası"), channelName = "Lezzet Okulu") +
            indexRows(beta, listOf("Pasta"), channelName = "Lezzet Okulu")
        val store = RecordingStore(rows)
        val search = VideoSearch(
            store = store,
            allowList = { setOf(alpha) },
            status = { readyStatus(rows = 2, channels = 2) },
        )

        val videos = (search.search("lezzet").state as SearchState.Results).videos

        assertEquals(listOf(alpha.value), videos.map { it.channelId.value })
        // Süzme Kotlin'de değil: depoya yalnız izinli kanal kimliği gidiyor.
        assertEquals(listOf(alpha.value), store.lastChannelIds)
    }

    // -----------------------------------------------------------------------------
    // 7. Kesme görünür (LIMIT+1) ve hata durumu
    // -----------------------------------------------------------------------------

    @Test
    fun `kesme gorunur`() {
        val rows = indexRows(alpha, listOf("Kılıç Ustası", "Kılıçlar Vadisi", "Kılıç ve Balık"))
        val store = RecordingStore(rows)
        val search = VideoSearch(
            store = store,
            allowList = { setOf(alpha) },
            status = { readyStatus(rows = 3, channels = 1) },
            limit = 2,
        )

        val state = search.search("kilic").state as SearchState.Results

        assertAll(
            { assertEquals(3, store.lastLimit, "depodan limit + 1 istenmeli") },
            { assertTrue(state.truncated, "kesme işaretlenmeli") },
            { assertEquals(2, state.videos.size, "gösterilen satır sınırı aşmaz") },
            // Ekranın alt satırı kesmeyi **söyler**: sessiz kesme yok.
            {
                assertTrue(
                    searchNote(IndexDigest(videoCount = 3, partial = false), truncated = state.truncated, limit = 100)
                        .contains("ilk 100 sonuç"),
                    "kesme alt satırda görünmeli",
                )
            },
            // Sığan sonuç kümesinde kesme iddiası yok.
            { assertFalse((search.search("vadisi").state as SearchState.Results).truncated) },
        )
    }

    @Test
    fun `hata durumu gosterilir`() {
        // Bozuk/kilitli indeks dosyası, bağlı parametre sınırı… Depo ne atarsa atsın istisna
        // `VideoSearch`'ten **kaçmaz**: eskiden `LaunchedEffect`'ten kaçıp uygulamayı
        // çökertiyordu, şimdi bir ekran durumu (`search.md` #1).
        val store = object : SearchStore {
            override fun search(matchQuery: String, channelIds: List<String>, limit: Int): List<VideoSummary> =
                throw IllegalStateException("database is locked")
        }
        val search = VideoSearch(
            store = store,
            allowList = { setOf(alpha) },
            status = { readyStatus(rows = 5, channels = 1) },
        )

        val page = search.search("kilic")

        val failed = page.state as SearchState.Failed
        assertAll(
            { assertTrue(failed.reason.contains("database is locked"), failed.reason) },
            { assertEquals("kilic", page.query, "hata da bu sorguya ait") },
            { assertEquals(SearchView.Failed, searchView(page, "kilic"), "ekranda hata dalı açılır") },
        )
    }

    // --- yardımcılar --------------------------------------------------------

    private fun searchOf(
        rows: List<Row>,
        allowList: Set<ChannelId>,
        limit: Int = VideoSearch.DEFAULT_LIMIT,
    ): VideoSearch = VideoSearch(
        store = RecordingStore(rows),
        allowList = { allowList },
        status = {
            IndexStatus(
                videoCount = rows.size,
                trackedChannels = allowList.size,
                preparingChannels = 0,
                incompleteChannels = 0,
            )
        },
        limit = limit,
    )

    private fun titlesOf(search: VideoSearch, text: String): List<String> =
        when (val state = search.search(text).state) {
            is SearchState.Results -> state.videos.map { it.title }
            is SearchState.NothingFound -> emptyList()
            else -> error("beklenmeyen durum: $state")
        }

    private fun summary(channel: ChannelId, videoId: String, title: String) = VideoSummary(
        videoId = VideoId(videoId),
        channelId = channel,
        title = title,
        durationSeconds = 300,
        thumbnailUrl = null,
        isShort = null,
    )

    /**
     * İndeks satırları — **yazma yolundan** geçerek, yani `title_folded` *ve*
     * `channel_name_folded` üretim koduyla ([VideoSummary.toEntity]).
     */
    private fun indexRows(
        channel: ChannelId,
        titles: List<String>,
        channelName: String = "Kanal",
    ): List<Row> = titles.mapIndexed { i, title ->
        val entity = summary(channel, "$channel-$i", title)
            .toEntity(channel, channelName = channelName, verified = false, now = 1_000L + i)
        Row(channel, entity.videoId, entity.title, entity.titleFolded, entity.channelNameFolded)
    }

    /** İndeksin tek satırı — FTS'in gördüğü **iki** katlanmış sütun. */
    data class Row(
        val channelId: ChannelId,
        val videoId: String,
        val title: String,
        val folded: String,
        val channelFolded: String,
    )

    /**
     * [SearchStore]'un sahte uygulaması: **sorguyu kaydeder** ve gerçek FTS4 semantiğini
     * uygular (her terim önek olarak **zorunlu** — örtük AND).
     */
    private class RecordingStore(val rows: List<Row>) : SearchStore {
        val queries = mutableListOf<String>()
        var lastChannelIds: List<String> = emptyList()
        var lastLimit: Int = -1

        override fun search(matchQuery: String, channelIds: List<String>, limit: Int): List<VideoSummary> {
            queries += matchQuery
            lastChannelIds = channelIds
            lastLimit = limit
            return rows
                .filter { it.channelId.value in channelIds }
                .filter { row -> FTS4.matches(listOf(row.folded, row.channelFolded), matchQuery) }
                .take(limit)
                .map { row ->
                    VideoSummary(
                        videoId = VideoId(row.videoId),
                        channelId = row.channelId,
                        title = row.title,
                        durationSeconds = 300,
                        thumbnailUrl = null,
                        isShort = null,
                    )
                }
        }
    }

    /**
     * FTS4 `MATCH` semantiğinin **dar** modeli: her `terim*` öneki, katlanmış metnin bir
     * token'ının öneki olmalı; terimler örtük AND. `unicode61` ayrıştırmayı zaten yaptığı
     * için metin katlanmış hâlde geliyor (yazma yolu).
     */
    private object FTS4 {
        /**
         * Sütun adı verilmeyen `MATCH` **bütün** sütunları arar: burada iki katlanmış
         * sütunun (başlık + kanal adı) token'ları tek torbada birleşiyor.
         */
        fun matches(foldedColumns: List<String>, matchQuery: String): Boolean {
            val tokens = foldedColumns.flatMap { it.split(' ') }.filter { it.isNotEmpty() }
            return matchQuery.split(' ').filter { it.isNotEmpty() }.all { term ->
                val prefix = term.removeSuffix("*")
                tokens.any { it.startsWith(prefix) }
            }
        }
    }
}
