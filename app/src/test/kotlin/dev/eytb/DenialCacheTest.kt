package dev.eytb

import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * **Denetim kaydının sınırı** (ticket 18): *"kayıt cihazda, sınırlı boyutta (son N)"* ve
 * *"profil başına"* (ADR-0006).
 *
 * Neden burada: bu kural Android'siz saf Kotlin ([DenialCache]), dolayısıyla emülatörsüz
 * sınanabiliyor. Diskteki tarafı (`eytb_audit.db`) cihazda doğrulanır; ama "sınır gerçekten
 * uygulanıyor mu, **en yeni** mi kalıyor, bir profilin yoğun günü diğerinin kaydını itiyor mu"
 * sorularının cevabı bu dosyada kilitli.
 */
class DenialCacheTest {

    private val cocuk = ProfileId.DEFAULT
    private val kardes = ProfileId("kardes")

    private fun row(id: String, reason: DenyReason = DenyReason.CHANNEL_NOT_ALLOWED) = DenialRow(
        at = Instant.parse("2026-12-14T09:00:00Z"),
        video = VideoId(id),
        channel = ChannelId("kanal"),
        reason = reason,
    )

    @Test
    fun `sinir asilinca en yeni kayitlar kalir en eski duser`() {
        val cache = DenialCache(keepPerProfile = 3)

        listOf("v1", "v2", "v3", "v4", "v5").forEach { cache.add(cocuk, row(it)) }

        // En yeni önce: v5, v4, v3. v1/v2 kırpıldı.
        assertEquals(
            listOf("v5", "v4", "v3"),
            cache.rows(cocuk).map { it.video.value },
            "kırpma en yeniyi korumalı — sınır dolunca yeni kayıtlar sessizce düşmemeli",
        )
        assertEquals(3, cache.count(cocuk))
    }

    @Test
    fun `sinir profil basinadir — bir cocugun yogun gunu kardesin kaydini itmez`() {
        val cache = DenialCache(keepPerProfile = 2)

        cache.add(cocuk, row("c1"))
        cache.add(kardes, row("k1"))
        cache.add(cocuk, row("c2"))
        cache.add(cocuk, row("c3"))
        cache.add(kardes, row("k2"))

        assertEquals(listOf("c3", "c2"), cache.rows(cocuk).map { it.video.value })
        assertEquals(listOf("k2", "k1"), cache.rows(kardes).map { it.video.value })
    }

    @Test
    fun `temizleme yalniz o profilin satirlarini siler ve sayisini dondurur`() {
        val cache = DenialCache(keepPerProfile = 10)
        cache.add(cocuk, row("c1"))
        cache.add(cocuk, row("c2"))
        cache.add(kardes, row("k1"))

        val removed = cache.remove(cocuk)

        assertEquals(2, removed, "ekran 'n kayıt silindi' diyebilmeli")
        assertTrue(cache.rows(cocuk).isEmpty())
        assertEquals(1, cache.count(kardes), "kardeşin kaydı temizlenmemeli (ADR-0006)")
    }

    @Test
    fun `limit gosterilenden fazlaysa depodan fazlasi istenmez`() {
        // `rows(limit)` ekranın "son N" gösterme sınırı; depo sınırı ondan bağımsız.
        val cache = DenialCache(keepPerProfile = 10)
        repeat(6) { cache.add(cocuk, row("v$it")) }

        assertEquals(2, cache.rows(cocuk, limit = 2).size)
        assertEquals(listOf("v5", "v4"), cache.rows(cocuk, limit = 2).map { it.video.value })
    }

    @Test
    fun `diskten yukleme sonrasi da sinir uygulanir`() {
        // Süreç yazma ortasında ölmüşse dosya sınırın üstünde kalmış olabilir: açılışta kırpılır.
        val cache = DenialCache(keepPerProfile = 2)

        cache.replaceAll(
            listOf(
                DenialCache.Entry(cocuk, row("v4")),
                DenialCache.Entry(cocuk, row("v3")),
                DenialCache.Entry(cocuk, row("v2")),
                DenialCache.Entry(kardes, row("k1")),
            ),
        )

        assertEquals(listOf("v4", "v3"), cache.rows(cocuk).map { it.video.value })
        assertEquals(listOf("k1"), cache.rows(kardes).map { it.video.value })
    }

    @Test
    fun `gerekce kayitta korunur`() {
        val cache = DenialCache(keepPerProfile = 5)
        cache.add(cocuk, row("v1", DenyReason.BUDGET_EXHAUSTED))
        cache.add(cocuk, row("v2", DenyReason.OUTSIDE_SCHEDULE))

        assertEquals(
            listOf(DenyReason.OUTSIDE_SCHEDULE, DenyReason.BUDGET_EXHAUSTED),
            cache.rows(cocuk).map { it.reason },
        )
    }
}
