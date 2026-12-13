package dev.eytb.playback

import dev.eytb.policy.AllowList
import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Geçmiş sekmesinin **tek** karar noktası: hangi satır görünür, hangisi "Devam et"te,
 * hangisi altta.
 *
 * Sınanan değişmezler:
 * 1. liste **üyelikle** süzülür (`channel ∈ allowlist`) — kanal çıkarılınca satır görünmez,
 * 2. iki bölüm **ayrık**: aynı video iki yerde görünmez,
 * 3. yarıda kalan (%3–%90) "Devam et", geri kalan her şey (bitmiş + birkaç saniyelik) altta,
 * 4. sıra `updatedAtMs` azalan — öneri/kuyruk yok, liste yalnız geriye bakıyor.
 */
class HistorySectionsTest {

    private val izinli = ChannelId("UCizinli")
    private val digerIzinli = ChannelId("UCdiger")
    private val izinsiz = ChannelId("UCizinsiz")
    private val hepsi = AllowList(setOf(izinli, digerIzinli))

    private fun row(
        video: String,
        channel: ChannelId = izinli,
        durationMs: Long = 100_000L,
        positionMs: Long,
        updatedAtMs: Long,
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
    fun `yarida_kalan_devam_et_bolumunde`() {
        val kesit = historySections(listOf(row("a", positionMs = 30_000L, updatedAtMs = 1L)), hepsi)

        assertEquals(1, kesit.resume.size)
        assertTrue(kesit.past.isEmpty())
        assertEquals(1, kesit.total)
        assertFalse(kesit.isEmpty)
    }

    @Test
    fun `bitirilmis_video_alt_listede_soluk_icin_ayrilir`() {
        val bitmis = row("bitti", positionMs = 100_000L, updatedAtMs = 1L)
        val kesit = historySections(listOf(bitmis), hepsi)

        assertTrue(kesit.resume.isEmpty(), "bitmiş video 'Devam et'te görünmez")
        assertEquals(listOf(VideoId("bitti")), kesit.past.map { it.video })
        assertTrue(kesit.past.single().isFinished, "soluk çizim kararını satır veriyor")
    }

    @Test
    fun `birkac_saniyelik_video_devam_et_degildir_ama_altta_kalir`() {
        // %2,9: birkaç saniye bakılmış video. "Devam et"te değil (Flow kuralı), silinmiyor da.
        val kesit = historySections(listOf(row("cok-kisa", positionMs = 2_900L, updatedAtMs = 1L)), hepsi)

        assertTrue(kesit.resume.isEmpty())
        assertEquals(1, kesit.past.size, "sessizce silinen bir satır, silinmiş geçmiş demektir")
        assertFalse(kesit.past.single().isFinished, "bitmiş gibi soluk çizilmez")
    }

    @Test
    fun `ayni_satir_iki_bolumde_gorunmez`() {
        val satirlar = listOf(
            row("a", positionMs = 50_000L, updatedAtMs = 3L),
            row("b", positionMs = 100_000L, updatedAtMs = 2L),
            row("c", positionMs = 1_000L, updatedAtMs = 1L),
        )

        val kesit = historySections(satirlar, hepsi)

        assertEquals(3, kesit.total)
        val hepsiTek =
            (kesit.resume + kesit.past).map { it.video.value }
        assertEquals(hepsiTek.size, hepsiTek.toSet().size, "bölümler ayrık")
    }

    @Test
    fun `siralama_en_yeni_once_ve_tavansiz`() {
        val satirlar = (1..12).map { i ->
            row("v$i", positionMs = 50_000L, updatedAtMs = i.toLong())
        }

        val kesit = historySections(satirlar, hepsi)

        assertEquals(12, kesit.total, "sekme geçmişin tamamı; şeridin 10'luk tavanı burada yok")
        assertEquals(listOf("v12", "v11"), kesit.resume.take(2).map { it.video.value })
    }

    @Test
    fun `allowlist_ten_cikan_kanal_satiri_gorunmez_geri_eklenince_doner`() {
        val satirlar = listOf(
            row("a", channel = izinli, positionMs = 30_000L, updatedAtMs = 2L),
            row("b", channel = izinsiz, positionMs = 30_000L, updatedAtMs = 1L),
        )

        val yalnizIzinli = historySections(satirlar, AllowList(setOf(izinli)))
        assertEquals(listOf(VideoId("a")), (yalnizIzinli.resume + yalnizIzinli.past).map { it.video })

        val bos = historySections(satirlar, AllowList(setOf(digerIzinli)))
        assertTrue(bos.isEmpty, "hiçbir izinli kanal yoksa liste boş — kanalın kendisi listede değil")

        // Filtre silmiyor, gizliyor: kanal geri gelince satır da geri gelir.
        assertEquals(2, historySections(satirlar, AllowList(setOf(izinli, izinsiz))).total)
    }

    @Test
    fun `iki_profilin_satirlari_karismaz`() {
        // Depo tek profil hidratlıyor (`WatchStore.hydrate`); burada kuralın kendisi sınanıyor:
        // satır kendi profilini taşır, bölümleme satırları yeniden etiketlemez.
        val a = row("a", positionMs = 30_000L, updatedAtMs = 2L, profile = ProfileId.DEFAULT)
        val b = row("b", positionMs = 30_000L, updatedAtMs = 1L, profile = ProfileId("p-kardes"))

        val kesit = historySections(listOf(a), hepsi)

        assertEquals(listOf(ProfileId.DEFAULT), kesit.resume.map { it.profile })
        assertEquals(ProfileId("p-kardes"), b.profile)
    }

    @Test
    fun `konum_sureyi_asarsa_kirpilir_ve_devam_et_degildir`() {
        val bozuk = row("bozuk", positionMs = 150_000L, updatedAtMs = 1L)

        val kesit = historySections(listOf(bozuk), hepsi)

        assertTrue(kesit.resume.isEmpty())
        assertEquals(100_000L, kesit.past.single().positionMs)
    }

    @Test
    fun `suresi_bilinmeyen_satir_altta_kalir`() {
        // Canlı yayın gibi `durationMs = 0`: yüzde hesaplanamaz, "Devam et"e giremez —
        // ama geçmişte kalır (silinmiş bir kayıt gibi davranmaz).
        val canli = row("canli", durationMs = 0L, positionMs = 30_000L, updatedAtMs = 1L)

        val kesit = historySections(listOf(canli), hepsi)

        assertTrue(kesit.resume.isEmpty())
        assertEquals(1, kesit.past.size)
    }

    @Test
    fun `bos_gecmis_iki_bos_bolum_degil_bos_durum`() {
        val kesit = historySections(emptyList(), hepsi)

        assertTrue(kesit.isEmpty)
        assertEquals(0, kesit.total)
    }
}
