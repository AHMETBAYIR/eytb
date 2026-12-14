package dev.eytb.index.room

import dev.eytb.gate.VideoSummary
import dev.eytb.index.IndexState
import dev.eytb.index.TurkishFold
import dev.eytb.index.backfill.BackfillProgress
import dev.eytb.index.backfill.BackfillState
import dev.eytb.index.backfill.CursorCodec
import dev.eytb.index.backfill.ResumeCursor
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import java.time.Instant

/**
 * Depolama satırları ile saf tipler arasındaki dönüşümler.
 *
 * Hepsi yan etkisiz: `:index-room:test` bunları JVM'de doğruluyor (katlama turu,
 * imleç kodeği, durum adları). Room burada yok — bilinçli: kurallar depolamadan ayrı.
 */

/** `channel` satırı → saf ilerleme tipi. Bilinmeyen durum metni `PENDING` sayılır. */
internal fun ChannelEntity.toProgress(currentVideoCount: Int): BackfillProgress = BackfillProgress(
    channel = ChannelId(channelId),
    target = indexTarget,
    state = BackfillState.fromStored(indexState) ?: BackfillState.PENDING,
    // Depodaki gerçek sayı esastır: sayaç bir gün kayarsa kendini onarır.
    indexedCount = currentVideoCount,
    cursor = CursorCodec.decode(indexCursor)?.let { ResumeCursor(it, indexCursorAt ?: 0L) },
    startedAt = indexStartedAt,
    lastRefreshAt = lastRefreshAt,
    lastSuccessAt = lastSuccessAt,
    failedAttempts = indexAttempts,
    error = indexError,
    lastSeenVideoId = indexLastSeenId,
    newestVideoId = indexNewestId,
    sweptPages = indexSweptPages,
    degraded = indexDegraded,
)

/** Saf ilerleme → `channel` satırı (kimlik ve allowlist alanları korunur). */
internal fun BackfillProgress.applyTo(row: ChannelEntity): ChannelEntity = row.copy(
    indexState = state.stored,
    indexTarget = target,
    indexedCount = indexedCount,
    indexCursor = cursor?.let { CursorCodec.encode(it.cursor) },
    indexCursorAt = cursor?.storedAt,
    indexStartedAt = startedAt,
    indexError = error,
    indexAttempts = failedAttempts,
    lastRefreshAt = lastRefreshAt,
    lastSuccessAt = lastSuccessAt,
    indexLastSeenId = lastSeenVideoId,
    indexNewestId = newestVideoId,
    indexSweptPages = sweptPages,
    indexDegraded = degraded,
)

/**
 * Tarama satırı → arayüz tipi. Bilinmeyen durum metni [BackfillState.PENDING] sayılır:
 * tanınmayan bir değer asla "hazır" görünmemeli.
 */
internal fun ChannelSweepRow.toSweep(running: Boolean): ChannelSweep = ChannelSweep(
    channel = ChannelId(channelId),
    name = name,
    state = BackfillState.fromStored(indexState) ?: BackfillState.PENDING,
    indexedCount = indexedCount,
    target = indexTarget,
    lastSeenVideoId = lastSeenVideoId,
    newestVideoId = newestVideoId,
    sweptPages = sweptPages,
    degraded = degraded,
    lastSweepAt = lastSweepAt,
    error = error,
    running = running,
)

/**
 * Arama sonucu satırı → [VideoSummary].
 *
 * `isShort` üç değerli kalır: `NULL` "bilinmiyor"dur, `false` "shorts değil" değil.
 * `uploaded_at` `NULL` ise özette de `null`: göreli metin (`:gate` `uploadedAtText`)
 * o alanı **hiç** yazmaz.
 */
internal fun SearchRow.toSummary(): VideoSummary = VideoSummary(
    videoId = VideoId(videoId),
    channelId = ChannelId(channelId),
    title = title,
    durationSeconds = durationSeconds ?: UNKNOWN_DURATION,
    thumbnailUrl = thumbnailUrl,
    isShort = isShort,
    uploadedAt = uploadedAt?.let(Instant::ofEpochSecond),
)

/**
 * [VideoSummary] → `video` satırı.
 *
 * **Katlama burada, tek yerde:** indekslenen metin [TurkishFold.fold] çıktısıdır ve
 * sorgu da aynı fonksiyondan geçer. İki taraf ayrışırsa arama sessizce boş döner.
 *
 * **İki sütun katlanıyor:** başlık (`title_folded`) ve kanal adı (`channel_name_folded`).
 * İkincisi çocuğun kanal adıyla arama yapabilmesi için; ad [channelName] olarak dışarıdan
 * geliyor çünkü [VideoSummary] adı taşımıyor (ad `channel` tablosunun alanı, videonun değil).
 *
 * `uploaded_at` **epoch saniye** olarak yazılır; kaynak tarih vermediyse `NULL` kalır
 * (uydurma tarih yok — canlı yayın, ayrıştırılamayan metin). `uploaded_text` /
 * `uploaded_precise` bilinçli olarak yazılmıyor (bkz. [VideoEntity]).
 * `owner_verified` yalnızca oynatıcı yanıtından gelen yazmada `true`.
 */
internal fun VideoSummary.toEntity(
    channel: ChannelId,
    channelName: String,
    verified: Boolean,
    now: Long,
): VideoEntity = VideoEntity(
    videoId = videoId.value,
    // Sayfayı çektiğimiz kanal esas (rapor §3.2): liste öğesinin kendi iddiası değil.
    channelId = channel.value,
    title = title,
    titleFolded = TurkishFold.fold(title),
    channelNameFolded = TurkishFold.fold(channelName),
    durationSeconds = durationSeconds.takeIf { it >= 0 },
    thumbnailUrl = thumbnailUrl,
    uploadedAt = uploadedAt?.epochSecond,
    uploadedText = null,
    uploadedPrecise = false,
    isShort = isShort,
    ownerVerified = verified,
    firstSeenAt = now,
    lastSeenAt = now,
)

/** `VideoSummary.durationSeconds` bilinmeyen süreyi `-1` ile taşıyor. */
internal const val UNKNOWN_DURATION = -1L

/**
 * Depodaki `index_state` metni → arama arayüzünün durumu.
 *
 * `PENDING`, `REMOVED` ve bilinmeyen metin `MISSING`'e düşer: hiçbir durumda
 * "hazır" **değildir**. Kanal allowlist'ten çıkarıldığında videoları silindiği için
 * o kanaldan arama sonucu gelmesi zaten mümkün değil.
 */
internal fun indexStateOf(stored: String?): IndexState =
    when (BackfillState.fromStored(stored)) {
        BackfillState.INDEXING -> IndexState.INDEXING
        BackfillState.READY -> IndexState.READY
        BackfillState.FAILED -> IndexState.FAILED
        BackfillState.PENDING, BackfillState.REMOVED, null -> IndexState.MISSING
    }
