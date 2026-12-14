package dev.eytb.index.room

/**
 * Arama ekranının **durum makinesi** — Compose'dan bağımsız, JVM'de test edilebilir.
 *
 * Neden `:app`'te değil de burada: bu dosyadaki her şey [SearchPage]'in bir fonksiyonu,
 * yani *ne gösterileceği* sorusunun cevabı arama yolunun kendi tiplerinden türüyor. Ekran
 * yalnız `when` yazıyor; hangi dalın ne zaman geçerli olduğuna karar veren kod burada ve
 * `index-room` birim testlerinde koşuyor (`SearchScreenStateTest`).
 *
 * Kopyalanan şekil (ADR-0005): `references/flow/.../ui/screens/search/SearchResultsBody.kt:160-190`
 * — **yükleme → hata → boş → içerik**. Bizim `when`'imiz bu sırayı atlıyordu (`search.md` #1, #4).
 */

/**
 * Arama turunun **anahtarı**: bu dörtlüden biri değişirse sorgu yeniden koşar.
 *
 * Tek nesne olması bilinçli: eskiden etkinin anahtarı `(text.text, revision)` idi ve
 * indeks taraması ilerledikçe sonuçlar kendiliğinden gelmiyordu (`search.md` #8). Yeni bir
 * girdi eklemek artık bu sınıfa alan eklemek demek — yani ekranın unutması zor.
 *
 * @param allowlistRevision veli allowlist'i değiştirdi (kanal çıkarıldı → sonuç anında düşer).
 * @param sweepRevision indeks taraması ilerledi (yeni satırlar → sonuç tazelenir).
 * @param attempt "Yeniden dene" sayacı: hata dalından çıkışın tek yolu.
 */
data class SearchKey(
    val query: String,
    val allowlistRevision: Int,
    val sweepRevision: Int,
    val attempt: Int = 0,
)

/**
 * Ekranın **altı** dalı. [SearchState]'in birebir izdüşümü değil: bir de "elimde bu sorgunun
 * sonucu yok" hâli var ([Loading]) — [SearchState] yalnız *çalışmış* sorguları anlatır.
 */
enum class SearchView {
    /** Sorgu anlamlı ama sonucu henüz yok: boş ekran **değil**, yükleme. */
    Loading,
    Idle,
    NoChannels,
    Preparing,
    NothingFound,
    Failed,
    Results,
}

/**
 * Hangi dal gösterilir?
 *
 * Kural tek: **sayfa, alandaki sorguya ait değilse gösterilmez.** Döndürmeden ya da süreç
 * ölümünden sonra metin geri gelir, sonuç gelmez (sonuç `SearchPage` bir `remember`'dır,
 * yeniden üretilir); o anda "Ne izlemek istiyorsun?" yazmak yalan olurdu — alanın içinde
 * "kilic" yazarken altında onu okumak (`search.md` #4). Sorgu boşsa ya da aranamayacak
 * kadar kısaysa "boş ekran" yine doğru cevaptır.
 *
 * @param page ekrandaki son tur (bayat olabilir); `null` = hiç tur koşmadı.
 * @param text alandaki **ham** metin.
 */
fun searchView(page: SearchPage?, text: String): SearchView {
    val query = text.trim()
    if (page == null || page.query != query) {
        return when {
            query.isEmpty() -> SearchView.Idle
            // Tek harf/noktalama aranamaz (`VideoSearch.isSearchable`): bekleme de iskelet de yalan.
            VideoSearch.isSearchable(text) -> SearchView.Loading
            else -> SearchView.Idle
        }
    }
    return when (page.state) {
        SearchState.Idle -> SearchView.Idle
        SearchState.NoChannels -> SearchView.NoChannels
        SearchState.Preparing -> SearchView.Preparing
        is SearchState.NothingFound -> SearchView.NothingFound
        is SearchState.Results -> SearchView.Results
        is SearchState.Failed -> SearchView.Failed
    }
}

/**
 * Yeni sorgu listeyi **başa** alır mı?
 *
 * Kopya: `references/flow/.../ui/screens/search/SearchScreen.kt:139-144` — "yeni sorgu
 * baştan başlar; sonuçtan geri dönüş listeyi bıraktığı yerde bırakır". Aynı sorgu için
 * `false`: oyuncudan dönüş `LaunchedEffect`'i yeniden çalıştırırsa çocuk 40. satıra geri
 * atılmamalı. Boş sorgu da `false`: boş ekranda kaydırılacak bir şey yok.
 */
fun shouldScrollToTop(scrolledForQuery: String?, query: String): Boolean =
    query.isNotBlank() && scrolledForQuery != query.trim()

/** Alanın altındaki tek satır — ekran bu metni **kendi kurmuyor**, yoksa iki kopya olurdu. */
fun searchNote(digest: IndexDigest?, truncated: Boolean, limit: Int): String = buildString {
    append(NOTE_BASE)
    if (digest?.partial == true) append(NOTE_SEPARATOR).append("indeks henüz tamamlanmadı")
    // Kesme **görünür**: liste 100'de bitiyorsa bunu söylemek zorunda, sessiz kesme yalan
    // (`search.md` #6). "Daha fazla" düğmesi yok — sayfalama ADR-0003 kapsamı dışında.
    if (truncated) append(NOTE_SEPARATOR).append("ilk $limit sonuç gösteriliyor")
}

/**
 * Kesme bayrağı **yalnız** sonuçlu durumda anlamlı; diğer durumlarda `false`.
 * Ekran `when` dalında `as?` yazmasın diye burada.
 */
val SearchPage.truncated: Boolean
    get() = (state as? SearchState.Results)?.truncated == true

/** Glif `:app` `DOT` ile aynı; modüller ayrı olduğu için burada tekrar yazılıyor. */
private const val NOTE_SEPARATOR = " · "

private const val NOTE_BASE = "Arama yalnızca cihazdaki listeyi tarar"
