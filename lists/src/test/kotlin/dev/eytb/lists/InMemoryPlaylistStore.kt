package dev.eytb.lists

import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId

/**
 * Bellek içi [PlaylistStore] — **yalnız test**. Davranışı SQLite uyarlamasıyla aynı sözleşme:
 * profil yalıtımı, `(liste, video)` tekliği, `saved_channel_playlists` için
 * `(profil, liste)` tekliği (çift kaydetme satır çoğaltmaz).
 *
 * Neden testte: `:lists` Android görmediği için gerçek SQLite uyarlaması derlenemiyor.
 * Buradaki fake, *sınandığı* sözleşmeyi taşıyor; SQL tarafı `:app`'te ve şema aynı
 * (`PRIMARY KEY (profile_id, playlist_id)`).
 */
internal class InMemoryPlaylistStore : PlaylistStore {

    private val playlists = LinkedHashMap<Pair<ProfileId, PlaylistId>, Playlist>()
    private val items = LinkedHashMap<Pair<ProfileId, PlaylistId>, LinkedHashMap<VideoId, PlaylistItem>>()
    private val saved = LinkedHashMap<Pair<ProfileId, String>, SavedChannelPlaylist>()

    override fun playlists(profile: ProfileId): List<Playlist> =
        playlists.values.filter { it.profileId == profile }.sortedBy { it.position }

    override fun playlist(profile: ProfileId, id: PlaylistId): Playlist? = playlists[profile to id]

    override fun create(playlist: Playlist) {
        playlists[playlist.profileId to playlist.id] = playlist
        items.getOrPut(playlist.profileId to playlist.id) { LinkedHashMap() }
    }

    override fun rename(profile: ProfileId, id: PlaylistId, name: String) {
        val current = playlists[profile to id] ?: return
        playlists[profile to id] = current.copy(name = name)
    }

    override fun delete(profile: ProfileId, id: PlaylistId) {
        playlists.remove(profile to id)
        items.remove(profile to id)
    }

    override fun reorder(profile: ProfileId, ordered: List<Playlist>) {
        ordered.forEach { playlists[profile to it.id] = it }
    }

    override fun items(profile: ProfileId, id: PlaylistId): List<PlaylistItem> =
        items[profile to id]?.values.orEmpty().sortedBy { it.position }

    override fun insert(item: PlaylistItem): Boolean {
        val slot = items.getOrPut(item.profileId to item.playlistId) { LinkedHashMap() }
        if (slot.containsKey(item.videoId)) return false
        slot[item.videoId] = item
        return true
    }

    override fun remove(profile: ProfileId, id: PlaylistId, video: VideoId) {
        items[profile to id]?.remove(video)
    }

    override fun rewritePositions(profile: ProfileId, id: PlaylistId, items: List<PlaylistItem>) {
        this.items[profile to id] = LinkedHashMap<VideoId, PlaylistItem>().apply {
            items.forEach { put(it.videoId, it) }
        }
    }

    override fun restore(item: PlaylistItem, ordered: List<PlaylistItem>) {
        val slot = items.getOrPut(item.profileId to item.playlistId) { LinkedHashMap() }
        slot.putIfAbsent(item.videoId, item)
        rewritePositions(item.profileId, item.playlistId, ordered)
    }

    override fun count(profile: ProfileId): Int = playlists.values.count { it.profileId == profile }

    override fun deleteProfile(profile: ProfileId) {
        playlists.keys.removeAll { it.first == profile }
        items.keys.removeAll { it.first == profile }
        saved.keys.removeAll { it.first == profile }
    }

    override fun playlistIdsContaining(profile: ProfileId, video: VideoId): Set<PlaylistId> =
        playlists.values
            .filter { it.profileId == profile }
            .filter { playlist ->
                items[profile to playlist.id]?.containsKey(video) == true
            }.mapTo(LinkedHashSet()) { it.id }

    // ------------------------------------------- kanaldan kaydedilen listeler

    override fun savedChannelPlaylists(profile: ProfileId): List<SavedChannelPlaylist> =
        saved.values.filter { it.profileId == profile }.sortedByDescending { it.savedAtMs }

    override fun savedChannelPlaylist(profile: ProfileId, playlistId: String): SavedChannelPlaylist? =
        saved[profile to playlistId]

    override fun isChannelPlaylistSaved(profile: ProfileId, playlistId: String): Boolean =
        saved.containsKey(profile to playlistId)

    override fun saveChannelPlaylist(entry: SavedChannelPlaylist) {
        saved[entry.profileId to entry.playlistId] = entry
    }

    override fun removeChannelPlaylist(profile: ProfileId, playlistId: String): Boolean =
        saved.remove(profile to playlistId) != null
}
