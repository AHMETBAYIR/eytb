package dev.eytb.index.feed

import dev.eytb.gate.VideoSummary
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import java.time.Duration
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Çevrimdışı sıralayıcının beş kuralı** (ticket 35) — her kural kendi testiyle,
 * her test kuralın **ölçülebilir** iddiasını adlandırıyor.
 *
 * Testler kuralları tek tek de çağırıyor (`orderByFreshness`, `liftUnwatchedChannel`,
 * …): "hangi kural bozuldu" sorusu `rank()` üzerinden bakınca kaybolmasın. Sıra
 * birleşik testte de doğrulanıyor, çünkü kuralların **sırası** da bir karar
 * (`OfflineRanker` KDoc'u).
 */
class OfflineRankerTest {

    private val now: Instant = Instant.parse("2026-12-27T12:00:00Z")
    private val ranker = OfflineRanker()
    private val a = ChannelId("A")
    private val b = ChannelId("B")
    private val c = ChannelId("C")

    // ------------------------------------------------------------- kural 3 (çeşitlilik)

    @Test
    fun `tek kanal feed'i dolduramaz`() {
        // 10 video A'dan, 1 video B'den. B'nin tek videosu tazelik sıralamasında sonda.
        val pool = channelVideos(a, 10, daysAgo = 2) + channelVideos(b, 1, daysAgo = 20)

        val feed = ranker.rank(pool, emptyList(), setOf(a, b), now)

        assertAll(
            // B ilk üçte: tek kanal listenin başını tutamıyor.
            {
                val bAt = feed.ranked.indexOfFirst { it.channelId == b }
                assertTrue(bAt in 0..2, "B ${bAt + 1}. sırada; ilk üçte olmalı")
            },
            // Hiçbir video kaybolmadı (sıralama yeniden yazılıyor, eleme yok).
            { assertEquals(11, feed.ranked.size) },
            { assertEquals(11, feed.ranked.distinctBy { it.videoId }.size) },
            // Tek kanal çoğunlukta olduğu için uzun seri **kaçınılmaz**; ölçü yine de
            // dışarı veriliyor ve bu testin adı "B görünüyor" iddiasını taşıyor.
            // 10:1 dağılımda kuyruk kaçınılmaz: B'den sonra yalnız A kalıyor, ve **bu
            // gösterge yalan söylemiyor** (`maxChannelRun` = 9). Kuralın tuttuğu durum
            // ikinci testte: havuz dengeliyse hiçbir seri 2'yi geçmiyor.
            { assertTrue(feed.metrics.maxChannelRun >= 3, "10 A + 1 B ⇒ seri kaçınılmaz") },
            { assertEquals(9, feed.metrics.headChannelRun) },
        )
    }

    @Test
    fun `uc kanalda hicbir seri ikiyi gecmez`() {
        // Klasik "tek kanal doldurmasın" durumu: üç kanal, eşit sayıda, karışık değil.
        val pool = channelVideos(a, 5, 3) + channelVideos(b, 5, 3) + channelVideos(c, 5, 3)

        val feed = ranker.rank(pool, emptyList(), setOf(a, b, c), now)

        assertAll(
            { assertEquals(15, feed.ranked.size) },
            { assertTrue(feed.metrics.maxChannelRun <= 2, "en uzun seri ${feed.metrics.maxChannelRun}") },
            // Görünen pencere de kurala uyar (tüm liste zaten uyuyor).
            { assertTrue(feed.metrics.headChannelRun <= 2) },
            // İlk üç kart üç ayrı kanal: "ilk ekran karışık".
            { assertEquals(setOf(a, b, c), feed.ranked.take(3).map { it.channelId }.toSet()) },
        )
    }

    @Test
    fun `seri kurali giris sirasini kanal icinde korur`() {
        // Aynı kanalın videoları tazelik sırasını korumalı: kova FIFO, kural 1 bozulmuyor.
        val fresh = video("a-fresh", a, daysAgo = 1)
        val old = video("a-old", a, daysAgo = 400)
        val otherFresh = video("b-fresh", b, daysAgo = 1)
        val otherOld = video("b-old", b, daysAgo = 400)

        val spread = listOf(fresh, old, otherFresh, otherOld).spreadChannels(maxRun = 2)

        assertAll(
            { assertEquals("a-fresh", spread[0].videoId.value) },
            {
                val aOrder = spread.filter { it.channelId == a }.map { it.videoId.value }
                assertEquals(listOf("a-fresh", "a-old"), aOrder)
            },
            {
                val bOrder = spread.filter { it.channelId == b }.map { it.videoId.value }
                assertEquals(listOf("b-fresh", "b-old"), bOrder)
            },
        )
    }

    // --------------------------------------------------------- kural 5 (taze kanal)

    @Test
    fun `yeni eklenen kanal ilk ekranda gorunur`() {
        // A uzun süredir izleniyor: 8 taze videodan **biri** bitirilmiş (o geri çekilir),
        // kalanı ilk ekranı dolduruyor. B az önce eklendi ve hiç izlenmedi; videoları eski.
        val aVideos = channelVideos(a, 8, daysAgo = 1)
        val pool = aVideos + channelVideos(b, 2, daysAgo = 200)
        val history = listOf(finishedSignal(aVideos.first()))

        val feed = ranker.rank(pool, history, setOf(a, b), now)

        assertAll(
            { assertNotNull(feed.metrics.liftedChannel, "öne alma çalışmadı") },
            { assertEquals(b, feed.metrics.liftedChannel) },
            { assertEquals(0, feed.ranked.indexOfFirst { it.channelId == b }, "B ilk kartta değil") },
            // İlk ekranda gerçekten görünüyor (config.firstScreen = 4).
            { assertTrue(feed.ranked.take(4).any { it.channelId == b }) },
            // Kural 5'in bedeli: hiçbir video kaybolmadı.
            { assertEquals(10, feed.ranked.size) },
        )
    }

    @Test
    fun `butun kanallar izlenmisse one alma yok`() {
        val pool = channelVideos(a, 3, 1) + channelVideos(b, 3, 1)
        val history = channelVideos(a, 3, 1).map { finishedSignal(it) } +
            channelVideos(b, 3, 1).map { finishedSignal(it) }

        val feed = ranker.rank(pool, history, setOf(a, b), now)

        assertAll(
            { assertNull(feed.metrics.liftedChannel) },
            // Zaten ilk ekranda iki kanal var; kural "en az bir" idi, "her zaman" değil.
            { assertEquals(setOf(a, b), feed.ranked.take(4).map { it.channelId }.toSet()) },
        )
    }

    @Test
    fun `izlenmemis kanal adayi kendi fonksiyonunda da dogru`() {
        val videos = channelVideos(a, 6, 1) + channelVideos(b, 1, 300)
        val (lifted, channel) = liftUnwatchedChannel(videos, watchedChannels = setOf(a), firstScreen = 4)

        assertAll(
            { assertEquals(b, channel) },
            { assertEquals(b, lifted.first().channelId) },
            { assertEquals(videos.size, lifted.size) },
            // İkinci kez uygulamak hiçbir şeyi değiştirmez (kural idempotent).
            { assertNull(liftUnwatchedChannel(lifted, setOf(a), 4).second) },
        )
    }

    // ---------------------------------------------------- kural 4 (bitirilmiş geri çekilir)

    @Test
    fun `bitirilmis video geri cekilir`() {
        val watchedToEnd = video("a-bitmis", a, daysAgo = 1) // en taze video, ama bitirilmiş
        val unwatched = video("a-izlenmemis", a, daysAgo = 2)

        val feed = ranker.rank(
            pool = listOf(watchedToEnd, unwatched),
            history = listOf(finishedSignal(watchedToEnd)), // FINISHED sinyali
            allowList = setOf(a),
            now = now,
        )

        assertAll(
            { assertEquals(2, feed.ranked.size) }, // gizlenmedi, yalnız geri çekildi
            { assertEquals("a-izlenmemis", feed.ranked[0].videoId.value) },
            { assertEquals("a-bitmis", feed.ranked[1].videoId.value) },
            { assertEquals(1, feed.metrics.demotedFinished) },
        )
    }

    @Test
    fun `bitirilmis videolar kendi icinde tazeligini korur`() {
        val newerFinished = video("a-bitmis-yeni", a, daysAgo = 1)
        val olderFinished = video("a-bitmis-eski", a, daysAgo = 30)
        val unwatched = video("a-izlenmemis", a, daysAgo = 10)

        val feed = ranker.rank(
            pool = listOf(olderFinished, newerFinished, unwatched),
            history = listOf(finishedSignal(newerFinished), finishedSignal(olderFinished)),
            allowList = setOf(a),
            now = now,
        )

        assertEquals(
            listOf("a-izlenmemis", "a-bitmis-yeni", "a-bitmis-eski"),
            feed.ranked.map { it.videoId.value },
        )
    }

    // ------------------------------------------------ kural 2 (yarıda kalan ana sıradan çıkar)

    @Test
    fun `yarida kalan ana siralamaya girmez`() {
        val half = video("a-yarim", a, daysAgo = 1)
        val other = video("a-obur", a, daysAgo = 2)

        val feed = ranker.rank(
            pool = listOf(half, other),
            history = listOf(inProgress(half)),
            allowList = setOf(a),
            now = now,
        )

        assertAll(
            { assertEquals(listOf("a-obur"), feed.ranked.map { it.videoId.value }) },
            { assertEquals(listOf("a-yarim"), feed.resume.map { it.videoId.value }) },
            { assertEquals(1, feed.metrics.resume) },
        )
    }

    @Test
    fun `seritte en son izlenen once`() {
        val first = video("a-bir", a, daysAgo = 1)
        val second = video("a-iki", a, daysAgo = 1)

        val feed = ranker.rank(
            pool = listOf(first, second),
            history = listOf(
                inProgress(first, at = Instant.parse("2026-12-26T10:00:00Z")),
                inProgress(second, at = Instant.parse("2026-12-27T10:00:00Z")),
            ),
            allowList = setOf(a),
            now = now,
        )

        assertAll(
            { assertTrue(feed.ranked.isEmpty()) },
            { assertEquals(listOf("a-iki", "a-bir"), feed.resume.map { it.videoId.value }) },
        )
    }

    // ------------------------------------------------------------ kural 1 (tazelik)

    @Test
    fun `taze video eskisinin onunde`() {
        val old = video("a-eski", a, daysAgo = 400)
        val fresh = video("a-taze", a, daysAgo = 3)

        val ordered = orderByFreshness(listOf(old, fresh), now)

        assertEquals(listOf("a-taze", "a-eski"), ordered.map { it.videoId.value })
    }

    @Test
    fun `tarihi bilinmeyen video sonda kalir`() {
        val undated = video("a-tarihsiz", a, daysAgo = null)
        val old = video("a-eski", a, daysAgo = 400)
        val fresh = video("a-taze", a, daysAgo = 1)

        val ordered = orderByFreshness(listOf(undated, old, fresh), now)

        assertEquals(listOf("a-taze", "a-eski", "a-tarihsiz"), ordered.map { it.videoId.value })
    }

    @Test
    fun `esit tarihlerde giris sirasi korunur`() {
        val first = video("a-bir", a, daysAgo = 5)
        val second = video("a-iki", a, daysAgo = 5)

        val ordered = orderByFreshness(listOf(first, second), now)

        // Kararlı sıralama: aynı tarihli videolar her açılışta aynı yerde (ticket 22:
        // tarih gün çözünürlüğünde, eşitlik yaygın).
        assertEquals(listOf("a-bir", "a-iki"), ordered.map { it.videoId.value })
    }

    @Test
    fun `otuz gun siniri tam gununde`() {
        val exactly = video("a-tam", a, daysAgo = 30)
        val justOver = video("a-ustu", a, daysAgo = 31)

        assertAll(
            { assertTrue(freshnessTier(exactly, now) == TIER_FRESH) },
            { assertTrue(freshnessTier(justOver, now) == TIER_OLDER) },
            { assertTrue(freshnessTier(video("a-yok", a, daysAgo = null), now) == TIER_UNDATED) },
        )
    }

    // -------------------------------------------------------------- politika sınırı

    @Test
    fun `kanal cikarilinca siralamadan da duser`() {
        // B allowlist'ten çıkar: videosu **ve** sıralamaya etkisi (öne alma) kaybolmalı.
        val pool = channelVideos(a, 4, 1) + channelVideos(b, 3, 1)
        val withB = ranker.rank(pool, emptyList(), setOf(a, b), now)
        val withoutB = ranker.rank(pool, emptyList(), setOf(a), now)

        assertAll(
            { assertTrue(withB.ranked.any { it.channelId == b }) },
            { assertFalse(withoutB.ranked.any { it.channelId == b }) },
            { assertFalse(withoutB.resume.any { it.channelId == b }) },
            { assertEquals(3, withoutB.metrics.droppedByAllowList) },
            { assertEquals(4, withoutB.ranked.size) },
            // Sıralamanın geri kalanı da B'siz yeniden kuruldu: ilk ekranda yalnız A var.
            { assertEquals(setOf(a), withoutB.ranked.take(4).map { it.channelId }.toSet()) },
        )
    }

    @Test
    fun `bos allowlist fail-closed`() {
        val feed = ranker.rank(channelVideos(a, 3, 1), emptyList(), emptySet(), now)

        assertAll(
            { assertTrue(feed.ranked.isEmpty()) },
            { assertTrue(feed.resume.isEmpty()) },
            { assertEquals(3, feed.metrics.droppedByAllowList) },
        )
    }

    @Test
    fun `baska profilin gecmisi baska sonuc uretir`() {
        val pool = channelVideos(a, 2, 1) + channelVideos(b, 2, 1)
        val noHistory = ranker.rank(pool, emptyList(), setOf(a, b), now)
        val watchedA = ranker.rank(pool, channelVideos(a, 2, 1).map { inProgress(it) }, setOf(a, b), now)

        assertAll(
            // Geçmişi olmayan profilde iki kanal ilk ekranda; olan profilde A sıradan çıktı.
            { assertEquals(setOf(a, b), noHistory.metrics.firstScreenChannels.toSet()) },
            { assertFalse(watchedA.ranked.any { it.channelId == a }) },
            { assertEquals(listOf(b), watchedA.metrics.firstScreenChannels) },
        )
    }

    // ---------------------------------------------------------------------- yardımcılar

    private fun channelVideos(
        channel: ChannelId,
        count: Int,
        daysAgo: Int,
    ): List<VideoSummary> = (1..count).map { video("${channel.value}-$it", channel, daysAgo) }

    private fun video(
        id: String,
        channel: ChannelId,
        daysAgo: Int?,
    ): VideoSummary = VideoSummary(
        videoId = VideoId(id),
        channelId = channel,
        title = id,
        durationSeconds = 600,
        thumbnailUrl = null,
        isShort = null,
        uploadedAt = daysAgo?.let { now.minus(Duration.ofDays(it.toLong())) },
    )

    private fun inProgress(
        video: VideoSummary,
        at: Instant = now.minus(Duration.ofHours(1)),
    ): WatchSignal = WatchSignal(video.videoId, video.channelId, WatchState.IN_PROGRESS, at)

    private fun finishedSignal(video: VideoSummary): WatchSignal =
        WatchSignal(video.videoId, video.channelId, WatchState.FINISHED, now.minus(Duration.ofHours(2)))
}
