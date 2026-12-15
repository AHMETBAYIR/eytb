/*
 * eytb — GPL-3.0.
 */
package dev.eytb

import dev.eytb.index.backfill.BackfillState
import dev.eytb.index.room.ChannelSweep

/**
 * Yerel indeks satırlarının **saf metinleri** (ticket 28/29) — Compose'suz, JVM testli.
 *
 * Kural: "kanalın toplamı" diye bir sayı yok; yalnız gerçekten yazılmış satır (`indexedCount`)
 * ve plan (`target`) var. **Sınır dolduysa** (>2000 videolu kanal) arayüz bunu açıkça söyler:
 * satır `2000+` rozeti taşır, metin "daha eski videolar aranmaz" der, bölümün altında özet
 * uyarı çıkar. Sessiz kesme yok.
 */
internal fun sweepStatusLine(sweep: ChannelSweep): String = buildString {
    when {
        sweep.running -> append("${sweep.indexedCount}/${sweep.target} video indeksleniyor")
        sweep.state == BackfillState.FAILED -> {
            append("hata: ")
            append(sweep.error?.takeIf { it.isNotBlank() } ?: "bilinmeyen")
        }
        sweep.bounded -> {
            append("hazır · ${sweep.indexedCount} video · ")
            append("2000+ video var (sınır ${sweep.target}) — daha eski videolar aranmaz")
        }
        sweep.state == BackfillState.READY -> append("hazır · ${sweep.indexedCount} video")
        sweep.indexedCount > 0 -> {
            append("duraklatıldı · ${sweep.indexedCount}/${sweep.target} video · sonraki açılışta sürer")
        }
        else -> append("sırada · 0/${sweep.target} video")
    }
    if (sweep.degraded && sweep.state != BackfillState.FAILED) {
        append(" · kısmi (bozuk sayfa)")
    }
}

/** Satırın sağ kenarındaki kısa durum: `2000+` = kanalda sınırı aşan video var. */
internal fun sweepTrailingText(sweep: ChannelSweep): String? = when {
    sweep.running -> "${sweep.indexedCount}/${sweep.target}"
    sweep.state == BackfillState.FAILED -> "yeniden dene"
    sweep.bounded -> "${sweep.target}+"
    else -> null
}

/** İndeks sınırını dolduran kanallar. */
internal fun boundedChannels(sweeps: List<ChannelSweep>): List<ChannelSweep> =
    sweeps.filter { it.bounded }

/**
 * Sınır dolan kanal varsa ebeveyne **neyi kaybettiğini** söyleyen özet satırı; yoksa `null`.
 * Kanal adı boşsa `kanal` yazılır (ham `UC…` kimliği arayüze sızmaz).
 */
internal fun boundedSummary(sweeps: List<ChannelSweep>): String? {
    val bounded = boundedChannels(sweeps)
    if (bounded.isEmpty()) return null
    val target = bounded.maxOf { it.target }
    val names = bounded.joinToString(", ") { it.name.ifBlank { "kanal" } }
    return "${bounded.size} kanal $target video sınırına ulaştı: $names — bu kanallarda " +
        "$target'den fazla video varsa daha eski olanlar aramada görünmez."
}
