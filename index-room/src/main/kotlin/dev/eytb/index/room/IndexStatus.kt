package dev.eytb.index.room

/**
 * Arama ekranının üç durumu.
 *
 * Ticket 06'nın maddesi: *"İndeks henüz boşken arama 'sonuç yok' ile karışmayan doğru
 * bir durum gösterir."* Boş indekste "sonuç yok" demek yalan olurdu — çocuk aradığını
 * bulamadı sanır, oysa kanal hâlâ hazırlanıyor.
 */
enum class SearchReadiness {
    /** İndekste hiç video yok, ama en az bir kanal izleniyor: "kanallar hazırlanıyor". */
    PREPARING,

    /** Hiç kanal yok: ebeveyn moduna yönlendir. */
    NO_CHANNELS,

    /** Arama açık. 0 isabette "**N videoda** sonuç yok" denebilir (N = [IndexStatus.videoCount]). */
    READY,
}

/**
 * İndeksin sayaçları — "indeksleniyor · 412 video" göstergesinin dayandığı sayılar.
 *
 * **Yalan söylememe kuralı** (rapor §5.2): kanalın *toplam* video sayısı bizde yok
 * (extractor erişimcisi yok, `ChannelInfo` vermiyor), o yüzden yüzde yalnızca
 * **plana göre** raporlanabilir. `indexedCount / target` bir plandır; "kanalın %14'ü"
 * asla. Bu tip o yüzden kanal toplamı diye bir alan taşımıyor.
 */
data class IndexStatus(
    val videoCount: Int,
    val trackedChannels: Int,
    val preparingChannels: Int,
    /**
     * İzlendiği hâlde **hedef derinliğine ulaşmamış** kanal sayısı (`index_state != 'ready'`).
     *
     * [partial] bunun üzerine kurulu; bilinçli olarak **varsayılan değeri yok**: bu alanı
     * atlayan bir çağrı "indeks tamam" iddia etmiş olurdu, ki bu ürünün "tamlık uydurma"
     * kuralının tersidir (ticket 26; `docs/research/indexing-pinchflat.md` §8).
     */
    val incompleteChannels: Int,
) {
    val readiness: SearchReadiness
        get() = when {
            videoCount > 0 -> SearchReadiness.READY
            trackedChannels == 0 -> SearchReadiness.NO_CHANNELS
            else -> SearchReadiness.PREPARING
        }

    /**
     * **İndeks tamam mı?** `false` = her izlenen kanal hedef derinliğinde.
     *
     * Arama ekranı bunu alanın altındaki tek satırda yazar (ticket 26): eksik indekste
     * "hiç sonuç yok" demek, çocuğa aradığı şeyin olmadığını söylemek olurdu. Ölçü:
     * Pinchflat'ın tamlık tanımı `nextPage == null`'dır — "en son indekslendiği an"
     * değil (`docs/research/indexing-pinchflat.md` §8).
     *
     * Ticket 29'un tarama durumu geldiğinde **tek** okuma noktası burasıdır: `READY`
     * olmayan her kanal (yani `pending`, `indexing`, `failed`) indeksi kısmi yapar. Bu
     * yüzden arayüz `index_state` metinlerine doğrudan bakmıyor.
     */
    val partial: Boolean
        get() = incompleteChannels > 0
}
