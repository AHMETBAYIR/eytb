package dev.eytb

import dev.eytb.index.feed.WatchSignal
import dev.eytb.index.feed.WatchState
import dev.eytb.playback.ContinueWatchingRule
import dev.eytb.playback.WatchRow

/**
 * **Geçmiş satırı → sıralayıcı sinyali** (ticket 35) — tek eşleme noktası.
 *
 * Sıralayıcı (`:data-index`) Android görmez ve `:playback`'e bağlı değildir; bu yüzden
 * "yarıda kalan" ve "bitirilmiş" **sınıfını** o hesaplamaz. Sınıf burada, `:playback`'in
 * tek kuralından ([ContinueWatchingRule]) okunuyor:
 *
 * | Satır | Sinyal |
 * |---|---|
 * | `%3 ≤ konum ≤ %90` | [WatchState.IN_PROGRESS] — şeride gider, ana sıradan çıkar |
 * | konum ≥ süre | [WatchState.FINISHED] — sıralamada geri çekilir |
 * | `%0–%3` (bir saniye dokunulmuş) | **sinyal yok** — ne geri çekilir ne "izlendi" sayılır |
 * | `%90–%100` ve bitmemiş | **sinyal yok** — jenerik izleyen çocuk cezalandırılmaz |
 *
 * Son iki satır bilinçli: bir videoya dokunmak kanalı "izlenmiş" yapmamalı (kural 5'in
 * ön yüklemesi çalışsın), ve sonuna kadar izleyip bitirmemek "bitirilmiş" sayılmamalı —
 * iki karar da **var olan** barajlardan türüyor, burada yeni bir eşik yok.
 *
 * `updatedAtMs` çıpa değil, sıra: `Instant.ofEpochMilli` ile olduğu gibi taşınıyor.
 */
internal fun watchSignalOf(row: WatchRow): WatchSignal? {
    val state =
        when {
            row.isFinished -> WatchState.FINISHED
            ContinueWatchingRule.canContinue(row.positionMs, row.durationMs) -> WatchState.IN_PROGRESS
            else -> return null
        }
    return WatchSignal(
        videoId = row.video,
        channelId = row.channel,
        state = state,
        lastWatchedAt = java.time.Instant.ofEpochMilli(row.updatedAtMs),
    )
}
