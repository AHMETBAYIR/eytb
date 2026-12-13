package dev.eytb.lists

import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId

/**
 * **Kanaldan kitaplığa kaydedilmiş** bir oynatma listesi (ticket 36, "Kitaplığa kaydetme").
 *
 * ## Neden yerel [Playlist]'ten ayrı bir tür
 *
 * Yerel liste çocuğun **kendi** kurduğu şeydir: adı değişir, sırası değişir, öğeleri
 * eklenir/çıkarılır. Kanaldan kaydedilen liste ise **içeriğin bir görünümü**dür: adı ve
 * öğeleri kaynaktan gelir, düzenlenmez — yalnız kaydedilir ya da kaydı kaldırılır.
 *
 * İkisini tek tabloda ve tek türde tutmak, `rename`/`delete`/`move` yollarının kaynak
 * listeye de dokunabilmesi demek olurdu. Ayrı tür, "bu satırı düzenleyemezsin" kuralını
 * **tip düzeyinde** söylüyor.
 *
 * ## Neden kimlik iki parça: `channelId` + `playlistId`
 *
 * `playlistId` (YouTube: `PL…`) tek başına hangi kanaldan geldiğini söylemez; `channelId`
 * de tek başına hangi liste olduğunu söylemez. İkisi birlikte satırı **ayırt edilebilir**
 * yapar: `Listeler` sekmesinde yerel bir listeyle karışmaz ve oynatma anında kanal
 * allowlist denetimi `channelId` ile yapılır (ADR-0007).
 *
 * ## Kayıt **izin vermez**
 *
 * Bu satır bir *kayıt defteri* girdisidir, bir izin değil. Liste açıldığında öğeler
 * `ContentSource.playlistItems` ile gelir ve `GatedContentSource` her videoyu **kanal
 * allowlist**'ine göre süzür. Kanal allowlist'ten çıkarsa satır **silinmez** (kullanıcı
 * verisidir, geçmiş kuralının aynısı) ama liste boş görünür — ve boş ekran sessiz kalmaz:
 * [savedPlaylistEmptiness] `AllFiltered` der, arayüz tek satır açıklama yazar.
 */
data class SavedChannelPlaylist(
    /** YouTube liste kimliği (`PL…`). `:app` yorumlamaz, yalnız geri verir. */
    val playlistId: String,
    val profileId: ProfileId,
    /** Kaynak kanal — adı *ve* kapı denetimi bu alandan. */
    val channelId: ChannelId,
    /** Kayıt anındaki kanal adı: allowlist'ten çıksa da satır kendini tanıtsın. */
    val channelName: String,
    /** Kayıt anındaki liste adı. */
    val name: String,
    /** Kaydın bildirdiği öğe sayısı; `null` = bilinmiyor ("boş" demek değil). */
    val videoCount: Int?,
    val savedAtMs: Long,
) {
    init {
        require(playlistId.isNotBlank()) { "liste kimliği boş olamaz" }
        require(channelName.isNotBlank()) { "kanal adı boş olamaz" }
        require(name.isNotBlank()) { "liste adı boş olamaz" }
    }
}

/** Kayıtlı bir liste açıldığında **neden boş** görünüyor? */
enum class SavedPlaylistEmptiness {
    /** Öğe var; boş durum çizilmez. */
    HasItems,

    /** Kaynak listesinin kendisi boş (ya da sayı bilinmiyor ve hiç öğe gelmedi). */
    EmptySource,

    /**
     * Kaynak **dolu** ama **hiçbir** öğe izinli değil: kanal allowlist'ten çıkmış ya da
     * liste başka kanalların videolarından oluşuyor (ADR-0007). Arayüz bu durumda tek
     * satır yazar: *"Bu listede izinli video yok."*
     */
    AllFiltered,
}

/**
 * Boş görünme sebebi — saf kural, ağ yok.
 *
 * İki durumu ayırmak zorunlu: "liste boş" ile "liste dolu ama izinli değil" aynı ekranı
 * çizerse çocuk sessiz bir boşluk görür ve nedenini bilmez (ticket 36 kabulü: *"sessiz boş
 * ekran bırakılmaz"*).
 *
 * @param declaredCount kaydın/satırın bildirdiği öğe sayısı (`null` = bilinmiyor)
 * @param keptCount kapıdan geçtikten sonra kalan öğe sayısı
 */
fun savedPlaylistEmptiness(declaredCount: Int?, keptCount: Int): SavedPlaylistEmptiness =
    when {
        keptCount > 0 -> SavedPlaylistEmptiness.HasItems
        declaredCount != null && declaredCount > 0 -> SavedPlaylistEmptiness.AllFiltered
        else -> SavedPlaylistEmptiness.EmptySource
    }
