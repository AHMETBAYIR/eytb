package dev.eytb.index.room

import dev.eytb.gate.VideoSummary
import dev.eytb.index.TurkishFold
import dev.eytb.policy.ChannelId
import java.util.concurrent.CancellationException

/**
 * **Arama ekranı**'nın tek sorgu yolu (ticket 26, ADR-0003).
 *
 * Tasarım kuralı: arama **yalnızca yerel indekse** gider. Bu, bir disiplin değil, bir
 * *yapı*sal gerçek: bu dosyadaki hiçbir tip [dev.eytb.gate.ContentSource], `HttpFetcher`,
 * `HttpURLConnection` ya da InnerTube görmez — [VideoSearch]'ün kurucusunda ağ
 * nesnesi alacak bir parametre **yoktur**. Yeni bir ağ bağımlılığı eklemek için önce
 * bu kurucuyu değiştirmek, yani niyeti açıkça yazmak gerekir
 * (`VideoSearchNoNetworkTest` bu şekli kilitler).
 *
 * ## "Allowlist dışı içerik" iki katmanda birden kapalı
 *
 * 1. **Depoda yok.** Kanal **kanal allowlist**'ten çıkınca videoları silinir
 *    ([RoomVideoSearchIndex.removeChannel]) — filtre unutulabilir, silinmiş satır unutulamaz.
 * 2. **Sorguda süzülür.** İndeks kanal başına değil *cihaz* başına tektir; profillerin
 *    allowlist'leri farklıdır (ADR-0006). Bu yüzden SQL `channel_id IN (:allowlist)` ile
 *    süzer: bir profilin kaldırdığı kanalın satırları *başka* bir sebeple hâlâ depoda
 *    olsa bile o profilin aramasında **görünmez**.
 *
 * İkinci katman birincisinin yerine geçmez, onu tamamlar: kapı (ADR-0001) oynatma anında
 * yine `GatedContentSource.streams()` üzerinden karar verir. Arama sonucu **izin değildir**.
 */

/**
 * Arama yolunun ihtiyaç duyduğu **tek** depo yüzeyi.
 *
 * Bilinçli olarak dar: bir metot, dönüşü [VideoSummary] listesi. Arayüzün dar olması
 * ağın yola sokulmasını zorlaştırır; geniş bir "repository" arayüzü kolayca bir
 * `ContentSource` parametresi kazanır ve o gün arama sessizce ağa çıkar.
 */
interface SearchStore {
    /**
     * Katlanmış [matchQuery] için, yalnız [channelIds] kanallarındaki videolar.
     *
     * `channelIds` **boş olamaz**: SQLite'ta `x IN ()` sözdizimi hatasıdır. Boş allowlist
     * çağrılmadan önce [VideoSearch] tarafından [SearchState.NoChannels]'a çevrilir.
     *
     * [limit] `LIMIT`'in kendisi: çağıran kesmeyi görebilmek için **bir fazlasını**
     * isteyebilir ([VideoSearch.search]) — sınırı uygulayan taraf tek yer olarak kalır.
     */
    fun search(matchQuery: String, channelIds: List<String>, limit: Int): List<VideoSummary>
}

/** [SearchStore]'un Room uyarlaması — tek SQL, tek tur. */
class RoomSearchStore(private val dao: IndexDao) : SearchStore {
    override fun search(matchQuery: String, channelIds: List<String>, limit: Int): List<VideoSummary> =
        dao.searchScoped(matchQuery, channelIds, limit).map { it.toSummary() }
}

/**
 * İndeksin **arama anındaki** durumu; ekranın alan altı satırı buradan yazılır.
 *
 * @param videoCount cihazdaki indekste **arama yapılabilir** satır sayısı — bütün kanallar,
 *   profil değil. Ekranda **sayı olarak yazılmıyor**: aktif profilin allowlist'i daha dar
 *   olduğunda "412 video" yanlış bir tavan iddiası olurdu. Tek kullanımı "indeks hiç boş
 *   değil mi?" sorusu ([SearchState.Preparing]).
 * @param partial indeks **tamam değil**: en az bir kanal hâlâ hazırlanıyor/son denemesi
 *   başarısız. `true` iken arayüz tamlık iddia etmez (`docs/research/indexing-pinchflat.md`
 *   §8: tamlık `nextPage == null`'dır, "en son indekslendi" değil).
 */
data class IndexDigest(val videoCount: Int, val partial: Boolean) {
    companion object {
        fun of(status: IndexStatus): IndexDigest = IndexDigest(status.videoCount, status.partial)
    }
}

/** Arama ekranının **altı** durumu — her biri **farklı** bir cümle yazar. */
sealed interface SearchState {
    /** Sorgu boş/anlamsız: SQL **çalıştırılmadı**. "Ne izlemek istiyorsun?" */
    data object Idle : SearchState

    /** Profilin allowlist'i boş: aranacak kanal yok. SQL çalıştırılmadı. */
    data object NoChannels : SearchState

    /** Kanal var, indekste video yok: "kanallar hazırlanıyor". "Sonuç yok" **değil**. */
    data object Preparing : SearchState

    /** Sorgu çalıştı, isabet yok. */
    data class NothingFound(val query: String) : SearchState

    /**
     * Sorgu çalıştı, isabet var.
     *
     * @param truncated sonuç kümesi [DEFAULT_LIMIT]'ten büyük: ekrandaki liste **kesilmiş**.
     *   Sessiz kesme yok — ekran bunu alt satırda söyler ([searchNote]).
     */
    data class Results(
        val query: String,
        val videos: List<VideoSummary>,
        val truncated: Boolean = false,
    ) : SearchState

    /**
     * Sorgu **çalıştırılamadı** (bozuk/kilitli indeks dosyası, bağlı parametre sınırı…).
     *
     * Bu dal, istisnanın `LaunchedEffect`'ten kaçıp uygulamayı çökertmesi yerine durur
     * (`search.md` #1): ekranda tek cümle + "Yeniden dene" var. [reason] teşhis içindir,
     * çocuğa gösterilmez.
     */
    data class Failed(val reason: String) : SearchState
}

/** Bir aramanın tam sonucu: durum + indeks künyesi (alt satır için) + sorgu metni. */
data class SearchPage(
    val state: SearchState,
    val index: IndexDigest,
    /**
     * Bu sayfayı üreten **sorgu** (`trim()` edilmiş). Ekran `searchView` ile "elimdeki
     * sayfa hâlâ alandaki sorguya mı ait?" sorusunu bununla cevaplıyor: bayat sonuç,
     * yeni sorgunun altında gösterilmez (`search.md` #4).
     */
    val query: String,
)

/**
 * Yerel arama. Sorgu metni → FTS4 ifadesi → süzülmüş sonuç.
 *
 * Sıralama **bilinçli**: boş sorgu en önce (hiçbir şey okumadan dönülür), sonra allowlist,
 * sonra "indeks boş". Böylece "çocuk hiçbir şey yazmadı" ile "aradı ama yok" asla aynı
 * ekranı üretmez — bu ticket'ın kabul ölçütü.
 *
 * @param allowList **her çağrıda** taze okunur. Bir `Set` kopyası tutulsaydı, veli kanalı
 *   çıkardığında sonuçlar bir sonraki açılışa kadar görünür kalırdı (ticket 26'nın son
 *   maddesi). Kopya tutmamak, "anında düşer" maddesinin kod hâli.
 * @param status indeks sayaçları — aynı şekilde her çağrıda taze.
 */
class VideoSearch(
    private val store: SearchStore,
    private val allowList: () -> Set<ChannelId>,
    private val status: () -> IndexStatus,
    private val limit: Int = DEFAULT_LIMIT,
) {
    /** Teşhis metni: sınıf adı + varsa mesaj. Çocuğa değil, geliştiriciye okunur. */
    private fun reasonOf(error: Exception): String =
        error.message?.let { "${error::class.simpleName}: $it" } ?: (error::class.simpleName ?: "hata")

    fun search(text: String): SearchPage {
        val digest = IndexDigest.of(status())
        val query = text.trim()

        // 1. Boş/anlamsız sorgu → SQL yok. Boş `MATCH` SQLite'ta hatadır; ayrıca her tuş
        //    vuruşunda boşuna sorgu atmak debounce'un anlamını boşa çıkarırdı.
        val matchQuery = TurkishFold.toMatchQuery(text) ?: return SearchPage(SearchState.Idle, digest, query)

        // 2. Profilin izinli kanalı yok → aranacak küme boş. `IN ()` yazılmaz.
        val allowed = allowList()
        if (allowed.isEmpty()) return SearchPage(SearchState.NoChannels, digest, query)

        // 3. Kanal var ama indeks boş: "sonuç yok" demek yalan olurdu (rapor §5.3).
        if (digest.videoCount == 0) return SearchPage(SearchState.Preparing, digest, query)

        // 4. Sorgu. Kanallar sıralı veriliyor: aynı allowlist için aynı SQL metni →
        //    SQLite sorgu planı önbelleği tutarlı, testler deterministik.
        //    Depodan **bir fazla** satır isteniyor: kesmeyi görmenin tek yolu bu
        //    (`LIMIT+1`), ekranda "ilk N sonuç" yazabilmek için (`search.md` #6).
        val rows = try {
            store.search(matchQuery, allowed.map { it.value }.sorted(), limit + 1)
        } catch (cancel: CancellationException) {
            // `runCatching` iptali de yutardı; iptal edilen tur sessizce "boş sonuç" olmasın.
            throw cancel
        } catch (error: Exception) {
            // **Yutma yok**: bu satır eskiden yoktu ve istisna `LaunchedEffect`'ten kaçıp
            // uygulamayı çökertiyordu (`search.md` #1). Şimdi ekranda bir hata dalı var.
            return SearchPage(SearchState.Failed(reasonOf(error)), digest, query)
        }

        val truncated = rows.size > limit
        val videos = if (truncated) rows.take(limit) else rows
        return SearchPage(
            state =
                if (videos.isEmpty()) {
                    SearchState.NothingFound(query)
                } else {
                    SearchState.Results(query, videos, truncated)
                },
            index = digest,
            query = query,
        )
    }

    companion object {
        /**
         * Sorgu **anlamlı** mı? Ekran bu soruyu 250 ms beklemeden sorar: boş, tek harfli ya
         * da yalnız noktalama olan girdi için ne bekleme ne SQL gerekir.
         *
         * Kural burada, katlamanın yanında ([TurkishFold.toMatchQuery]): ekran `toMatchQuery`'yi
         * kendi başına çağırsaydı "hangi girdi aranabilir" sorusunun ikinci bir cevabı olurdu.
         */
        fun isSearchable(text: String): Boolean = TurkishFold.toMatchQuery(text) != null

        /**
         * Tek aramada gösterilecek en fazla satır. İndeksin kendi sınırı
         * ([RoomVideoSearchIndex.MAX_SEARCH_LIMIT] = 100) ile aynı mertebede.
         *
         * **Kesme sessiz değil:** depodan `limit + 1` satır istenir, bir fazlası geldiyse
         * `SearchState.Results.truncated` doğrudur ve alt satır "ilk N sonuç gösteriliyor"
         * yazar ([searchNote]). "Daha fazla" düğmesi yok: sayfalama ADR-0003'ün kapsamı
         * dışında — ama "liste baştan sona gerçek" iddiası da bilinçli olarak **yok**.
         */
        const val DEFAULT_LIMIT = 100

        /**
         * **Değişmez**: bu sınıfın erişebildiği her şey [SearchStore], allowlist tedarikçisi,
         * indeks sayacı ve bir sınırdır. Ağ yüzeyi **yok**.
         */
        const val NO_NETWORK_INVARIANT: String =
            "Arama yalnız yerel FTS4 indeksini tarar; ağ katmanı bu yoldan erişilemez."
    }
}
