package dev.eytb

import dev.eytb.gate.ChannelPlaylist
import dev.eytb.lists.AddOutcome
import dev.eytb.lists.Playlist
import dev.eytb.lists.PlaylistId
import dev.eytb.lists.PlaylistItem
import dev.eytb.lists.PlaylistQueuePlan
import dev.eytb.lists.PlaylistRules
import dev.eytb.lists.SavedChannelPlaylist
import dev.eytb.lists.VisibleItems
import dev.eytb.lists.playlistQueuePlan
import dev.eytb.lists.visibleItems
import dev.eytb.policy.AllowList
import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId
import java.util.UUID

/**
 * **Yerel oynatma listeleri** (ticket 21) — `AppContainer`'ın listeler bölümü.
 *
 * Neden ayrı sınıf: hub dosya yerine tek sahipli küçük dosya (ticket 64). Depo
 * ([dev.eytb.lists.PlaylistStore]) [AppContainer]'da tek örnek; burada ikinci bir depo
 * açılmıyor, yoksa iki yazma yolu doğardı.
 *
 * ## Politika sınırı (ADR-0001)
 *
 * Bu blok **yeni bir içerik yolu açmıyor**. Yazma tarafı yalnız satır yazar (kimlik +
 * künye, **adres yok**); okuma tarafı yalnız satır listeler. Oynatma yine tek yol:
 * `Screen.Player` → `EytbPlayerScreen` → `Playback` → servis → `GatedContentSource.
 * streams()`. Liste "önceden onaylanmış" sayılmaz.
 *
 * ## Neden `decisionFor` değil, allowlist üyeliği
 *
 * Görünürlük ve ekleme yalnız **üyeliğe** bakar ([dev.eytb.policy.AllowList]).
 * `PolicyEngine.decideChannel` bütçeyi ve pencereyi de sorar: bugünkü süre dolduğunda
 * liste boşalır ve "kanal çıkarılınca görünmez, geri eklenince geri gelir" kuralı iki
 * farklı "boş"u aynı gösterirdi (aynı gerekçe: `AppContainer.history`).
 */
internal class ListHolder(private val c: AppContainer) {

    /** Aktif profilin listeleri, elle sıraya göre. */
    fun playlists(): List<Playlist> = c.playlistJournal.playlists(c.store.activeProfileId())

    fun playlist(id: PlaylistId): Playlist? = c.playlistJournal.playlist(c.store.activeProfileId(), id)

    /**
     * Ekranın gördüğü öğeler: allowlist'te olanlar + **gizlenen sayısı**.
     *
     * Öğeler silinmez, gizlenir; kanal geri eklendiğinde aynı pozisyonda döner.
     */
    fun playlistItems(id: PlaylistId): VisibleItems =
        visibleItems(
            items = c.playlistJournal.items(c.store.activeProfileId(), id),
            allowList = AllowList(c.store.allowlistIds()),
        )

    /** Ham satırlar (gizlenenler dahil) — "Tümünü oynat" planı ve öğe sayısı için. */
    fun rawPlaylistItems(id: PlaylistId): List<PlaylistItem> =
        c.playlistJournal.items(c.store.activeProfileId(), id)

    /**
     * Yeni liste; boş ad yazılmaz (`null`). Pozisyon listenin sonuna (`MAX+1`).
     *
     * Kimlik UUID: yeniden kullanılmaz ve profil kimliğiyle karışmaz.
     */
    fun createPlaylist(name: String): Playlist? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val profile = c.store.activeProfileId()
        val playlist = Playlist(
            id = PlaylistId(UUID.randomUUID().toString()),
            profileId = profile,
            name = trimmed,
            position = PlaylistRules.appendPosition(emptyList()),
            createdAtMs = c.now().toEpochMilli(),
        )
        val positioned = playlist.copy(
            position = (c.playlistJournal.playlists(profile).maxOfOrNull { it.position } ?: -1) + 1,
        )
        c.playlistJournal.create(positioned)
        c.bump()
        return positioned
    }

    /** `false` = yazılmadı (boş ad ya da liste yok). */
    fun renamePlaylist(id: PlaylistId, name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        val profile = c.store.activeProfileId()
        if (c.playlistJournal.playlist(profile, id) == null) return false
        c.playlistJournal.rename(profile, id, trimmed)
        c.bump()
        return true
    }

    /** Liste **ve öğeleri** silinir; sıra boşluğu kapatılır (tek işlemde). */
    fun deletePlaylist(id: PlaylistId): Boolean {
        val profile = c.store.activeProfileId()
        if (c.playlistJournal.playlist(profile, id) == null) return false
        c.playlistJournal.delete(profile, id)
        c.playlistJournal.reorder(profile, c.playlistJournal.playlists(profile))
        c.bump()
        return true
    }

    /** Listeyi bir adım yukarı (`-1`) / aşağı (`+1`); uçta no-op. */
    fun movePlaylist(id: PlaylistId, delta: Int): Boolean {
        val profile = c.store.activeProfileId()
        val before = c.playlistJournal.playlists(profile)
        val after = PlaylistRules.move(before, id, delta)
        if (after.map { it.id } == before.map { it.id }) return false
        c.playlistJournal.reorder(profile, after)
        c.bump()
        return true
    }

    /**
     * Videoyu listeye ekler. Sonuç üç durumdan biri: eklendi / zaten listede / izin yok.
     *
     * Kanal bilgisi **zorunlu**, tahmin edilmiyor: görünürlük ve kuyruk ona bakıyor.
     * `NotAllowed` durumunda hiçbir satır yazılmaz (izin verilmeyen içeriğe yeni yol yok).
     */
    fun addToPlaylist(
        playlistId: PlaylistId,
        videoId: VideoId,
        channelId: ChannelId,
        title: String,
        durationSeconds: Long,
        thumbnailUrl: String?,
    ): AddOutcome {
        val profile = c.store.activeProfileId()
        if (c.playlistJournal.playlist(profile, playlistId) == null) {
            // Liste yoksa (silinmiş olabilir) yazma yolu kapalı; "izin yok" değil, sessiz
            // bir ret: çağıran yüzey listeyi yeniden okur.
            return AddOutcome.NotAllowed(channelId)
        }
        val candidate = PlaylistItem(
            playlistId = playlistId,
            profileId = profile,
            videoId = videoId,
            channelId = channelId,
            title = title,
            durationSeconds = durationSeconds,
            thumbnailUrl = thumbnailUrl,
            position = PlaylistRules.appendPosition(emptyList()),
            addedAtMs = c.now().toEpochMilli(),
        )
        val outcome = PlaylistRules.add(
            existing = c.playlistJournal.items(profile, playlistId),
            candidate = candidate,
            allowList = AllowList(c.store.allowlistIds()),
        )
        if (outcome is AddOutcome.Added) {
            // SQL pozisyonu kendi transaction'ı içinde yeniden hesaplıyor: kural tek yerde.
            val written = c.playlistJournal.insert(candidate)
            c.bump()
            if (!written) return AddOutcome.AlreadyPresent(videoId)
        }
        return outcome
    }

    /**
     * **Listeden çıkar** — çıkarılan satırı **döndürür** (geri al onu eski yerine koyacak).
     *
     * Kaynak: Flow (GPL-3.0) `PlaylistDao.kt:140-157` `takePlaylistVideos` — *"Removes
     * [videoIds] as one change **and returns their entries, so the removal can be undone**"*.
     * Satır geri dönmezse geri alma yolu yoktur: geri yazılacak pozisyon ve künye kaybolur.
     *
     * **Kapı (ADR-0001):** dönen satır yalnız kimlik + künye taşır, adres taşımaz; geri
     * almak onu "onaylanmış" yapmaz. Oynatma yine `Screen.Player` → `GatedContentSource`.
     */
    fun removeFromPlaylist(playlistId: PlaylistId, videoId: VideoId): PlaylistItem? {
        val profile = c.store.activeProfileId()
        val before = PlaylistRules.ordered(c.playlistJournal.items(profile, playlistId))
        val removed = before.firstOrNull { it.videoId == videoId } ?: return null
        c.playlistJournal.remove(profile, playlistId, videoId)
        c.playlistJournal.rewritePositions(
            profile,
            playlistId,
            PlaylistRules.closeGap(before.filterNot { it.videoId == videoId }),
        )
        c.bump()
        return removed
    }

    /**
     * **Geri al** — çıkarılan satırı **eski yerine** koyar (upstream `restorePlaylistVideos`).
     *
     * Sondan ekleme **değil**: pozisyon satırın kendi `position`'ından geliyor, kural
     * `PlaylistRules.insertAt`'te (saf, testli). Profil değiştiyse yazılmaz — geri alma
     * başka bir çocuğun listesine satır sokmamalı (ADR-0006).
     */
    fun restorePlaylistItem(playlistId: PlaylistId, item: PlaylistItem) {
        val profile = c.store.activeProfileId()
        if (item.profileId != profile || item.playlistId != playlistId) return
        val ordered = PlaylistRules.ordered(c.playlistJournal.items(profile, playlistId))
        c.playlistJournal.restore(item, PlaylistRules.insertAt(ordered, item, item.position))
        c.bump()
    }

    /** Öğeyi listede bir adım yukarı/aşağı taşır; uçta no-op (`false`). */
    fun movePlaylistItem(playlistId: PlaylistId, videoId: VideoId, delta: Int): Boolean {
        val profile = c.store.activeProfileId()
        val before = PlaylistRules.ordered(c.playlistJournal.items(profile, playlistId))
        val after = PlaylistRules.move(before, videoId, delta)
        if (after.map { it.videoId } == before.map { it.videoId }) return false
        c.playlistJournal.rewritePositions(profile, playlistId, after)
        c.bump()
        return true
    }

    /** "Listeye ekle" yüzeyi: bu video hangi listelerde var? (işaret için) */
    fun playlistsContaining(videoId: VideoId): Set<PlaylistId> =
        c.playlistJournal.playlistIdsContaining(c.store.activeProfileId(), videoId)

    /** **Liste** sayısı — profil silme onayı (ticket 21). Geçmişle aynı sözleşme. */
    fun count(profile: ProfileId): Int = c.playlistJournal.count(profile)

    /**
     * **Kanal listeleri kitaplığı** — kaydedilen listeler, en yeni kayıt önce (ticket 36).
     *
     * Yerel [playlists] listesinden ayrı okunuyor: ikisi ayrı şey (biri düzenlenebilir,
     * öteki kaynaktan bir görünüm). `Listeler` sekmesi ikisini **ayrı bölüm** olarak
     * çiziyor, böylece hangisinin ne olduğu karışmıyor.
     */
    fun savedChannelPlaylists(): List<SavedChannelPlaylist> =
        c.playlistJournal.savedChannelPlaylists(c.store.activeProfileId())

    fun savedChannelPlaylist(playlistId: String): SavedChannelPlaylist? =
        c.playlistJournal.savedChannelPlaylist(c.store.activeProfileId(), playlistId)

    /** Kanal sayfasındaki yer imi ikonunun durumu. */
    fun isChannelPlaylistSaved(playlistId: String): Boolean =
        c.playlistJournal.isChannelPlaylistSaved(c.store.activeProfileId(), playlistId)

    /**
     * Yer imini aç/kapat — çocuk yapabilir, **PIN yok** (ADR-0007 Q2 = b).
     *
     * Kaydetmek **izin vermez**: yazılan şey bir *kayıt defteri* satırıdır (kimlik + ad);
     * liste açıldığında her video yine `content.playlistItems` ile kanal allowlist'ine göre
     * süzülür. Kanal allowlist'ten çıkarsa satır **silinmez** (kullanıcı verisi), liste boş
     * görünür — [dev.eytb.lists.savedPlaylistEmptiness] o durumu `AllFiltered` diye ayırıyor.
     *
     * @return yeni durum: `true` = artık kayıtlı.
     */
    fun toggleSavedChannelPlaylist(
        channel: ChannelId,
        channelName: String,
        playlist: ChannelPlaylist,
    ): Boolean {
        val profile = c.store.activeProfileId()
        val saved = c.playlistJournal.isChannelPlaylistSaved(profile, playlist.id)
        if (saved) {
            c.playlistJournal.removeChannelPlaylist(profile, playlist.id)
        } else {
            c.playlistJournal.saveChannelPlaylist(
                SavedChannelPlaylist(
                    playlistId = playlist.id,
                    profileId = profile,
                    channelId = channel,
                    channelName = channelName,
                    name = playlist.name,
                    videoCount = playlist.videoCount,
                    savedAtMs = c.now().toEpochMilli(),
                ),
            )
        }
        c.bump()
        return !saved
    }

    /** Kaydı kaldırır; `false` = zaten kayıtlı değildi. */
    fun removeSavedChannelPlaylist(playlistId: String): Boolean {
        val removed = c.playlistJournal.removeChannelPlaylist(c.store.activeProfileId(), playlistId)
        if (removed) c.bump()
        return removed
    }

    /**
     * **Kuyruk planı** — yalnız kimlik taşır, izin taşımaz (bkz. `PlaylistQueuePlan`).
     *
     * Servise giden şey sıralı kimlik listesidir; her kimlik sırası geldiğinde kapıdan
     * yeniden geçer. Bu yüzden plan "önceden onaylanmış" değildir.
     */
    fun playlistQueue(playlistId: PlaylistId, fromVideoId: VideoId? = null): PlaylistQueuePlan =
        playlistQueuePlan(
            items = c.playlistJournal.items(c.store.activeProfileId(), playlistId),
            allowList = AllowList(c.store.allowlistIds()),
            fromVideoId = fromVideoId,
        )
}
