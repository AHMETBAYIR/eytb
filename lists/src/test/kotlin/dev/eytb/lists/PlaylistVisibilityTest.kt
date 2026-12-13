package dev.eytb.lists

import dev.eytb.policy.AllowList
import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Görünürlük + kuyruk planı — ticket 21'in politika cümlesinin testi.
 *
 * "Kanal allowlist'ten çıkarılırsa o öğeler listede görünmez olur; liste kalır, öğe dönerse
 * geri gelir." + "Tümünü oynat yalnızca izin verilen öğeleri çalar."
 */
class PlaylistVisibilityTest {

    private val profile = ProfileId("p1")
    private val listId = PlaylistId("l1")
    private val a = ChannelId("a")
    private val b = ChannelId("b")

    private fun item(video: String, channel: ChannelId, position: Int) = PlaylistItem(
        playlistId = listId,
        profileId = profile,
        videoId = VideoId(video),
        channelId = channel,
        title = video,
        durationSeconds = 60,
        thumbnailUrl = null,
        position = position,
        addedAtMs = 0L,
    )

    private val items = listOf(
        item("v1", a, 0),
        item("v2", b, 1),
        item("v3", a, 2),
    )

    @Test
    fun `allowlist disindaki kanalin ogesi gorunmez`() {
        val visible = visibleItems(items, AllowList(setOf(a)))

        assertEquals(listOf("v1", "v3"), visible.visible.map { it.videoId.value })
        assertEquals(1, visible.hiddenCount)
        assertEquals(3, visible.total)
    }

    @Test
    fun `kanal geri eklenince oge ayni pozisyonda doner`() {
        val without = visibleItems(items, AllowList(setOf(a)))
        val back = visibleItems(items, AllowList(setOf(a, b)))

        assertEquals(listOf("v1", "v3"), without.visible.map { it.videoId.value })
        // Silinmedi, gizlendi: geri geldiğinde **kendi** pozisyonu (1) korunuyor.
        assertEquals(listOf(0, 1, 2), back.visible.map { it.position })
        assertEquals("v2", back.visible[1].videoId.value)
    }

    @Test
    fun `hepsi gizliyse bu bos listeden ayri bir durumdur`() {
        val visible = visibleItems(items, AllowList.EMPTY)

        assertTrue(visible.isEmpty)
        assertTrue(visible.isFullyHidden)
        assertEquals(3, visible.hiddenCount)
    }

    @Test
    fun `gercekten bos liste tamamen gizliden ayri`() {
        val visible = visibleItems(emptyList(), AllowList.EMPTY)

        assertTrue(visible.isEmpty)
        assertFalse(visible.isFullyHidden)
        assertEquals(0, visible.total)
    }

    @Test
    fun `kuyruk plani yalniz izinli ogeleri sirali tasir`() {
        val plan = playlistQueuePlan(items, AllowList(setOf(a)))

        assertEquals(listOf("v1", "v3"), plan.ids.map { it.value })
        assertEquals(0, plan.startIndex)
        assertTrue(plan.canStart)
    }

    @Test
    fun `kuyruk plani dokunulan ogeden baslar`() {
        val plan = playlistQueuePlan(items, AllowList(setOf(a, b)), fromVideoId = VideoId("v2"))

        assertEquals(listOf("v1", "v2", "v3"), plan.ids.map { it.value })
        assertEquals(1, plan.startIndex)
    }

    @Test
    fun `izinli olmayan ogeden baslanamaz ilk izinliye duser`() {
        // v2 artık izinli değil: planda yok, startIndex ilk izinli öğe (0).
        val plan = playlistQueuePlan(items, AllowList(setOf(a)), fromVideoId = VideoId("v2"))

        assertEquals(listOf("v1", "v3"), plan.ids.map { it.value })
        assertEquals(0, plan.startIndex)
        assertTrue(plan.canStart)
    }

    @Test
    fun `hicbir oge izinli degilse Tumunu oynat baslamaz`() {
        val plan = playlistQueuePlan(items, AllowList.EMPTY)

        assertTrue(plan.isEmpty)
        assertFalse(plan.canStart)
    }

    @Test
    fun `plan yalniz kimlik tasir`() {
        // Kanıt: plan nesnesinin taşıdığı tek koleksiyon kimlikler. Adres/izin yok.
        val plan = playlistQueuePlan(items, AllowList(setOf(a)))

        assertEquals(listOf(VideoId("v1"), VideoId("v3")), plan.ids)
    }
}
