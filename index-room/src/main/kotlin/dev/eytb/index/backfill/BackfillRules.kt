package dev.eytb.index.backfill

import dev.eytb.gate.UploadsCursor

/** Bir sayfanın saf girdisi: `videoId`'ler (yeniden eskiye) + sonraki imleç (`null` = liste bitti). */
data class UploadsBatch(
    val videoIds: List<String>,
    val next: UploadsCursor?,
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
 */
object BackfillRules {

    /** Önerilen varsayılan derinlik (≈17 istek). */
    const val DEFAULT_DEPTH = 500

    /** Sert tavan: 2 000 ≈ 67 istek. Üstü yalnızca ebeveyn isterse (v1'de yok). */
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
            StopReason.CONTINUE, StopReason.REFRESH_PAGE_LIMIT -> false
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
        )

        return PageOutcome(accept = accepted, stop = stop, progress = next)
    }

    /**
     * Bir deneme başarısız oldu.
     *
     * 3 denemeden sonra `error`; hazır bir kanal ise **hazır kalır** (elindeki indeks
     * geçerli, yalnızca tazelenemedi). Sayaç başarılı bir sayfada sıfırlanır.
     */
    fun failure(progress: BackfillProgress, message: String, now: Long): BackfillProgress {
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
            cursor = if (nextState == BackfillState.FAILED) null else progress.cursor,
            startedAt = progress.startedAt ?: now,
        )
    }
}
