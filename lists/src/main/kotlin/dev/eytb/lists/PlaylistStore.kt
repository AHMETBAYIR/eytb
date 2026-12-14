package dev.eytb.lists

import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId

/**
 * Liste kalıcılığı — **arayüz**, SQLite uyarlaması `:app`'te (`SqlitePlaylistStore`).
 *
 * Ayrım `:data-index`/`:index-room` ve `WatchStore`/`WatchJournal` çiftlerinin aynısı:
 * kurallar (dedupe, sıra) burada saf ve testli, SQL orada. `:lists` Android görmediği için
 * bu arayüzü uygulayan tek sınıf `:app`'te yaşıyor.
 *
 * **Her metot profil kimliği alır**, `null` almaz: profil yalıtımı (ADR-0006) sorgunun
 * içinde `WHERE profile_id = ?` olarak duruyor, çağıranın hatırlamasına bırakılmıyor.
 */
interface PlaylistStore {

    /** Profilin listeleri, `position` sırasına göre. */
    fun playlists(profile: ProfileId): List<Playlist>

    fun playlist(profile: ProfileId, id: PlaylistId): Playlist?

    /** Yeni liste; pozisyon çağıranın verdiği `position` (sonda: `MAX+1`). */
    fun create(playlist: Playlist)

    fun rename(profile: ProfileId, id: PlaylistId, name: String)

    /** Liste **ve öğeleri** silinir (`ON DELETE CASCADE`). */
    fun delete(profile: ProfileId, id: PlaylistId)

    /** Listelerin sırasını tek işlemde yazar (ara durumda çift pozisyon görünmesin). */
    fun reorder(profile: ProfileId, ordered: List<Playlist>)

    /** Bir listenin öğeleri, `position` sırasına göre. */
    fun items(profile: ProfileId, id: PlaylistId): List<PlaylistItem>

    /**
     * Satırı yazar. Pozisyon **burada** atanır (`MAX(position)+1`), aynı işlemin içinde:
     * çağıranın okuduğu liste bayat olabilir.
     *
     * `false` = yazılmadı: `(liste, video)` zaten var (`INSERT OR IGNORE`). Bu bir kural
     * değil, yapısal teklik — asıl karar [PlaylistRules.add]'da.
     */
    fun insert(item: PlaylistItem): Boolean

    fun remove(profile: ProfileId, id: PlaylistId, video: VideoId)

    /** Sıra değişikliğini tek işlemde yazar (silme sonrası boşluk kapatma dahil). */
    fun rewritePositions(profile: ProfileId, id: PlaylistId, items: List<PlaylistItem>)

    /**
     * **Geri alma**: çıkarılan satırı **eski yerine** geri koyar.
     *
     * Kaynak: Flow (GPL-3.0) `PlaylistDao.kt:140-157` `takePlaylistVideos` (silineni döndürür,
     * böylece geri alınabilir) + `:183-189` `restorePlaylistVideos` (satırı ilk pozisyonuyla
     * yazar). İkisi **tek** işlemde olmalı: yazma ile numaralandırma arasında bir çökme,
     * satırı listenin sonuna düşürürdü.
     *
     * [ordered] geri konulmuş hâliyle listenin **tam** sırası; pozisyonlar oradan yazılır.
     * `(liste, video)` zaten varsa ikinci satır üretilmez (yapısal teklik).
     */
    fun restore(item: PlaylistItem, ordered: List<PlaylistItem>)

    /** Profil silme onayının sayısı (ADR-0006: sayıyla söylenir). */
    fun count(profile: ProfileId): Int

    /** Bütün listeler + öğeleri — profil silinirken. */
    fun deleteProfile(profile: ProfileId)

    /** "Listeye ekle" yüzeyi: bu video hangi listelerde var? (işaret için) */
    fun playlistIdsContaining(profile: ProfileId, video: VideoId): Set<PlaylistId>

    // ------------------------------------------- kanaldan kaydedilen listeler

    /**
     * Profilin **kanaldan kaydettiği** listeler, en yeni kayıt önce.
     *
     * Yerel [playlists] listesinden **ayrı** okunuyor: ikisi ayrı tablo, ayrı tür. Birleştirme
     * çağıranın işi (arayüz iki bölüm çiziyor), çünkü iki satır farklı şeyler söylüyor:
     * biri çocuğun kurduğu liste, öteki kaynaktan bir görünüm.
     */
    fun savedChannelPlaylists(profile: ProfileId): List<SavedChannelPlaylist>

    fun savedChannelPlaylist(profile: ProfileId, playlistId: String): SavedChannelPlaylist?

    /** Kanal sayfasındaki yer imi ikonunun durumu — tek sorgu. */
    fun isChannelPlaylistSaved(profile: ProfileId, playlistId: String): Boolean

    /**
     * Kaydeder. Aynı kimlikle ikinci çağrı **zarar vermez** (yine tek satır): çift dokunma
     * ya da iki ekrandan kaydetme satırı çoğaltmamalı. Var olan satır güncellenir
     * (ad/sayı değişmiş olabilir).
     */
    fun saveChannelPlaylist(entry: SavedChannelPlaylist)

    /** Kaydı kaldırır; `false` = zaten kayıtlı değildi. */
    fun removeChannelPlaylist(profile: ProfileId, playlistId: String): Boolean
}
