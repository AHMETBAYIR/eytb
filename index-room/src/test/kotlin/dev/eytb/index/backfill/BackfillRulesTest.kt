package dev.eytb.index.backfill

import dev.eytb.gate.UploadsCursor
import dev.eytb.policy.ChannelId
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Doldurma/tazeleme kuralları — rapor §4.2, §4.4, §5.1.
 *
 * Kural listesi: varsayılan 500 / tavan 2 000, kanal başına 12 saat tazeleme,
 * **ilk bilinen `videoId`'de dur**, imleçten sürdür, idempotent yaz, ve
 * "hazır yalnız hedefe ulaşınca veya liste tükenince".
 */
class BackfillRulesTest {

    private val channel = ChannelId("UC" + "c".repeat(22))
    private val now = 1_000_000L

    private fun cursor(at: Long = now, token: Byte = 1) = UploadsCursor(
        url = "https://www.youtube.com/channel/${channel.value}/videos",
        ids = listOf("page-ids"),
        token = byteArrayOf(token),
    )

    private fun progress(
        state: BackfillState = BackfillState.PENDING,
        target: Int = BackfillRules.DEFAULT_DEPTH,
        indexed: Int = 0,
        resume: ResumeCursor? = null,
        lastRefreshAt: Long? = null,
        failedAttempts: Int = 0,
    ) = BackfillProgress(
        channel = channel,
        target = target,
        state = state,
        indexedCount = indexed,
        cursor = resume,
        startedAt = null,
        lastRefreshAt = lastRefreshAt,
        lastSuccessAt = null,
        failedAttempts = failedAttempts,
        error = null,
    )

    private fun batch(vararg ids: String, next: UploadsCursor? = cursor(token = 2)) =
        UploadsBatch(videoIds = ids.toList(), next = next)

    // --- derinlik ---------------------------------------------------------

    @Test
    fun `derinlik varsayilan tavan kadardir 2000`() {
        // 2026-12-14'e dek varsayılan 500'dü; ürün sahibi eski videoların aranamadığını
        // cihazda görünce tavana çekildi (BackfillRules.DEFAULT_DEPTH KDoc'u). Açıkça
        // istenen daha küçük derinlik yine sayılır: yükseltme yolu buna dayanır.
        assertAll(
            { assertEquals(2_000, BackfillRules.depth()) },
            { assertEquals(BackfillRules.MAX_DEPTH, BackfillRules.depth()) },
            { assertEquals(500, BackfillRules.depth(500)) },
            { assertEquals(2_000, BackfillRules.depth(99_999)) },
            { assertEquals(1, BackfillRules.depth(0)) },
            { assertEquals(1, BackfillRules.depth(-5)) },
        )
    }

    // --- başlama kararı ---------------------------------------------------

    @Test
    fun `ilk doldurma ilk sayfadan baslar`() {
        val start = BackfillRules.start(progress(), now)
        assertInstanceOf(Start.Walk::class.java, start)
        start as Start.Walk

        assertAll(
            { assertNull(start.from) },
            { assertEquals(BackfillMode.FILL, start.mode) },
        )
    }

    @Test
    fun `taze imlecten devam edilir`() {
        val resume = ResumeCursor(cursor(at = now - 60), storedAt = now - 60)
        val start = BackfillRules.start(
            progress(state = BackfillState.INDEXING, indexed = 90, resume = resume),
            now,
        ) as Start.Walk

        assertEquals(BackfillMode.FILL, start.mode)
        // Aynı imleç nesnesi geri geliyor: 6 saatlik pencere içinde güvenilir.
        assertSame(resume.cursor, start.from)
    }

    @Test
    fun `alti saatten eski imlec kullanilmaz - bastan yurunur`() {
        val stale = ResumeCursor(cursor(), storedAt = now - BackfillRules.CURSOR_MAX_AGE_SECONDS - 1)
        val start = BackfillRules.start(progress(state = BackfillState.INDEXING, resume = stale), now) as Start.Walk

        // Token'lar süresi dolar; imleci kullanmak yerine idempotent yürüyüş.
        assertNull(start.from)
    }

    @Test
    fun `hazir kanal on iki saat icinde tazelenmez`() {
        val fresh = progress(state = BackfillState.READY, indexed = 500, lastRefreshAt = now - 3600)
        val start = BackfillRules.start(fresh, now)

        assertInstanceOf(Start.Fresh::class.java, start)
    }

    @Test
    fun `on iki saat dolunca tazeleme ilk sayfadan baslar`() {
        val old = progress(
            state = BackfillState.READY,
            indexed = 500,
            lastRefreshAt = now - BackfillRules.REFRESH_INTERVAL_SECONDS,
        )
        val start = BackfillRules.start(old, now) as Start.Walk

        assertAll(
            { assertEquals(BackfillMode.REFRESH, start.mode) },
            { assertNull(start.from) },
        )
    }

    @Test
    fun `cikarilmis kanal icin hicbir sey yapilmaz`() {
        val removed = progress(state = BackfillState.REMOVED, indexed = 0)
        assertInstanceOf(Start.NotInAllowlist::class.java, BackfillRules.start(removed, now))
    }

    // --- sayfa uygulama: doldurma -----------------------------------------

    @Test
    fun `doldurmada bilinen video durdurmaz atlanir`() {
        // Yarıda kalmış doldurma baştan yürüyor: ilk sayfanın hepsi bilinen.
        val p = progress(state = BackfillState.INDEXING, indexed = 200, target = 500)
        val outcome = BackfillRules.applyPage(
            progress = p,
            mode = BackfillMode.FILL,
            batch = batch("a", "b", "c"),
            known = setOf("a", "b", "c"),
            now = now,
            pagesThisRun = 0,
        )

        assertAll(
            { assertTrue(outcome.accept.isEmpty()) },
            { assertEquals(StopReason.CONTINUE, outcome.stop) },
            // KRİTİK: hemen "hazır" damgası vurulmaz — hedefe ulaşmadı, liste de bitmedi.
            { assertEquals(BackfillState.INDEXING, outcome.progress.state) },
            { assertEquals(200, outcome.progress.indexedCount) },
        )
    }

    @Test
    fun `hedefe ulasinca hazir`() {
        val p = progress(state = BackfillState.INDEXING, indexed = 498, target = 500)
        val outcome = BackfillRules.applyPage(
            progress = p,
            mode = BackfillMode.FILL,
            batch = batch("a", "b", "c", "d"),
            known = emptySet(),
            now = now,
            pagesThisRun = 1,
        )

        assertAll(
            { assertEquals(listOf("a", "b"), outcome.accept) },
            { assertEquals(StopReason.TARGET_REACHED, outcome.stop) },
            { assertEquals(BackfillState.READY, outcome.progress.state) },
            { assertEquals(500, outcome.progress.indexedCount) },
            { assertNull(outcome.progress.cursor, "hazır kanalın imleci olmaz") },
            { assertEquals(now, outcome.progress.lastSuccessAt) },
        )
    }

    @Test
    fun `liste bitince hazir`() {
        val p = progress(state = BackfillState.INDEXING, indexed = 20, target = 500)
        val outcome = BackfillRules.applyPage(
            progress = p,
            mode = BackfillMode.FILL,
            batch = batch("a", "b", next = null),
            known = emptySet(),
            now = now,
            pagesThisRun = 0,
        )

        assertAll(
            { assertEquals(StopReason.LIST_EXHAUSTED, outcome.stop) },
            { assertEquals(BackfillState.READY, outcome.progress.state) },
            { assertEquals(22, outcome.progress.indexedCount) },
        )
    }

    @Test
    fun `hedefe ulasmadan liste bitmezse indexing kalir ve imlec saklanir`() {
        val p = progress(state = BackfillState.INDEXING, indexed = 10, target = 500)
        val outcome = BackfillRules.applyPage(
            progress = p,
            mode = BackfillMode.FILL,
            batch = batch("a", "b"),
            known = emptySet(),
            now = now,
            pagesThisRun = 0,
        )

        assertAll(
            { assertEquals(StopReason.CONTINUE, outcome.stop) },
            { assertEquals(BackfillState.INDEXING, outcome.progress.state) },
            { assertEquals(12, outcome.progress.indexedCount) },
            { assertEquals(now, outcome.progress.cursor?.storedAt) },
            { assertEquals(2, outcome.progress.cursor?.cursor?.token?.get(0)) },
        )
    }

    @Test
    fun `ayni sayfa iki kez islenirse satir sayisi degismez`() {
        val first = BackfillRules.applyPage(
            progress = progress(state = BackfillState.INDEXING, target = 500),
            mode = BackfillMode.FILL,
            batch = batch("a", "b", "a"), // sayfa içi tekrar
            known = emptySet(),
            now = now,
            pagesThisRun = 0,
        )
        val second = BackfillRules.applyPage(
            progress = first.progress,
            mode = BackfillMode.FILL,
            batch = batch("a", "b", "a"),
            known = setOf("a", "b"), // artık depoda
            now = now,
            pagesThisRun = 1,
        )

        assertAll(
            { assertEquals(listOf("a", "b"), first.accept) },
            { assertEquals(2, first.progress.indexedCount) },
            { assertTrue(second.accept.isEmpty()) },
            { assertEquals(2, second.progress.indexedCount) },
        )
    }

    // --- sayfa uygulama: tazeleme -----------------------------------------

    @Test
    fun `tazelemede ilk bilinen videoda durulur`() {
        val p = progress(state = BackfillState.READY, indexed = 500, lastRefreshAt = now - 100_000)
        val outcome = BackfillRules.applyPage(
            progress = p,
            mode = BackfillMode.REFRESH,
            batch = batch("yeni1", "yeni2", "bilinen", "daha-eski"),
            known = setOf("bilinen", "daha-eski"),
            now = now,
            pagesThisRun = 0,
        )

        assertAll(
            { assertEquals(listOf("yeni1", "yeni2"), outcome.accept) },
            { assertEquals(StopReason.KNOWN_VIDEO, outcome.stop) },
            { assertEquals(BackfillState.READY, outcome.progress.state) },
            { assertEquals(502, outcome.progress.indexedCount) },
            { assertNull(outcome.progress.cursor, "tazeleme zinciri sürdürülmez") },
            { assertEquals(now, outcome.progress.lastRefreshAt) },
        )
    }

    @Test
    fun `tazelemede hic yeni video yoksa da hazir kalir`() {
        val p = progress(state = BackfillState.READY, indexed = 500)
        val outcome = BackfillRules.applyPage(
            progress = p,
            mode = BackfillMode.REFRESH,
            batch = batch("bilinen"),
            known = setOf("bilinen"),
            now = now,
            pagesThisRun = 0,
        )

        assertAll(
            { assertTrue(outcome.accept.isEmpty()) },
            { assertEquals(StopReason.KNOWN_VIDEO, outcome.stop) },
            { assertEquals(BackfillState.READY, outcome.progress.state) },
            { assertEquals(500, outcome.progress.indexedCount) },
        )
    }

    @Test
    fun `tazeleme sayfa butcesini asmaz`() {
        val p = progress(state = BackfillState.READY, indexed = 500)
        val outcome = BackfillRules.applyPage(
            progress = p,
            mode = BackfillMode.REFRESH,
            batch = batch("y1", "y2", "y3"), // hiçbiri bilinmiyor
            known = emptySet(),
            now = now,
            pagesThisRun = BackfillRules.REFRESH_MAX_PAGES - 1,
        )

        assertAll(
            { assertEquals(StopReason.REFRESH_PAGE_LIMIT, outcome.stop) },
            { assertEquals(BackfillState.READY, outcome.progress.state) },
            { assertNull(outcome.progress.cursor) },
        )
    }

    @Test
    fun `tazeleme hazir olmayan kanal icin cagrilamaz`() {
        assertThrows(IllegalArgumentException::class.java) {
            BackfillRules.applyPage(
                progress = progress(state = BackfillState.INDEXING, indexed = 10),
                mode = BackfillMode.REFRESH,
                batch = batch("a"),
                known = emptySet(),
                now = now,
                pagesThisRun = 0,
            )
        }
    }

    // --- hata -------------------------------------------------------------

    @Test
    fun `uc basarisiz denemeden sonra error`() {
        var p = progress(state = BackfillState.INDEXING, indexed = 100)

        p = BackfillRules.failure(p, "429", now)
        assertEquals(BackfillState.INDEXING, p.state)
        p = BackfillRules.failure(p, "429", now)
        assertEquals(BackfillState.INDEXING, p.state)
        p = BackfillRules.failure(p, "429", now)

        val final = p
        assertAll(
            { assertEquals(BackfillState.FAILED, final.state) },
            { assertEquals(3, final.failedAttempts) },
            { assertEquals("429", final.error) },
            { assertNull(final.cursor, "kalıcı hatada imleç atılır: sonraki deneme baştan yürür") },
        )
    }

    @Test
    fun `hazir kanal tazeleme hatasiyla bozulmaz`() {
        val p = BackfillRules.failure(progress(state = BackfillState.READY, indexed = 500), "ağ yok", now)
        assertAll(
            { assertEquals(BackfillState.READY, p.state) },
            { assertEquals("ağ yok", p.error) },
        )
    }

    @Test
    fun `cikarilmis kanal hatayla geri gelmez`() {
        val p = BackfillRules.failure(progress(state = BackfillState.REMOVED), "ağ yok", now)
        assertEquals(BackfillState.REMOVED, p.state)
    }

    @Test
    fun `saat geri alinirsa taze sayilir - istek atilmaz`() {
        assertTrue(BackfillRules.isFresh(lastRefreshAt = now + 10_000, now = now))
        assertFalse(BackfillRules.isFresh(lastRefreshAt = null, now = now))
    }

    // --- tazelik penceresi ve bozuk sayfa (ticket 29) ---------------------

    @Test
    fun `pencere duvari ilerletmez`() {
        val before = progress(indexed = 90).copy(lastSeenVideoId = "derin-9")
        val outcome = BackfillRules.applyWindow(
            progress = before,
            batch = batch("yeni-1", "yeni-2", next = cursor(token = 2)),
            known = emptySet(),
            now = now,
        )

        assertAll(
            { assertEquals(listOf("yeni-1", "yeni-2"), outcome.accept) },
            { assertEquals("derin-9", outcome.progress.lastSeenVideoId) },
            { assertEquals("yeni-1", outcome.progress.newestVideoId) },
            { assertEquals(BackfillState.INDEXING, outcome.progress.state) },
            { assertEquals(StopReason.CONTINUE, outcome.stop) },
            { assertEquals(92, outcome.progress.indexedCount) },
        )
    }

    @Test
    fun `pencere liste bittiyse hazir yazar`() {
        val outcome = BackfillRules.applyWindow(
            progress = progress(),
            batch = batch("tek", next = null),
            known = emptySet(),
            now = now,
        )

        assertAll(
            { assertEquals(BackfillState.READY, outcome.progress.state) },
            { assertEquals(StopReason.LIST_EXHAUSTED, outcome.stop) },
            { assertNull(outcome.progress.cursor) },
        )
    }

    @Test
    fun `bozuk pencere hazir yazmaz ve imleci atmaz`() {
        val outcome = BackfillRules.applyWindow(
            progress = progress(indexed = 30),
            batch = UploadsBatch(listOf("a", "b"), next = null, degraded = true),
            known = emptySet(),
            now = now,
        )

        assertAll(
            { assertEquals(StopReason.DEGRADED, outcome.stop) },
            { assertEquals(BackfillState.INDEXING, outcome.progress.state) },
            { assertTrue(outcome.progress.degraded) },
            { assertNull(outcome.progress.cursor) },
            // Duvar bozuk sayfanın ötesine ilerlemez.
            { assertNull(outcome.progress.lastSeenVideoId) },
        )
    }

    @Test
    fun `hazir kanal pencerede hazir kalir`() {
        val outcome = BackfillRules.applyWindow(
            progress = progress(state = BackfillState.READY, indexed = 500),
            batch = batch("yeni", next = cursor(token = 2)),
            known = emptySet(),
            now = now,
        )

        assertAll(
            { assertEquals(BackfillState.READY, outcome.progress.state) },
            { assertEquals(StopReason.CONTINUE, outcome.stop) },
        )
    }

    @Test
    fun `doldurmada bozuk sayfa kismi kalir ve imleci atar`() {
        val p = progress(state = BackfillState.INDEXING, indexed = 20)
            .copy(cursor = ResumeCursor(cursor(token = 3), storedAt = now), lastSeenVideoId = "a-9")

        val outcome = BackfillRules.applyPage(
            progress = p,
            mode = BackfillMode.FILL,
            batch = UploadsBatch(listOf("b-0", "b-1"), next = cursor(token = 4), degraded = true),
            known = emptySet(),
            now = now,
            pagesThisRun = 1,
        )

        assertAll(
            { assertEquals(StopReason.DEGRADED, outcome.stop) },
            { assertEquals(BackfillState.INDEXING, outcome.progress.state) },
            { assertNull(outcome.progress.cursor) },
            { assertEquals("a-9", outcome.progress.lastSeenVideoId, "duvar bozuk sayfanın ötesine gitmez") },
            { assertEquals(22, outcome.progress.indexedCount) },
            { assertTrue(outcome.progress.degraded) },
        )
    }

    @Test
    fun `sinir uygulandiginda bounded dogru`() {
        // Hedef **açıkça** verilmiş: `bounded` plan sınırına bağlı, varsayılan derinliğe değil.
        assertAll(
            { assertFalse(progress(state = BackfillState.READY, target = 500, indexed = 499).bounded) },
            { assertTrue(progress(state = BackfillState.READY, target = 500, indexed = 500).bounded) },
            { assertFalse(progress(state = BackfillState.INDEXING, target = 500, indexed = 900).bounded) },
            // Ürün sahibinin vakası: varsayılan derinlikte 500 videoya ulaşmış "hazır" kanal
            // artık sınırda DEĞİL — yeni hedefe kadar doldurulması gerekir.
            { assertFalse(progress(state = BackfillState.READY, indexed = 500).bounded) },
        )
    }
}
