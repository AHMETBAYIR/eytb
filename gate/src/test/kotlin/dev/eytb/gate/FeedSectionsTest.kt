package dev.eytb.gate

import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/**
 * "Yeni videolar" bölümlemesi ve tek zaman ekseni (ticket 13).
 *
 * Saat enjekte edilir ([UploadedAtTextTest] ile aynı gerekçe): "son ziyaret" bir an,
 * testin sabit bir anla koşması gerekir. Burada bölge **yok** — kural saat dilimine
 * bakmıyor, yalnız iki anı karşılaştırıyor.
 */
class FeedSectionsTest {

    /** 14 Aralık 2026, 12:00 (İstanbul). */
    private val now: Instant = Instant.parse("2026-12-14T09:00:00Z")

    private fun ago(hours: Long): Instant = now.minus(Duration.ofHours(hours))

    private fun video(id: String, uploadedAt: Instant?): VideoSummary =
        VideoSummary(
            videoId = VideoId(id),
            channelId = ChannelId("UC" + "a".repeat(22)),
            title = id,
            durationSeconds = 300,
            thumbnailUrl = null,
            isShort = null,
            uploadedAt = uploadedAt,
        )

    @Test
    fun `son ziyaret yoksa hicbir sey yeni degil`() {
        // İlk ziyaret: karşılaştırılacak bir "önce" yok. Hepsini yeni işaretlemek
        // ilk açılışı "3 yeni video" gürültüsüne çevirirdi.
        val videos = listOf(video("a", ago(1)), video("b", ago(200)))

        val sections = feedSections(videos, since = null)

        assertAll(
            { assertTrue(sections.newVideos.isEmpty()) },
            { assertEquals(0, sections.newCount) },
            { assertEquals(listOf("a", "b"), sections.olderVideos.map { it.videoId.value }) },
        )
    }

    @Test
    fun `son ziyaretten sonra yayinlananlar yeni`() {
        val videos = listOf(video("yeni", ago(1)), video("eski", ago(48)))

        val sections = feedSections(videos, since = ago(2))

        assertAll(
            { assertEquals(listOf("yeni"), sections.newVideos.map { it.videoId.value }) },
            { assertEquals(listOf("eski"), sections.olderVideos.map { it.videoId.value }) },
        )
    }

    @Test
    fun `tam ziyaret aninda yayinlanan yeni sayilmaz`() {
        // Damga "bu ana kadar gördüm" demek: o anda yayınlanan video görülmüş sayılır.
        val videos = listOf(video("tam", ago(2)), video("sonra", ago(1)))

        val sections = feedSections(videos, since = ago(2))

        assertAll(
            { assertEquals(listOf("sonra"), sections.newVideos.map { it.videoId.value }) },
            { assertEquals(listOf("tam"), sections.olderVideos.map { it.videoId.value }) },
        )
    }

    @Test
    fun `tarihi bilinmeyen video yeni sayilmaz`() {
        // "Yeni" zaman hakkında bir iddia; tarihi olmayan video için kurulamaz
        // (ticket 22: uydurma tarih yazılmaz). Ama gizlenmez: eski bölümde durur.
        val videos = listOf(video("tarihsiz", null), video("eski", ago(48)))

        val sections = feedSections(videos, since = ago(1))

        assertAll(
            { assertTrue(sections.newVideos.isEmpty()) },
            { assertEquals(listOf("tarihsiz", "eski"), sections.olderVideos.map { it.videoId.value }) },
        )
    }

    @Test
    fun `gelecekteki tarih yeni sayilir`() {
        // Saat sıçraması ya da prömiyer: en yakın gerçeği söylemek, videoyu görünmez
        // yapmaktan iyidir.
        val videos = listOf(video("ileri", now.plus(Duration.ofHours(3))))

        val sections = feedSections(videos, since = now)

        assertEquals(listOf("ileri"), sections.newVideos.map { it.videoId.value })
    }

    @Test
    fun `bolumleme sirayi korur`() {
        val videos = listOf(video("n1", ago(1)), video("o1", ago(30)), video("n2", ago(2)))

        val sections = feedSections(videos, since = ago(3))

        assertAll(
            { assertEquals(listOf("n1", "n2"), sections.newVideos.map { it.videoId.value }) },
            { assertEquals(listOf("o1"), sections.olderVideos.map { it.videoId.value }) },
        )
    }

    @Test
    fun `zaman ekseni en yeni once ve tarihsizler sonda`() {
        // Ham liste kanal kanal geliyor; akış tek eksende okunmalı.
        val videos = listOf(
            video("a-eski", ago(50)),
            video("a-yeni", ago(1)),
            video("b-tarihsiz", null),
            video("b-orta", ago(10)),
        )

        val ordered = chronological(videos)

        assertEquals(
            listOf("a-yeni", "b-orta", "a-eski", "b-tarihsiz"),
            ordered.map { it.videoId.value },
        )
    }

    @Test
    fun `esit tarihte giris sirasi korunur`() {
        // Extractor tarihi çoğu kez **gün** çözünürlüğünde veriyor (ticket 22 notu):
        // aynı günün videoları eşit tarihli. Kararlı sıralama olmazsa liste her
        // yenilemede yer değiştirirdi.
        val sameDay = ago(5)
        val videos = listOf(video("ilk", sameDay), video("ikinci", sameDay), video("ucuncu", sameDay))

        assertEquals(
            listOf("ilk", "ikinci", "ucuncu"),
            chronological(videos).map { it.videoId.value },
        )
    }

    @Test
    fun `bolumler birlikte akisin tamamini verir`() {
        // Hiçbir video kaybolmaz, hiçbiri iki kez görünmez.
        val videos = listOf(video("a", ago(1)), video("b", null), video("c", ago(100)))

        val sections = feedSections(chronological(videos), since = ago(2))

        assertEquals(
            videos.map { it.videoId.value }.sorted(),
            (sections.newVideos + sections.olderVideos).map { it.videoId.value }.sorted(),
        )
    }
}
