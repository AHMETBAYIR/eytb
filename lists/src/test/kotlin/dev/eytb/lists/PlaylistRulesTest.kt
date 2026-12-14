package dev.eytb.lists

import dev.eytb.policy.AllowList
import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Ekleme ve sıra kuralları — emülatörsüz.
 *
 * Her test ticket 21'in bir cümlesini kanıtlıyor: "aynı video iki kez eklenmez",
 * "sıralama (yukarı-aşağı) ve öğe silme", "listeye yalnızca allowlist içindeki videolar
 * girebilir".
 */
class PlaylistRulesTest {

    private val profile = ProfileId("p1")
    private val listId = PlaylistId("l1")
    private val allowed = ChannelId("allowed")
    private val blocked = ChannelId("blocked")
    private val allowList = AllowList(setOf(allowed))

    private fun item(
        video: String,
        channel: ChannelId = allowed,
        position: Int = 0,
        title: String = video,
    ) = PlaylistItem(
        playlistId = listId,
        profileId = profile,
        videoId = VideoId(video),
        channelId = channel,
        title = title,
        durationSeconds = 60,
        thumbnailUrl = null,
        position = position,
        addedAtMs = 1_000L,
    )

    @Test
    fun `bos listeye ekleme pozisyon sifirdan baslar`() {
        val outcome = PlaylistRules.add(emptyList(), item("v1"), allowList)

        val added = assertIs<AddOutcome.Added>(outcome)
        assertEquals(0, added.item.position)
    }

    @Test
    fun `sona ekleme MAX arti bir`() {
        val existing = listOf(item("v1", position = 0), item("v2", position = 1), item("v3", position = 4))

        val added = assertIs<AddOutcome.Added>(
            PlaylistRules.add(existing, item("v4"), allowList),
        )
        // Boşluk (3) yeniden kullanılmaz: MAX(position)+1 = 5. Flow'un DAO'su da böyle.
        assertEquals(5, added.item.position)
    }

    @Test
    fun `ayni video ikinci kez eklenmez`() {
        val existing = listOf(item("v1", position = 0), item("v2", position = 1))

        val outcome = PlaylistRules.add(existing, item("v1"), allowList)

        assertIs<AddOutcome.AlreadyPresent>(outcome)
        // Satır sayısı ve pozisyonlar değişmedi: ölü satır yok.
        assertEquals(listOf(0, 1), PlaylistRules.ordered(existing).map { it.position })
    }

    @Test
    fun `allowlist disindaki kanal listeye giremez`() {
        val outcome = PlaylistRules.add(emptyList(), item("v1", channel = blocked), allowList)

        val notAllowed = assertIs<AddOutcome.NotAllowed>(outcome)
        assertEquals(blocked, notAllowed.channelId)
    }

    @Test
    fun `izin kontrolu teklikten once gelir`() {
        // İzinsiz kanalın aynı videosu "zaten listede" cevabı almamalı: o cevap, izinsiz
        // bir satırın listede durduğunu kabul etmek olurdu.
        val existing = listOf(item("v1", channel = blocked, position = 0))

        assertIs<AddOutcome.NotAllowed>(PlaylistRules.add(existing, item("v1", channel = blocked), allowList))
    }

    @Test
    fun `yukari tasima ilk ogede hicbir sey yapmaz`() {
        val existing = listOf(item("v1", position = 0), item("v2", position = 1))

        val moved = PlaylistRules.moveUp(existing, VideoId("v1"))

        assertEquals(listOf("v1", "v2"), moved.map { it.videoId.value })
        assertEquals(listOf(0, 1), moved.map { it.position })
    }

    @Test
    fun `asagi tasima son ogede hicbir sey yapmaz`() {
        val existing = listOf(item("v1", position = 0), item("v2", position = 1))

        val moved = PlaylistRules.moveDown(existing, VideoId("v2"))

        assertEquals(listOf("v1", "v2"), moved.map { it.videoId.value })
    }

    @Test
    fun `yukari tasima permutasyondur`() {
        val existing = listOf(item("v1", position = 0), item("v2", position = 1), item("v3", position = 2))

        val moved = PlaylistRules.moveUp(existing, VideoId("v3"))

        assertEquals(listOf("v1", "v3", "v2"), moved.map { it.videoId.value })
        // Permütasyon: uzunluk ve kimlik kümesi korunur, pozisyonlar 0..n-1.
        assertEquals(3, moved.size)
        assertEquals(setOf("v1", "v2", "v3"), moved.map { it.videoId.value }.toSet())
        assertEquals(listOf(0, 1, 2), moved.map { it.position })
    }

    @Test
    fun `silme sonrasi bosluk kapanir`() {
        // v1 silindi: 0, 2, 3 kaldı.
        val remaining = listOf(item("v2", position = 2), item("v3", position = 3))

        val closed = PlaylistRules.closeGap(remaining)

        assertEquals(listOf(0, 1), closed.map { it.position })
        assertEquals(listOf("v2", "v3"), closed.map { it.videoId.value })
    }

    @Test
    fun `olmayan video tasinamaz`() {
        val existing = listOf(item("v1", position = 0))

        assertEquals(1, PlaylistRules.moveUp(existing, VideoId("yok")).size)
    }

    @Test
    fun `liste sirasi oge sirasindan bagimsiz`() {
        val a = Playlist(PlaylistId("a"), profile, "A", position = 0, createdAtMs = 1)
        val b = Playlist(PlaylistId("b"), profile, "B", position = 1, createdAtMs = 2)
        val c = Playlist(PlaylistId("c"), profile, "C", position = 2, createdAtMs = 3)

        val moved = PlaylistRules.move(listOf(a, b, c), PlaylistId("c"), -1)

        assertEquals(listOf("a", "c", "b"), moved.map { it.id.value })
        assertEquals(listOf(0, 1, 2), moved.map { it.position })
    }

    /**
     * **Listeden çıkarma geri alınabilir ve sıra korunur** (denetim `library.md` #5).
     *
     * Adımlar `AppContainer.removeFromPlaylist` / `restorePlaylistItem` ile **aynı**: çıkar →
     * boşluğu kapat → geri al. Kanıt iki şeyi kilitliyor:
     * 1. çıkarma geri alınabilir (satır geri döner),
     * 2. geri alma satırı **eski yerine** koyar — sona eklemez. Sona ekleme `[a, c, b]`
     *    üretirdi; upstream de (`PlaylistDao.kt:183-189`) pozisyonu koruyor.
     */
    @Test
    fun `listeden cikarma geri alinabilir ve sira korunur`() {
        val store = InMemoryPlaylistStore()
        store.create(
            Playlist(
                id = listId,
                profileId = profile,
                name = "Liste",
                position = 0,
                createdAtMs = 1_000L,
            ),
        )
        listOf("a", "b", "c").forEachIndexed { index, id ->
            store.insert(item(video = id, position = index))
        }
        val before = PlaylistRules.ordered(store.items(profile, listId))
        assertEquals(listOf("a", "b", "c"), before.map { it.videoId.value })

        // Çıkar (ortadaki): kural "boşluğu kapat", silme geri alınabilir olsun diye satır elde.
        val cikarilan = before.first { it.videoId == VideoId("b") }
        store.remove(profile, listId, cikarilan.videoId)
        store.rewritePositions(
            profile,
            listId,
            PlaylistRules.closeGap(before.filterNot { it.videoId == cikarilan.videoId }),
        )
        assertEquals(listOf("a", "c"), store.items(profile, listId).map { it.videoId.value })

        // Geri al: satır **eski yerine** döner, pozisyonlar yeniden 0..n-1 olur.
        store.restore(
            cikarilan,
            PlaylistRules.insertAt(store.items(profile, listId), cikarilan, cikarilan.position),
        )
        val sonra = store.items(profile, listId)
        assertEquals(listOf("a", "b", "c"), sonra.map { it.videoId.value })
        assertEquals(listOf(0, 1, 2), sonra.map { it.position })

        // Geri alma ikinci satır üretmez: aynı video geri alınmadan önce yeniden eklenmişse satır tektir.
        store.restore(
            cikarilan,
            PlaylistRules.insertAt(store.items(profile, listId), cikarilan, cikarilan.position),
        )
        assertEquals(3, store.items(profile, listId).size)
    }

    @Test
    fun `liste sirasinda ucta no-op`() {
        val a = Playlist(PlaylistId("a"), profile, "A", position = 0, createdAtMs = 1)
        val b = Playlist(PlaylistId("b"), profile, "B", position = 1, createdAtMs = 2)

        assertEquals(listOf("a", "b"), PlaylistRules.move(listOf(a, b), PlaylistId("a"), -1).map { it.id.value })
        assertEquals(listOf("a", "b"), PlaylistRules.move(listOf(a, b), PlaylistId("b"), +1).map { it.id.value })
        assertTrue(PlaylistRules.move(listOf(a, b), PlaylistId("a"), +1).isNotEmpty())
    }
}
