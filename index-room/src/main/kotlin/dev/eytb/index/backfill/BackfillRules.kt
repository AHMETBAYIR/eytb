package dev.eytb.index.backfill

import dev.eytb.gate.UploadsCursor

/** Bir sayfanın saf girdisi: `videoId`'ler (yeniden eskiye) + sonraki imleç (`null` = liste bitti). */
data class UploadsBatch(
    val videoIds: List<String>,
    val next: UploadsCursor?,
    /**
     * Sayfa **kısmen** ayrıştırıldı ([dev.eytb.gate.UploadsPage.degraded]): öğeler geldi ama
     * kaynak hata da bildirdi. Böyle bir sayfa **tamamlık kanıtı olamaz** (ticket 29).
     */
    val degraded: Boolean = false,
)

/** Bir sayfa işlendikten sonra neden duruldu? */
enum class StopReason {
    /** Durma yok: sonraki sayfaya geç. */
    CONTINUE,

    /** Hedef derinliğe ulaşıldı → **hazır**. */
    TARGET_REACHED,

    /** Kaynak liste tükendi (kanalda daha eski video yok) → **hazır**. */
    LIST_EXHAUSTED,

    /** Tazelemede indekste zaten olan ilk videoya gelindi → **hazır** (zaten hazırdı). */
    KNOWN_VIDEO,

    /** Tazeleme sayfa bütçesi bitti: hazır kalır, sonraki tazelemede devam (sınırsız yürüyüş yok). */
    REFRESH_PAGE_LIMIT,

    /**
     * Sayfa **bozuk** geldi: kısmi sonuç yazıldı ama tarama tamam **sayılmaz**.
     *
     * Durdurur, çünkü devam token'ı bozuk yanıttan sonra güvenilmez: bir sonraki geçiş
     * en yeni pencereden yeniden yürür ve bilinen satırları atlar (idempotent).
     */
    DEGRADED,
}

/** Doldurma/teazeleme başlangıç kararı. */
sealed interface Start {
    /** `from = null` → ilk sayfadan; aksi hâlde kayıtlı imleçten sürdür. */
    data class Walk(val from: UploadsCursor?, val mode: BackfillMode) : Start

    /** Kanal 12 saat içinde tazelendi: bu açılışta istek **atılmaz**. */
    data object Fresh : Start

    /** Kanal allowlist'ten çıkarılmış: indekslenecek bir şey yok. */
    data object NotInAllowlist : Start
}

/** [BackfillRules.applyPage] sonucu. */
data class PageOutcome(
    /** Yazılacak yeni `videoId`'ler — sırayla, sayfa içi tekrarlar ayıklanmış. */
    val accept: List<String>,
    val stop: StopReason,
    val progress: BackfillProgress,
)

/**
 * Doldurma/tazeleme **kuralları** — saf, yan etkisiz, Room'suz.
 *
 * Kurallar `docs/research/ticket-06-local-index.md` §4.2, §4.4 ve §5.1'den geliyor:
 *
 * 1. **Derinlik**: varsayılan 500 video, sert tavan 2 000. 500 ≈ 17 istek (ilk sayfa
 *    kanal ekleme yanıtına biniyor), 2 000 ≈ 67.
 * 2. **Tazeleme**: kanal başına 12 saatte bir; tazeleme **ilk bilinen `videoId`'de durur**
 *    (akış yeniden eskiye geldiği için bilinen satır = bilinen sınır), böylece tipik bir
 *    gün kanal başına 1 istek.
 * 3. **Hazır kuralı**: `ready` **yalnızca** hedefe ulaşınca veya liste tükenince yazılır
 *    ([StopReason.TARGET_REACHED], [StopReason.LIST_EXHAUSTED]). İstisnada asla.
 *    `KNOWN_VIDEO` yalnızca zaten hazır bir kanalın tazelemesinde görülür.
 * 4. **Sürdürme**: imleç 6 saatten eskiyse kullanılmaz, ilk sayfadan yürünür; bilinen
 *    satırlar `INSERT OR IGNORE` ile atlanır, yani yeniden yürüme idempotent.
 * 5. **Idempotens**: aynı sayfa iki kez işlense satır sayısı değişmez; `accept` sayfa
 *    içi tekrarları da ayıklar.
 * 6. **Pencere** ([applyWindow]): her geçişte en yeni **bir sayfa** (~30 video) `cursor = null`
 *    ile yeniden okunur — Pinchflat'ın `limit(50) offset(20)` fikrinin bizdeki karşılığı
 *    (`docs/research/indexing-pinchflat.md` §8). Yeni yükleme en üste düştüğü için, yarıda
 *    kesilmiş bir taramanın imleciyle devam etmek onu kaçırırdı.
 * 7. **Bozuk sayfa tamam değildir**: `degraded` sayfa `ready` yazmaz, duvarı ilerletmez,
 *    imleci atar (ticket 29).
 */
object BackfillRules {

    /**
     * Varsayılan derinlik — **tavan kadar** (2 000 ≈ 67 istek).
     *
     * 2026-12-14'e dek 500'dü (≈17 istek; `docs/research/ticket-06-local-index.md` ilk ekleme
     * süresi ve günlük istek bütçesi gerekçesiyle önermişti). Ürün sahibi cihazda şunu gördü:
     * 500'den fazla videolu iki kanal tam 500'de duruyor, eski videolar **aranamıyor** — ve
     * bunu değiştirecek bir ebeveyn ayarı yoktu (kısıt görünmezdi). Dolum **ilerleyici**
     * (satırlar sayfa sayfa yazılır): derinlik ilk kullanılabilirliği geciktirmez, yalnız
     * "hazır" durumunu geciktirir. Not: notadaki "300 istek/gün" bütçesi kodda hiç yok;
     * istek maliyetini sınırlayan tek şey bu tavan.
     *
     * Mevcut kanallar: [dev.eytb.index.room.RoomVideoSearchIndex.track] hazır kanalın
     * hedefi yükseltilince durumu `pending`'e çekip doldurmayı kaldığı sayıdan sürdürür.
     */
    const val DEFAULT_DEPTH = 2000

    /** Sert tavan: 2 000 ≈ 67 istek. Üstü için arayüz yok (v1). */
    const val MAX_DEPTH = 2000

    /** Kanal başına tazeleme aralığı. */
    const val REFRESH_INTERVAL_SECONDS = 12 * 60 * 60L

    /** Bu yaştan eski imleç güvenilmez (continuation token'ları süresi dolar). */
    const val CURSOR_MAX_AGE_SECONDS = 6 * 60 * 60L

    /** Üst üste bu kadar başarısız denemeden sonra kanal `error` durumuna düşer. */
    const val MAX_FAILED_ATTEMPTS = 3

    /** Bir tazeleme yürüyüşü en fazla bu kadar sayfa okur — sonsuz döngü yok. */
    const val REFRESH_MAX_PAGES = 5

    /** İstenen derinliği geçerli aralığa sıkıştırır. */
    fun depth(requested: Int = DEFAULT_DEPTH): Int = requested.coerceIn(1, MAX_DEPTH)

    /**
     * Kanal 12 saat içinde tazelendi mi?
     *
     * Saat geri alınmışsa "taze" sayıyoruz: yeniden tazelemenin faydası yok, istek
     * maliyeti var. (Güvenilir saat ayrı bir konu, bkz. `:app` TrustedClock.)
     */
    fun isFresh(lastRefreshAt: Long?, now: Long): Boolean {
        if (lastRefreshAt == null) return false
        val age = now - lastRefreshAt
        return age < 0 || age < REFRESH_INTERVAL_SECONDS
    }

    /** Kayıtlı imleç hâlâ kullanılabilir mi? */
    fun usableCursor(cursor: ResumeCursor?, now: Long): UploadsCursor? {
        if (cursor == null) return null
        val age = now - cursor.storedAt
        if (age < 0 || age > CURSOR_MAX_AGE_SECONDS) return null
        return cursor.cursor
    }

    /** Bu açılışta kanal için ne yapılmalı? */
    fun start(progress: BackfillProgress, now: Long): Start = when {
        progress.state == BackfillState.REMOVED -> Start.NotInAllowlist
        progress.state == BackfillState.READY && isFresh(progress.lastRefreshAt, now) -> Start.Fresh
        progress.state == BackfillState.READY -> Start.Walk(from = null, mode = BackfillMode.REFRESH)
        // Yarıda kalmış doldurma: imleç tazeyse oradan, değilse baştan (idempotent).
        else -> Start.Walk(from = usableCursor(progress.cursor, now), mode = BackfillMode.FILL)
    }

    /**
     * **Tazelik penceresi** — her geçişin ilk adımı.
     *
     * İlk sayfa (yeniden eskiye, ~30 video) her zaman `cursor = null` ile istenir: yeni
     * yüklemeler en üste düştüğü için, yarıda kesilmiş bir taramanın imleciyle devam etmek
     * onları kaçırırdı. Pencere **duvarı ilerletmez**; duvar derinleşmeyi [applyPage]'te,
     * yani aşağı doğru yürüyüşte kazanır.
     *
     * Tamlık kuralı burada da aynı: `ready` **yalnız** "liste bitti (`next == null`, bozuk
     * değil)" ise veya kanal zaten hazırsa. Bozuk sayfa `ready` **yazmaz**, durumu
     * `indexing`e indirir ve akışı durdurur (ticket 29: `degraded` sayfa tamam sayılmaz).
     */
    fun applyWindow(
        progress: BackfillProgress,
        batch: UploadsBatch,
        known: Set<String>,
        now: Long,
    ): PageOutcome {
        if (progress.state == BackfillState.REMOVED) {
            return PageOutcome(emptyList(), StopReason.LIST_EXHAUSTED, progress)
        }

        val accepted = ArrayList<String>(batch.videoIds.size)
        for (id in batch.videoIds) {
            if (id.isBlank() || id in known || id in accepted) continue
            accepted += id
        }

        val listEnded = batch.next == null
        val stop = when {
            batch.degraded -> StopReason.DEGRADED
            listEnded -> StopReason.LIST_EXHAUSTED
            else -> StopReason.CONTINUE
        }

        val nextState = when {
            batch.degraded -> BackfillState.INDEXING
            progress.state == BackfillState.READY -> BackfillState.READY
            listEnded -> BackfillState.READY
            else -> BackfillState.INDEXING
        }

        // "Hazır" yalnız liste bitti ya da kanal zaten hazırdı ile yazılabilir. Pencere
        // duvarın derinliğini bilmediği için başka hiçbir sebep `ready` üretemez.
        require(nextState != BackfillState.READY || listEnded || progress.state == BackfillState.READY) {
            "pencere yanlış sebeple hazır işaretlendi: ${progress.channel.value}"
        }

        // İmleç: derindeki imleç korunur, bayatsa atılır ve pencerenin `next`'i yazılır —
        // böylece pencere okunduktan hemen sonra süreç ölürse bile tarama 2. sayfadan sürer
        // (1 sayfa yeniden okunur, satır kaybolmaz).
        val nextCursor: ResumeCursor? = when {
            nextState == BackfillState.READY || batch.degraded -> null
            // Derindeki imleç hâlâ kullanılabilir: olduğu gibi korunur (yazıldığı an dahil).
            usableCursor(progress.cursor, now) != null -> progress.cursor
            else -> batch.next?.let { ResumeCursor(it, now) }
        }

        return PageOutcome(
            accept = accepted,
            stop = stop,
            progress = progress.copy(
                state = nextState,
                indexedCount = progress.indexedCount + accepted.size,
                cursor = nextCursor,
                // Duvarı pencere ilerletmez; yalnız ilk geçişte (duvar henüz yokken) tohumlanır.
                lastSeenVideoId = when {
                    batch.degraded -> progress.lastSeenVideoId
                    progress.lastSeenVideoId != null -> progress.lastSeenVideoId
                    else -> batch.videoIds.lastOrNull()
                },
                newestVideoId = batch.videoIds.firstOrNull() ?: progress.newestVideoId,
                startedAt = progress.startedAt ?: now,
                lastRefreshAt = now,
                lastSuccessAt = if (nextState == BackfillState.READY) now else progress.lastSuccessAt,
                failedAttempts = 0,
                error = null,
                degraded = batch.degraded,
            ),
        )
    }

    /**
     * Bir sayfayı uygular.
     *
     * @param known bu sayfadaki `videoId`'lerden indekste **zaten olanlar** (tek sorgu).
     * @param pagesThisRun bu çalıştırmada okunmuş sayfa sayısı (tazeleme bütçesi için).
     */
    fun applyPage(
        progress: BackfillProgress,
        mode: BackfillMode,
        batch: UploadsBatch,
        known: Set<String>,
        now: Long,
        pagesThisRun: Int,
    ): PageOutcome {
        // Tazeleme yalnızca hazır bir kanal için istenir; hazır durum tazeleme sırasında
        // geri düşmez, dolayısıyla bu değişmez her zaman tutmalı.
        require(mode != BackfillMode.REFRESH || progress.state == BackfillState.READY) {
            "tazeleme hazır olmayan kanal için istendi: ${progress.channel.value} / ${progress.state}"
        }

        val accepted = ArrayList<String>(batch.videoIds.size)
        var counted = progress.indexedCount
        var stop = StopReason.CONTINUE

        if (batch.degraded) {
            // Bozuk sayfa **tamam sayılmaz**: öğeler yazılır (gerçek videolar), ama duvar
            // ilerlemez ve akış durur. İmleç atılır — devam token'ı bozuk yanıttan sonra
            // güvenilmez; sonraki geçiş en yeni pencereden yeniden yürür, bilineni atlar.
            for (id in batch.videoIds) {
                if (id.isBlank() || id in known || id in accepted) continue
                accepted += id
                counted += 1
            }
            return PageOutcome(
                accept = accepted,
                stop = StopReason.DEGRADED,
                progress = progress.copy(
                    state = BackfillState.INDEXING,
                    indexedCount = counted,
                    cursor = null,
                    startedAt = progress.startedAt ?: now,
                    failedAttempts = 0,
                    error = null,
                    degraded = true,
                    sweptPages = progress.sweptPages + 1,
                ),
            )
        }

        for (id in batch.videoIds) {
            if (id in known) {
                if (mode == BackfillMode.REFRESH) {
                    // Akış yeniden eskiye: indekste olan ilk satır = bilinen sınır.
                    stop = StopReason.KNOWN_VIDEO
                    break
                }
                // Doldurma: bilinen satır atlanır, **durdurmaz** (yarıda kalmış yürüyüş
                // baştan yapılınca hemen "hazır" damgası vurulmasın).
                continue
            }
            if (id in accepted) continue // aynı sayfada tekrar: idempotens
            accepted += id
            counted += 1
            // Hedef kontrolü **yalnızca doldurmada**: hazır bir kanal zaten hedefin üstünde,
            // tazelemede hedefe bakmak tazelemeyi işlevsiz kılardı (ilk yeni video = hazır?).
            // Tazelemenin durdurucusu "ilk bilinen video" ve sayfa bütçesidir.
            if (mode == BackfillMode.FILL && counted >= progress.target) {
                stop = StopReason.TARGET_REACHED
                break
            }
        }

        if (stop == StopReason.CONTINUE) {
            stop = when {
                batch.next == null -> StopReason.LIST_EXHAUSTED
                mode == BackfillMode.REFRESH && pagesThisRun + 1 >= REFRESH_MAX_PAGES ->
                    StopReason.REFRESH_PAGE_LIMIT
                else -> StopReason.CONTINUE
            }
        }

        val complete = when (stop) {
            StopReason.TARGET_REACHED, StopReason.LIST_EXHAUSTED, StopReason.KNOWN_VIDEO -> true
            StopReason.CONTINUE, StopReason.REFRESH_PAGE_LIMIT, StopReason.DEGRADED -> false
        }

        // Kural: "hazır" yalnızca hedefe ulaşınca veya liste tükenince.
        require(
            mode == BackfillMode.REFRESH ||
                !complete ||
                stop == StopReason.TARGET_REACHED ||
                stop == StopReason.LIST_EXHAUSTED,
        ) { "doldurma yanlış sebeple hazır işaretlendi: $stop" }

        val nextState = when {
            // Hazır bir kanal tazeleme sırasında asla geri düşmez: elindeki satırlar geçerli.
            mode == BackfillMode.REFRESH -> BackfillState.READY
            complete -> BackfillState.READY
            else -> BackfillState.INDEXING
        }

        val next = progress.copy(
            state = nextState,
            indexedCount = counted,
            // Tazeleme zinciri sürdürülmez: sonraki tazeleme yine ilk sayfadan başlar.
            cursor = if (complete || mode == BackfillMode.REFRESH) {
                null
            } else {
                batch.next?.let { ResumeCursor(it, now) }
            },
            startedAt = progress.startedAt ?: now,
            lastRefreshAt = if (nextState == BackfillState.READY) now else progress.lastRefreshAt,
            lastSuccessAt = if (complete) now else progress.lastSuccessAt,
            failedAttempts = 0,
            error = null,
            // **Konumsal duvar** yalnız aşağı yürüyüşte ilerler: bu sayfanın en eski öğesi
            // şu ana kadar gördüğümüz en derin nokta.
            lastSeenVideoId = batch.videoIds.lastOrNull() ?: progress.lastSeenVideoId,
            sweptPages = progress.sweptPages + 1,
            degraded = false,
        )

        return PageOutcome(accept = accepted, stop = stop, progress = next)
    }

    /**
     * Bir deneme başarısız oldu.
     *
     * 3 denemeden sonra `error`; hazır bir kanal ise **hazır kalır** (elindeki indeks
     * geçerli, yalnızca tazelenemedi). Sayaç başarılı bir sayfada sıfırlanır.
     *
     * @param dropCursor imleç bir önceki turdan geliyorsa atılır: süresi dolmuş bir devam
     *   token'ı ile tekrar denemek aynı hatayı üretir. İndeks satırları **korunur** — sonraki
     *   geçiş ilk sayfadan yürür, bilinen satırları atlar (idempotent), ilerleme çöpe gitmez.
     */
    fun failure(
        progress: BackfillProgress,
        message: String,
        now: Long,
        dropCursor: Boolean = false,
    ): BackfillProgress {
        if (progress.state == BackfillState.REMOVED) return progress

        val attempts = progress.failedAttempts + 1
        val nextState = when {
            progress.state == BackfillState.READY -> BackfillState.READY
            attempts >= MAX_FAILED_ATTEMPTS -> BackfillState.FAILED
            else -> BackfillState.INDEXING
        }

        return progress.copy(
            state = nextState,
            failedAttempts = attempts,
            error = message,
            // Kalıcı hatada imleci bırakmıyoruz: sonraki deneme baştan yürür (idempotent).
            cursor = if (nextState == BackfillState.FAILED || dropCursor) null else progress.cursor,
            startedAt = progress.startedAt ?: now,
        )
    }
}
