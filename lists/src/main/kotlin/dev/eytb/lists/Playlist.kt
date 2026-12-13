/*
 * Kaynak: Flow (GPL-3.0), data/local/entity/PlaylistVideoCrossRef.kt (1-25) ve
 *         data/local/entity/PlaylistEntity.kt — şema **semantiği** alındı, kod değil.
 * eytb'ye uyarlanmıştır: paket, veri modeli (`Playlist`/`PlaylistItem`), özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.lists

import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId

/*
 * Özellik çıkarımı (ADR-0005 kural 1) — Flow'un playlist modellerinden **çıkarılanlar**:
 *
 * - `isMusic` / `provider` / `remoteId` / `thumbnailUrl` (liste kapağı) / `hasRemoteCopy`:
 *   eytb'de tek tür (video), hesap yok, senkron yok, liste kapağı yok. Remote kimlik
 *   taşımak "YouTube'daki listeye bağlan" özelliğinin kapısını açık bırakırdı.
 * - `PlaylistVideoCrossRef`'in `videoId`'si Room ilişkisi kuruyor; bizde ilişki yok (Room yok),
 *   ama **birincil anahtar fikri korunuyor**: (liste, video) çifti tekildir.
 * - Beğeni (*likes*), co-watch, açıklama, not alanı: sosyal, ADR-0005 ile çıkarıldı.
 *
 * **Korunanlar**: `position` (elle sıralama) ve `addedAt` (eklenme anı) — ikisi de şemada
 * ve kurallarda görünür; `(liste, video)` teklik kuralı yapısal (PRIMARY KEY).
 */

/**
 * Bir oynatma listesinin kimliği. UUID string — yeniden kullanılmaz.
 *
 * Profil kimliğiyle karışmaması için ayrı bir tip: ikisi de `String` olsaydı, yanlış
 * alanı yazan bir çağrı derleyiciden geçerdi.
 */
@JvmInline
value class PlaylistId(val value: String) {
    init {
        require(value.isNotBlank()) { "PlaylistId boş olamaz" }
    }

    override fun toString(): String = value
}

/**
 * **Yerel oynatma listesi** — tamamen cihazda, **profil başına** (ADR-0006).
 *
 * `position` listelerin **kendi aralarındaki** görüntüleme sırasıdır (yukarı/aşağı).
 * Öğelerin sırası [PlaylistItem.position]'da; bu iki sıra bilinçli olarak ayrı: bir listeyi
 * yukarı taşımak öğelerinin sırasını değiştirmemeli.
 */
data class Playlist(
    val id: PlaylistId,
    val profileId: ProfileId,
    val name: String,
    val position: Int,
    val createdAtMs: Long,
) {
    init {
        require(name.isNotBlank()) { "Playlist adı boş olamaz" }
    }
}

/**
 * Listedeki tek bir video — **künyesi satırda**.
 *
 * Başlık, süre, thumbnail ve kanal kimliği satırda taşınıyor; liste ağ olmadan çizilir
 * (LibreTube'un `LocalPlaylistItem`'ı aynı fikri kullanıyor). Kaçış yolu yok: kapı
 * `latestUploads`'ı bütçe bitince **boş** döndürüyor, yani videoyu her açılışta kaynaktan
 * çözmek "liste bugün boş görünüyor" demek olurdu.
 *
 * Bedeli: başlık YouTube'da değişirse bizde eski kalır. "Son bilinen" yazıyoruz, uydurma
 * veri değil (`VideoSummary.uploadedAt` KDoc'undaki kuralın aynısı).
 *
 * **Adres yok.** Satırda ne URL ne manifest var: liste "önceden onaylanmış" değildir,
 * oynatma anında kapıdan geçer (ADR-0001).
 */
data class PlaylistItem(
    val playlistId: PlaylistId,
    val profileId: ProfileId,
    val videoId: VideoId,
    val channelId: ChannelId,
    val title: String,
    val durationSeconds: Long,
    val thumbnailUrl: String?,
    val position: Int,
    val addedAtMs: Long,
) {
    /** `(liste, video)` tekliği: aynı video aynı listede iki kez olamaz. */
    fun sameSlot(other: PlaylistItem): Boolean =
        playlistId == other.playlistId && videoId == other.videoId
}
