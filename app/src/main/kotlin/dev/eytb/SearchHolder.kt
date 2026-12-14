package dev.eytb

/**
 * **Arama** — yalnız yerel indeks (ADR-0003).
 *
 * Neden ayrı sınıf: hub dosya yerine tek sahipli küçük dosya (ticket 64). Bağlantı
 * `indexDb` [AppContainer]'da tek örnek; burada ikinci bir `EytbIndexDatabase` açılmıyor.
 *
 * `allowList`/`status` **tedarikçi** olarak geçiyor: her sorguda taze okunur, yoksa "kanal
 * çıkarılınca sonuç anında düşer" maddesi bir sonraki açılışa sarkardı.
 */
internal class SearchHolder(private val c: AppContainer) {

    val videoSearch: dev.eytb.index.room.VideoSearch by lazy {
        dev.eytb.index.room.VideoSearch(
            store = dev.eytb.index.room.RoomSearchStore(c.indexDb.indexDao()),
            allowList = { c.store.allowlistIds() },
            status = { c.index.status() },
        )
    }

    fun search(text: String): dev.eytb.index.room.SearchPage = videoSearch.search(text)

    /**
     * Sınırı **verilebilen** arama — yalnız debug köprüsü kullanıyor.
     *
     * Neden var: kesmenin (`LIMIT+1`) ve "ilk N sonuç gösteriliyor" satırının cihazda
     * kanıtı, sınırı küçültüp sonucun gerçekten kesildiğini görmeyi gerektiriyor; ürün
     * yolunun sınırı ([dev.eytb.index.room.VideoSearch.DEFAULT_LIMIT]) sabit. Yetki
     * açmıyor: aynı SQL, aynı allowlist süzgeci, yalnız `LIMIT` farklı.
     */
    fun searchWithLimit(text: String, limit: Int): dev.eytb.index.room.SearchPage =
        dev.eytb.index.room.VideoSearch(
            store = dev.eytb.index.room.RoomSearchStore(c.indexDb.indexDao()),
            allowList = { c.store.allowlistIds() },
            status = { c.index.status() },
            limit = limit,
        ).search(text)
}
