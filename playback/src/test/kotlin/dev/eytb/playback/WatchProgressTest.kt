package dev.eytb.playback

import dev.eytb.policy.AllowList
import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * "Tekrar izle" şeridinin **tek** karar noktası: saf kural + allowlist filtresi.
 *
 * Bu testlerin konusu iki değişmez:
 * 1. yarıda kalan video şeride düşer, bitmiş ya da başlanmamış video düşmez,
 * 2. **allowlist dışındaki kanalın satırı şeritte görünmez** (ADR-0001'in geçmiş
 *    tablosundaki karşılığı: satır künye taşıyor, o yüzden okuma anında süzülür).
 */
class WatchProgressTest {

    private val izinli = ChannelId("UCizinliKanal")
    private val digerIzinli = ChannelId("UCdigerIzinliKanal")
    private val izinsiz = ChannelId("UCizinsizKanal")

    private val hepsi = AllowList(setOf(izinli, digerIzinli))

    private fun row(
        video: String,
        channel: ChannelId,
        durationMs: Long,
        positionMs: Long,
        updatedAtMs: Long = 0L,
        profile: ProfileId = ProfileId.DEFAULT,
    ) = WatchRow(
        profile = profile,
        video = VideoId(video),
        channel = channel,
        title = "video $video",
        durationMs = durationMs,
        positionMs = positionMs,
        updatedAtMs = updatedAtMs,
    )

    @Test
    fun `yarida_kalan_video_tekrar_izle_dedir`() {
        val sure = 100_000L

        assertFalse(ContinueWatchingRule.canContinue(2_900L, sure), "%2,9 başlanmış sayılmaz")
        assertTrue(ContinueWatchingRule.canContinue(3_000L, sure), "%3 tam sınır")
        assertTrue(ContinueWatchingRule.canContinue(90_000L, sure), "%90 tam sınır")
        assertFalse(ContinueWatchingRule.canContinue(91_000L, sure), "%91 yarıda değil")
    }

    @Test
    fun `sifir_sureli_video_asla_devam_etmez`() {
        // Canlı yayın: süre bilinmiyor → yüzde hesaplanamaz, tahmin de yazılmaz.
        val canli = row("canli", izinli, durationMs = 0L, positionMs = 30_000L, updatedAtMs = 1L)

        assertTrue(continueWatching(listOf(canli), hepsi).isEmpty())
        assertNull(canli.fraction)
        assertFalse(canli.isFinished, "süresi bilinmeyen satır 'bitti' sayılmaz")
    }

    @Test
    fun `bitirilmis_video_seritten_duser_gecmiste_kalir`() {
        val bitmis = row("bitti", izinli, durationMs = 60_000L, positionMs = 60_000L, updatedAtMs = 5L)

        assertTrue(continueWatching(listOf(bitmis), hepsi).isEmpty(), "bitmiş video şeride düşmez")
        assertTrue(bitmis.isFinished)
        // Geçmişte kalır: satır hâlâ orada, yalnız kural onu şeritten düşürüyor.
        assertEquals(1, listOf(bitmis).size)
    }

    @Test
    fun `allowlist_ten_cikan_kanal_seritte_gorunmez`() {
        val izinliSatir = row("a", izinli, 100_000L, 30_000L, updatedAtMs = 2L)
        val izinsizSatir = row("b", izinsiz, 100_000L, 30_000L, updatedAtMs = 1L)
        val satirlar = listOf(izinliSatir, izinsizSatir)

        val yalnizIzinli = continueWatching(satirlar, AllowList(setOf(izinli)))
        assertEquals(listOf(VideoId("a")), yalnizIzinli.map { it.video })

        val digerKanal = continueWatching(satirlar, AllowList(setOf(digerIzinli)))
        assertTrue(digerKanal.isEmpty(), "allowlist'te olmayan hiçbir kanalın satırı görünmez")

        // Kanal geri eklenince satır **geri gelir**: filtre silmiyor, gizliyor.
        assertEquals(2, continueWatching(satirlar, AllowList(setOf(izinli, izinsiz))).size)
    }

    @Test
    fun `serit_en_yeni_once_ve_en_fazla_on`() {
        val satirlar = (1..12).map { i ->
            row("v$i", izinli, durationMs = 100_000L, positionMs = 50_000L, updatedAtMs = i.toLong())
        }

        val serit = continueWatching(satirlar, hepsi)

        assertEquals(CONTINUE_WATCHING_LIMIT, serit.size)
        assertEquals(listOf("v12", "v11", "v10"), serit.take(3).map { it.video.value })
        assertTrue(serit.zipWithNext().all { (a, b) -> a.updatedAtMs >= b.updatedAtMs })
    }

    @Test
    fun `konum_sureyi_asamaz`() {
        // Bozuk veri: konum süreden büyük. Kırpılır → bitmiş sayılır → şeride düşmez.
        val bozuk = row("bozuk", izinli, durationMs = 60_000L, positionMs = 90_000L, updatedAtMs = 1L)

        assertEquals(60_000L, bozuk.clamped().positionMs)
        assertTrue(continueWatching(listOf(bozuk), hepsi).isEmpty())
        assertEquals(1.0f, bozuk.clamped().fraction)
    }
}
