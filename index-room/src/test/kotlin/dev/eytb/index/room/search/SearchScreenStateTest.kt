package dev.eytb.index.room.search

import dev.eytb.index.room.IndexDigest
import dev.eytb.index.room.SearchKey
import dev.eytb.index.room.SearchPage
import dev.eytb.index.room.SearchState
import dev.eytb.index.room.SearchView
import dev.eytb.index.room.searchView
import dev.eytb.index.room.shouldScrollToTop
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll

/**
 * Arama **durum makinesi** — JVM'de, Compose olmadan.
 *
 * Ekranın `when`'i yalnız üç soruyu cevaplıyor ve üçünün de kararı burada:
 * hangi dal ([SearchView]), liste başa mı dönecek ([shouldScrollToTop]), sorgu yeniden
 * koşacak mı ([SearchKey]). Kararları buraya taşımak, "ekran doğru mu" sorusunu
 * emülatörsüz test edilebilir yaptı (`docs/parity/search.md` #1-#4, #8).
 */
class SearchScreenStateTest {

    private val digest = IndexDigest(videoCount = 3, partial = false)

    /** Sonuç sayfası — `query` o sayfayı üreten sorgu. */
    private fun pageOf(state: SearchState, query: String) = SearchPage(state = state, index = digest, query = query)

    // --------------------------------------------------------------- 1. kaydırma

    @Test
    fun `sorgu degisince basa doner`() {
        // Kopya: Flow `SearchScreen.kt:139-144` — "yeni sorgu baştan başlar, sonuçtan
        // geri dönüş listeyi bıraktığı yerde bırakır".
        assertAll(
            { assertTrue(shouldScrollToTop("kilic", "dinozor"), "yeni sorgu başa dönmeli") },
            { assertFalse(shouldScrollToTop("kilic", "kilic"), "aynı sorgu: konum korunur") },
            { assertFalse(shouldScrollToTop("kilic", "  "), "boş sorguda kaydırılacak liste yok") },
            { assertTrue(shouldScrollToTop(null, "kilic"), "ilk sorgu da baştan") },
            // Sorgu `trim()` ediliyor: sondaki boşluk yeni bir sorgu değil.
            { assertFalse(shouldScrollToTop("kilic", " kilic ")) },
        )
    }

    // --------------------------------------------------------------- 2. yükleme dalı

    @Test
    fun `yukleniyor durumu bos ekran degil`() {
        assertAll(
            // `page` yok: döndürme ya da süreç ölümü sonrası ilk kare. Metin geri gelir,
            // sonuç gelmez — o anda "Ne izlemek istiyorsun?" okutmak yalan olurdu.
            { assertEquals(SearchView.Loading, searchView(null, "kilic")) },
            // Bayat sayfa: önceki sorgunun sonucu yeni sorgunun altında gösterilmez.
            { assertEquals(SearchView.Loading, searchView(pageOf(SearchState.Idle, ""), "kilic")) },
            { assertEquals(SearchView.Loading, searchView(pageOf(SearchState.NothingFound("dinozor"), "dinozor"), "kilic")) },
            // Yükleme dalı içerik **değil**: sonuç geldiğinde aynı sayfa kendi dalına geçer.
            { assertEquals(SearchView.Results, searchView(pageOf(resultsOf("kilic"), "kilic"), "kilic")) },
            // Boş alan tek gerçek "boş ekran".
            { assertEquals(SearchView.Idle, searchView(null, "")) },
            { assertEquals(SearchView.Idle, searchView(pageOf(SearchState.Idle, ""), "")) },
            // Tek harf aranamaz (`VideoSearch.isSearchable`): iskelet göstermek de yalan.
            { assertEquals(SearchView.Idle, searchView(null, "k")) },
            // Hata dalı da bayat sayfadan ayırt edilir.
            { assertEquals(SearchView.Failed, searchView(pageOf(SearchState.Failed("bozuk"), "kilic"), "kilic")) },
        )
    }

    // --------------------------------------------------------------- 3. tazeleme

    @Test
    fun `yeni tarama sonucu tazeler`() {
        // Efektin anahtarı dörtlü: tarama sürümü artınca sorgu **kendiliğinden** yeniden
        // koşar (eskiden anahtar `(text, revision)` idi ve indeks dolarken ekran donuyordu).
        val key = SearchKey(query = "kilic", allowlistRevision = 0, sweepRevision = 0)

        assertAll(
            { assertNotEquals(key, key.copy(sweepRevision = 1), "indeks taraması ilerledi") },
            { assertNotEquals(key, key.copy(allowlistRevision = 1), "veli allowlist'i değiştirdi") },
            { assertNotEquals(key, key.copy(attempt = 1), "\"Yeniden dene\" yeni bir tur açar") },
            { assertNotEquals(key, key.copy(query = "dinozor"), "yeni sorgu") },
            // Aynı girdiler aynı anahtar: her yeniden çizimde sorgu tekrar atılmaz.
            { assertEquals(key, SearchKey("kilic", 0, 0)) },
        )
    }

    private fun resultsOf(query: String) = SearchState.Results(query = query, videos = emptyList())
}
