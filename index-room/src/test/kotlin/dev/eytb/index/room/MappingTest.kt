package dev.eytb.index.room

import dev.eytb.gate.UploadsCursor
import dev.eytb.gate.VideoSummary
import dev.eytb.index.IndexState
import dev.eytb.index.backfill.BackfillProgress
import dev.eytb.index.backfill.BackfillRules
import dev.eytb.index.backfill.BackfillState
import dev.eytb.index.backfill.CursorCodec
import dev.eytb.index.backfill.ResumeCursor
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * Depolama satırı ↔ saf tip dönüşümleri.
 *
 * "Silme semantiği" de burada: kanal çıkarıldığında durum `removed` olur ve arama
 * arayüzüne `MISSING` diye görünür — `READY` asla. Gerçek satır silme Room'da,
 * cihaz testinde (`LocalFtsIndexDeviceTest`) doğrulanıyor.
 */
class MappingTest {

    private val channel = ChannelId("UC" + "b".repeat(22))

    private fun channelRow(
        state: BackfillState = BackfillState.PENDING,
        cursor: String? = null,
        cursorAt: Long? = null,
        target: Int = 500,
        indexed: Int = 0,
        removedAt: Long? = null,
    ) = ChannelEntity(
        channelId = channel.value,
        name = "Kanal",
        avatarUrl = null,
        handle = null,
        addedAt = 100,
        removedAt = removedAt,
        indexState = state.stored,
        indexTarget = target,
        indexedCount = indexed,
        indexCursor = cursor,
        indexCursorAt = cursorAt,
        indexStartedAt = 120,
        indexError = null,
        indexAttempts = 0,
        lastRefreshAt = null,
        lastSuccessAt = null,
    )

    @Test
    fun `ilerleme satirdan gidip gelirken kaybolmuyor`() {
        val cursor = UploadsCursor(
            url = "https://www.youtube.com/channel/UC/videos",
            ids = listOf("abc", "def"),
            token = byteArrayOf(0, 1, 2, 3, -1),
        )
        val progress = BackfillProgress(
            channel = channel,
            target = BackfillRules.MAX_DEPTH,
            state = BackfillState.INDEXING,
            indexedCount = 37,
            cursor = ResumeCursor(cursor, storedAt = 5_000),
            startedAt = 4_000,
            lastRefreshAt = 3_000,
            lastSuccessAt = 2_000,
            failedAttempts = 1,
            error = "429",
            lastSeenVideoId = "deep-11",
            newestVideoId = "fresh-99",
            sweptPages = 7,
            degraded = true,
        )

        val row = progress.applyTo(channelRow())
        val back = row.toProgress(currentVideoCount = progress.indexedCount)

        assertAll(
            { assertEquals(progress.state, back.state) },
            { assertEquals(progress.target, back.target) },
            { assertEquals(progress.indexedCount, back.indexedCount) },
            { assertEquals(progress.cursor?.storedAt, back.cursor?.storedAt) },
            { assertEquals(cursor.url, back.cursor?.cursor?.url) },
            { assertEquals(cursor.ids, back.cursor?.cursor?.ids) },
            { assertTrue(cursor.token.contentEquals(back.cursor?.cursor?.token ?: ByteArray(0))) },
            { assertEquals(progress.failedAttempts, back.failedAttempts) },
            { assertEquals(progress.error, back.error) },
            // Ticket 29: konumsal duvar, yeni kimlik, sayfa sayacı ve bozukluk bayrağı da
            // satırdan gidip geliyor — biri düşerse süreç ölümünde tarama baştan başlar.
            { assertEquals("deep-11", back.lastSeenVideoId) },
            { assertEquals("fresh-99", back.newestVideoId) },
            { assertEquals(7, back.sweptPages) },
            { assertTrue(back.degraded) },
        )
    }

    @Test
    fun `depodaki gercek satir sayisi sayaci onarir`() {
        // 500 sayılmış ama depoda 12 satır var: depo esas.
        val back = channelRow(state = BackfillState.INDEXING, indexed = 500).toProgress(currentVideoCount = 12)
        assertEquals(12, back.indexedCount)
    }

    @Test
    fun `bilinmeyen durum metni hazir sayilmaz`() {
        assertAll(
            { assertEquals(BackfillState.PENDING, channelRow(state = BackfillState.PENDING).toProgress(0).state) },
            { assertNull(BackfillState.fromStored("???")) },
            { assertNull(BackfillState.fromStored(null)) },
            { assertEquals(IndexState.MISSING, indexStateOf("???")) },
        )
    }

    @Test
    fun `kanal cikarilinca arama durumu hazir degil`() {
        assertAll(
            { assertEquals(IndexState.MISSING, indexStateOf(BackfillState.REMOVED.stored)) },
            { assertEquals(IndexState.MISSING, indexStateOf(BackfillState.PENDING.stored)) },
            { assertEquals(IndexState.MISSING, indexStateOf(null)) },
            { assertEquals(IndexState.MISSING, indexStateOf("bozuk")) },
            { assertEquals(IndexState.INDEXING, indexStateOf(BackfillState.INDEXING.stored)) },
            { assertEquals(IndexState.READY, indexStateOf(BackfillState.READY.stored)) },
            { assertEquals(IndexState.FAILED, indexStateOf(BackfillState.FAILED.stored)) },
        )
    }

    @Test
    fun `is_short uc degerli kalir ve bilinmeyen sure null olur`() {
        val unknown = summary(durationSeconds = -1, isShort = null)
        val entity = unknown.toEntity(channel, channelName = "Test Kanalı", verified = false, now = 10)

        assertAll(
            { assertNull(entity.isShort, "bilinmiyor, 'shorts değil' değil") },
            { assertNull(entity.durationSeconds, "canlı yayın/bilinmiyor") },
            { assertNull(entity.uploadedAt, "kaynak tarih vermiyor — uydurulmuyor") },
            { assertFalse(entity.ownerVerified) },
        )
    }

    @Test
    fun `shorts true ise true kalir`() {
        val entity = summary(durationSeconds = 30, isShort = true).toEntity(channel, channelName = "Test Kanalı", verified = false, now = 10)
        assertEquals(true, entity.isShort)
    }

    @Test
    fun `teyitli yazma bayragi tasir`() {
        val entity = summary().toEntity(channel, channelName = "Test Kanalı", verified = true, now = 10)
        assertTrue(entity.ownerVerified)
    }

    @Test
    fun `arama satiri ozete cevrilir`() {
        val row = SearchRow(
            videoId = "dQw4w9WgXcQ",
            channelId = channel.value,
            title = "Kılıç Ustası",
            durationSeconds = null,
            thumbnailUrl = "https://i.ytimg.com/vi/x/default.jpg",
            isShort = null,
        )
        val summary = row.toSummary()

        assertAll(
            { assertEquals(VideoId("dQw4w9WgXcQ"), summary.videoId) },
            { assertEquals("Kılıç Ustası", summary.title) },
            { assertEquals(-1, summary.durationSeconds) },
            { assertNull(summary.isShort) },
            { assertEquals("https://i.ytimg.com/vi/x/default.jpg", summary.thumbnailUrl) },
            { assertNull(summary.uploadedAt, "tarihsiz satır tarihsiz kalır") },
        )
    }

    @Test
    fun `yayin tarihi epoch saniye olarak yazilir ve geri okunur`() {
        val an = Instant.parse("2026-12-11T09:30:41Z")

        val entity = summary(uploadedAt = an).toEntity(channel, channelName = "Test Kanalı", verified = false, now = 10)

        assertAll(
            // Saniye çözünürlüğü korunur: aynı günün videoları sıralanabilsin.
            { assertEquals(an.epochSecond, entity.uploadedAt) },
            { assertEquals(an, entity.asSearchRow().toSummary().uploadedAt) },
            // `uploaded_text` / `uploaded_precise` bilinçli olarak yazılmıyor.
            { assertNull(entity.uploadedText) },
            { assertFalse(entity.uploadedPrecise) },
        )
    }

    @Test
    fun `tarihsiz ozet eski satir gibi null yazar`() {
        // Kanal akışı tarih vermezse satır bugünküyle aynı kalır: eski satırlar geçerli,
        // sıralamada sonda (SQLite `DESC`'te NULL'lar sonda).
        val entity = summary().toEntity(channel, channelName = "Test Kanalı", verified = false, now = 10)

        assertAll(
            { assertNull(entity.uploadedAt) },
            // `uploaded_at` NULL olan satır aramada tarihsiz özet verir → künye tarihsiz.
            { assertNull(entity.asSearchRow().toSummary().uploadedAt) },
        )
    }

    @Test
    fun `imlec kodegi turu ve bozuk girdi`() {
        val cursor = UploadsCursor(
            url = "https://www.youtube.com/channel/UC/videos?continuation=4qmFsgI",
            ids = listOf("id1", "id2", "id3"),
            token = ByteArray(64) { (it * 7).toByte() },
        )

        val back = CursorCodec.decode(CursorCodec.encode(cursor))

        assertAll(
            { assertEquals(cursor.url, back?.url) },
            { assertEquals(cursor.ids, back?.ids) },
            { assertTrue(cursor.token.contentEquals(back?.token ?: ByteArray(0))) },
            // Bozuk/eski biçim istisna fırlatmaz, `null` döner → ilk sayfadan yürünür.
            { assertNull(CursorCodec.decode(null)) },
            { assertNull(CursorCodec.decode("")) },
            { assertNull(CursorCodec.decode("2:abc:def:ghi")) },
            { assertNull(CursorCodec.decode("bozuk")) },
            { assertNull(CursorCodec.decode("1:!!!:def:ghi")) },
        )
    }

    @Test
    fun `indeks durumu uc hali ayirir`() {
        // Rapor §5.3 tablosu.
        assertAll(
            { assertEquals(SearchReadiness.PREPARING, IndexStatus(0, 2, 2, 1).readiness) },
            { assertEquals(SearchReadiness.NO_CHANNELS, IndexStatus(0, 0, 0, 0).readiness) },
            { assertEquals(SearchReadiness.READY, IndexStatus(412, 2, 0, 0).readiness) },
            { assertEquals(SearchReadiness.READY, IndexStatus(1, 0, 0, 0).readiness) },
        )
    }

    /** Satırın arama sorgusundan döneceği hâli: `video` → `SearchRow` izdüşümü. */
    private fun VideoEntity.asSearchRow() = SearchRow(
        videoId = videoId,
        channelId = channelId,
        title = title,
        durationSeconds = durationSeconds,
        thumbnailUrl = thumbnailUrl,
        isShort = isShort,
        uploadedAt = uploadedAt,
    )

    private fun summary(
        durationSeconds: Long = 300,
        isShort: Boolean? = null,
        uploadedAt: Instant? = null,
    ) = VideoSummary(
        videoId = VideoId("dQw4w9WgXcQ"),
        channelId = channel,
        title = "Kılıç Ustası",
        durationSeconds = durationSeconds,
        thumbnailUrl = null,
        isShort = isShort,
        uploadedAt = uploadedAt,
    )
}
