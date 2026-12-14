package dev.eytb

import dev.eytb.gate.VideoSummary
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * **Feed durumu** (`feed-cards.md` #1, #2, #3, #5, #15) — emülatörsüz.
 *
 * Ekranın kendisi Compose, ama kararlar saf: `feedFrame` (ilk kare / boş / içerik), `feedVideos`
 * (tekilleştirme), `shouldReloadFeed` + [FeedLoadKey] (oynatıcıdan dönüşte yeniden çekmeme),
 * [FeedScroll] (kaydırma çıpası) ve `freshnessSummary` (saatin **yalnız** şeritte olması).
 * Bu testler tam olarak o kararları kilitliyor; Compose tarafında kurulum iddiası yok — o
 * kısmın kanıtı cihaz turu (rapor bunu ayrıca söylüyor).
 */
class FeedFrameTest {

    private val channel = ChannelId("UCkanal")
    private val simdi = Instant.parse("2026-05-01T12:00:00Z")

    private fun video(id: String, uploadedAt: Instant? = null) =
        VideoSummary(
            videoId = VideoId(id),
            channelId = channel,
            title = id,
            durationSeconds = 60,
            thumbnailUrl = null,
            isShort = null,
            uploadedAt = uploadedAt,
        )

    /**
     * **İlk karede "video yok" yazmaz** (denetim `feed-cards.md` #1).
     *
     * Kare `null` = "yükleme daha başlamadı" (efekt kompozisyondan **sonra** koşuyor). Bunu
     * "boş" saymak, çocuğa hiçbir şey denenmeden "liste boş döndü" yazdırıyordu. Boş iddiası
     * yalnız **denendikten** sonra kuruluyor — ve indeks boşsa o bile "hazırlanıyor" oluyor.
     */
    @Test
    fun `ilk karede video yok yazmaz`() {
        val ilkKare = feedFrame(
            videos = null,
            channels = listOf(channel),
            lastVisit = null,
            error = null,
            indexedVideos = 0,
            offline = false,
            lastUpdated = null,
        )
        assertEquals(FeedPhase.Loading, ilkKare.phase, "henüz denenmedi: boş demek yalan")

        // Denendi, hata yok, indeks boş: "hazırlanıyor" (kanallar var, tarama sürüyor).
        assertEquals(
            FeedPhase.Preparing,
            feedFrame(
                videos = emptyList(),
                channels = listOf(channel),
                lastVisit = null,
                error = null,
                indexedVideos = 0,
                offline = false,
                lastUpdated = null,
            ).phase,
        )

        // Denendi ve gerçekten boş.
        assertEquals(
            FeedPhase.Empty,
            feedFrame(
                videos = emptyList(),
                channels = listOf(channel),
                lastVisit = null,
                error = null,
                indexedVideos = 12,
                offline = false,
                lastUpdated = null,
            ).phase,
        )

        // Kanal yok: ayrı cümle ("Henüz kanal eklenmedi").
        assertEquals(
            FeedPhase.NoChannels,
            feedFrame(
                videos = null,
                channels = emptyList(),
                lastVisit = null,
                error = null,
                indexedVideos = 0,
                offline = false,
                lastUpdated = null,
            ).phase,
        )

        // Veri elde: içerik — ilk kare olmasa bile "yok" denmiyor.
        assertEquals(
            FeedPhase.Content,
            feedFrame(
                videos = listOf(video("a")),
                channels = listOf(channel),
                lastVisit = null,
                error = null,
                indexedVideos = 1,
                offline = false,
                lastUpdated = null,
            ).phase,
        )
    }

    /**
     * **Oynatıcıdan dönünce kaydırma korunur** (denetim `feed-cards.md` #2) — durum düzeyinde.
     *
     * İki parça kanıtlanıyor: (1) yükleme anahtarı aynı olduğu için dönüşte **yeniden
     * çekme yok** (aynı kanal turu demek olurdu), (2) kaydırma çıpası kompozisyonun dışında
     * yaşadığı için `ChildFeed` çıkıp geri gelse de aynı indeksten kuruluyor.
     *
     * UI düzeyinde kanıt (Layout Inspector/piksel) yok: `Screen.Player` açılışında ızgaranın
     * gerçekten aynı öğeyi gösterdiği cihaz turunda gözle doğrulandı, burada değil.
     */
    @Test
    fun `oynatidan donunce kaydirma korunur`() {
        // Durum düzeyinde: çıpa ve yükleme anahtarı [FeedSession]'ın alanları, yani
        // `Screen.Player` açıldığında kompozisyondan çıkmıyorlar (EytbRoot onları
        // `ChildFlow`'un üstünde kuruyor).
        val scroll = FeedScroll()
        val yuklenen = feedLoadKey(listOf(channel), refresh = 0, sweepRevision = 3)

        // İlk yükleme.
        assertTrue(shouldReloadFeed(loaded = null, next = yuklenen), "ilk tur yükler")

        // Kaydırma: 8. öğe, 120 px. Sonra oynatıcı açılıp dönülüyor: yeni `ChildFeed`.
        scroll.onScrolled(firstVisibleItemIndex = 8, firstVisibleItemScrollOffset = 120)

        assertFalse(
            shouldReloadFeed(yuklenen, feedLoadKey(listOf(channel), 0, 3)),
            "dönüşte kanal turu yok: aynı anahtar",
        )
        assertEquals(8, scroll.initialIndex(), "ızgara aynı öğeden kurulur")
        assertEquals(120, scroll.initialOffset())

        // Gerçekten tazelenmesi gereken iki yol anahtarı değiştirir: "Yenile" ve indeks turu.
        assertTrue(shouldReloadFeed(yuklenen, feedLoadKey(listOf(channel), refresh = 1, sweepRevision = 3)))
        assertTrue(shouldReloadFeed(yuklenen, feedLoadKey(listOf(channel), refresh = 0, sweepRevision = 4)))
        assertTrue(
            shouldReloadFeed(yuklenen, feedLoadKey(listOf(channel, ChannelId("UCyeni")), 0, 3)),
            "allowlist değişince liste gerçekten değişebilir",
        )
    }

    /**
     * **Birleştirme tekrarları ayıklar** (denetim `feed-cards.md` #15).
     *
     * Aynı kimlik iki kez gelirse `key = { videoId }` çizen ızgara `IllegalArgumentException`
     * atar ve bütün feed ölür. Tekilleştirme çizimden **önce** (`feedFrame` içinde), ve
     * değişmemiş liste **aynı örnek** olarak dönüyor (`===`, upstream `HomeUiStateNormalization`).
     */
    @Test
    fun `birlestirme tekrarlari ayiklar`() {
        val a = video("a")
        val b = video("b")
        val c = video("c")

        val tekrarli = listOf(a, b, a, c, b)
        val ayik = feedVideos(tekrarli)
        assertEquals(listOf("a", "b", "c"), ayik.map { it.videoId.value })
        assertEquals(3, ayik.size)

        // Zaten tekil liste: kopya üretilmiyor, kimlik korunuyor.
        val tekil = listOf(a, b, c)
        assertSame(tekil, feedVideos(tekil))

        // Çizime giren bölümler de tekilsiz değil: iki bölümün toplamı tekilleştirilmiş.
        val frame = feedFrame(
            videos = tekrarli,
            channels = listOf(channel),
            lastVisit = null,
            error = null,
            indexedVideos = 3,
            offline = false,
            lastUpdated = null,
        )
        val cizilen = frame.sections.newVideos + frame.sections.olderVideos
        assertEquals(cizilen.size, cizilen.map { it.videoId.value }.toSet().size, "anahtar çakışması yok")
    }

    /**
     * **`now` tiki tüm feed'i yeniden çizmiyor** (denetim `feed-cards.md` #15) — yapıyla.
     *
     * Kanıt iki taraflı:
     * 1. Gövdenin girdisi [FeedFrame] **saat taşımıyor**: alanları arasında `Instant` yok
     *    (yapısal kontrol), yani bir saat tiki gövde state'ini değiştiremez.
     * 2. Saat gerçekten bir yerde okuyor: `freshnessSummary` aynı çerçeve için **farklı**
     *    metin üretiyor. Yani daraltma "saati kaldırdık" değil, "saati şeride taşıdık".
     */
    @Test
    fun `now tiki tum feed'i yeniden cizmiyor`() {
        val frame = feedFrame(
            videos = listOf(video("a", uploadedAt = simdi.minusSeconds(3_600))),
            channels = listOf(channel),
            lastVisit = simdi.minusSeconds(86_400),
            error = null,
            indexedVideos = 1,
            offline = false,
            lastUpdated = simdi.minusSeconds(120),
        )

        // 1) Gövde tipi saati taşımıyor.
        assertTrue(
            FeedFrame::class.java.declaredFields.none { it.type == Instant::class.java },
            "gövde girdisi saat içermemeli: tik gövdeyi geçersizleştiremez",
        )

        // 2) Ölçülen yaş yalnızca şerit metninde; aynı çerçeve, iki farklı an.
        val t0 = freshnessSummary(frame.strip, simdi)
        val t1 = freshnessSummary(frame.strip, simdi.plusSeconds(60))
        assertNotEquals(t0, t1, "şerit yaşı tikle tazelenir")
        assertTrue(t0.contains("2 dk önce"), "şerit metni: $t0")
        assertTrue(t1.contains("3 dk önce"), "şerit metni: $t1")
    }
}
