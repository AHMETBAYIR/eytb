package dev.eytb.lists

import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Kanaldan kitaplığa kaydetme** (ticket 36 ek kapsam) — saf kurallar + depo sözleşmesi.
 *
 * Ürün sahibinin dört iddiası burada kilitleniyor:
 *
 * 1. kaydet → depoda satır oluşur (ve yerel listelerden **ayırt edilebilir**),
 * 2. kaydı kaldır → satır gider,
 * 3. kanal allowlist'ten çıkınca satır **kalır** ama liste boş görünür (tek satır açıklama),
 * 4. kaydedilmiş liste açıldığında yabancı kanal videoları görünmez.
 *
 * (4) bu sınıfta değil `:gate/PlaylistGateTest`'te: süzgeç kapının işi (ADR-0007), depo
 * değil. Buradaki testler deponun ve boşluk kuralının sözleşmesini tutuyor.
 */
class SavedChannelPlaylistTest {

    private val cocuk = ProfileId("p-cocuk")
    private val kardes = ProfileId("p-kardes")
    private val kurzgesagt = ChannelId("UCsXVk37bltHxD1rDPwtNM8Q")

    private fun entry(
        playlistId: String = "PLFs4vir_WsTygaVbFuJquGLnjwc9Jmdz8",
        profile: ProfileId = cocuk,
        videoCount: Int? = 22,
        savedAtMs: Long = 1_000,
    ) = SavedChannelPlaylist(
        playlistId = playlistId,
        profileId = profile,
        channelId = kurzgesagt,
        channelName = "Kurzgesagt",
        name = "What if...",
        videoCount = videoCount,
        savedAtMs = savedAtMs,
    )

    @Test
    fun `kaydet depoda satir olusturur ve yerel listeden ayirt edilir`() {
        val store = InMemoryPlaylistStore()

        store.saveChannelPlaylist(entry())

        assertAll(
            { assertEquals(listOf(entry()), store.savedChannelPlaylists(cocuk)) },
            { assertTrue(store.isChannelPlaylistSaved(cocuk, "PLFs4vir_WsTygaVbFuJquGLnjwc9Jmdz8")) },
            // Yerel listeler **etkilenmez**: iki kavram iki tablo.
            { assertEquals(emptyList<Playlist>(), store.playlists(cocuk)) },
            { assertEquals(0, store.count(cocuk)) },
            // Kaynak kanal satırda: `Listeler` sekmesi "· Kurzgesagt" yazabilsin.
            { assertEquals(kurzgesagt, store.savedChannelPlaylist(cocuk, "PLFs4vir_WsTygaVbFuJquGLnjwc9Jmdz8")?.channelId) },
        )
    }

    @Test
    fun `ayni liste iki kez kaydedilirse tek satir kalir`() {
        val store = InMemoryPlaylistStore()

        store.saveChannelPlaylist(entry(savedAtMs = 1))
        store.saveChannelPlaylist(entry(savedAtMs = 2, videoCount = 23))

        assertEquals(1, store.savedChannelPlaylists(cocuk).size)
        // İkinci yazma **tazeler**: ad/sayı kaynakta değişmiş olabilir.
        assertEquals(23, store.savedChannelPlaylists(cocuk).single().videoCount)
    }

    @Test
    fun `kaydi kaldir satiri siler`() {
        val store = InMemoryPlaylistStore()
        store.saveChannelPlaylist(entry())

        val removed = store.removeChannelPlaylist(cocuk, "PLFs4vir_WsTygaVbFuJquGLnjwc9Jmdz8")

        assertAll(
            { assertTrue(removed) },
            { assertEquals(emptyList<SavedChannelPlaylist>(), store.savedChannelPlaylists(cocuk)) },
            { assertFalse(store.isChannelPlaylistSaved(cocuk, "PLFs4vir_WsTygaVbFuJquGLnjwc9Jmdz8")) },
            { assertNull(store.savedChannelPlaylist(cocuk, "PLFs4vir_WsTygaVbFuJquGLnjwc9Jmdz8")) },
            // İkinci kaldırma no-op: kayıt yokken "sildim" demek yanlış olurdu.
            { assertFalse(store.removeChannelPlaylist(cocuk, "PLFs4vir_WsTygaVbFuJquGLnjwc9Jmdz8")) },
        )
    }

    @Test
    fun `kanal allowlistten cikinca satir kalir liste bos gorunur`() {
        val store = InMemoryPlaylistStore()
        store.saveChannelPlaylist(entry())

        // Allowlist'ten çıkarmak **depoya dokunmaz**: kayıt kullanıcı verisidir, izin değil.
        val saved = store.savedChannelPlaylists(cocuk).single()

        assertAll(
            { assertEquals("Kurzgesagt", saved.channelName) },
            // Kapı artık o kanalın hiçbir öğesini geçirmiyor: `keptCount = 0`.
            {
                assertEquals(
                    SavedPlaylistEmptiness.AllFiltered,
                    savedPlaylistEmptiness(saved.videoCount, keptCount = 0),
                )
            },
            // Kanal geri eklenince liste kendiliğinden dolar — satır hiç silinmediği için.
            { assertEquals(SavedPlaylistEmptiness.HasItems, savedPlaylistEmptiness(saved.videoCount, keptCount = 3)) },
        )
    }

    @Test
    fun `bosluk kurali kaynak bos ile suzulmusu ayirir`() {
        assertAll(
            // Kaynak boş: "Bu liste boş".
            { assertEquals(SavedPlaylistEmptiness.EmptySource, savedPlaylistEmptiness(declaredCount = 0, keptCount = 0)) },
            // Sayı bilinmiyor ve hiç öğe yok: kaynak boş sayılır ("izinli değil" demek için kanıt yok).
            { assertEquals(SavedPlaylistEmptiness.EmptySource, savedPlaylistEmptiness(declaredCount = null, keptCount = 0)) },
            // Kaynak dolu ama hiçbiri geçmedi: "Bu listede izinli video yok."
            { assertEquals(SavedPlaylistEmptiness.AllFiltered, savedPlaylistEmptiness(declaredCount = 22, keptCount = 0)) },
            // Kısmi süzülme boş durum değil: liste çizilir, yalnız görünen sayı düşer.
            { assertEquals(SavedPlaylistEmptiness.HasItems, savedPlaylistEmptiness(declaredCount = 22, keptCount = 2)) },
        )
    }

    @Test
    fun `kayit profil basina`() {
        val store = InMemoryPlaylistStore()
        store.saveChannelPlaylist(entry(profile = cocuk))
        store.saveChannelPlaylist(entry(playlistId = "PL-kardes", profile = kardes))

        assertAll(
            { assertEquals(1, store.savedChannelPlaylists(cocuk).size) },
            { assertEquals(1, store.savedChannelPlaylists(kardes).size) },
            // ADR-0006: iki kardeş birbirinin kitaplığını görmez.
            { assertFalse(store.isChannelPlaylistSaved(cocuk, "PL-kardes")) },
            { assertNull(store.savedChannelPlaylist(cocuk, "PL-kardes")) },
        )

        store.deleteProfile(kardes)

        assertAll(
            { assertEquals(1, store.savedChannelPlaylists(cocuk).size) },
            { assertEquals(emptyList<SavedChannelPlaylist>(), store.savedChannelPlaylists(kardes)) },
        )
    }
}
