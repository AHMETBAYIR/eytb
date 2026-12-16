/*
 * eytb — GPL-3.0.
 */
package dev.eytb

/** Bütçe defterinden gelen tek satır: döngü başlangıcı (ms), kanal kimliği, dakika. */
data class UsageRow(val cycleStartMs: Long, val channel: String, val minutes: Long)

/** Kullanım karnesinin tek satırı (kanal adı + toplam dakika + çubuk oranı 0..1). */
data class ChannelUsage(val name: String, val minutes: Long, val fraction: Float)

/**
 * Kanal bazlı kullanım karnesi (#26) — saf kural (JVM testli).
 *
 * [rows] bütçe defterinin döngü satırlarıdır (`SqliteBudgetJournal.usageSince`): aynı kanal
 * birden çok döngüde geçebilir → toplanır. Sıra: dakika **azalan**, eşitlikte kanal adı;
 * en fazla [maxRows] satır. [ChannelUsage.fraction] en yüksek dakikaya göre normalize edilir
 * (en uzun çubuk 1,0) — grafik çizimi yüzde hesabına gerek duymaz. Negatif/sıfır dakika yok
 * sayılır; kanal adı [nameOf]'dan gelir (boşsa kimlik değil `kanal` yazılır — ham `UC…` yok).
 *
 * **Boş kanal satırı (`""`) raporlanmaz**: defter her döngüde kanalı bilinmeyen süreyi
 * (`BudgetPersister.NO_CHANNEL`) ayrı satırda tutar (feed'de gezinme, arka plan sesi vb.);
 * bu süre toplamda vardır ama kanal dağılımında görünmez. Bu satırı `nameOf`'a vermek
 * 2026-12-16 cihaz çökmesine yol açtı: `ChannelId("")` `IllegalArgumentException` atıyor
 * (ebeveyn ekranı "Kullanım karnesi" kartı). Kanal dağılımı yalnız gerçek kanalları gösterir.
 */
internal fun buildUsageReport(
    rows: List<UsageRow>,
    nameOf: (String) -> String,
    maxRows: Int = 6,
): List<ChannelUsage> {
    if (rows.isEmpty() || maxRows <= 0) return emptyList()
    val totals = LinkedHashMap<String, Long>()
    for (row in rows) {
        if (row.minutes > 0 && row.channel.isNotBlank()) totals.merge(row.channel, row.minutes, Long::plus)
    }
    val sorted =
        totals.entries.sortedWith(
            compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key },
        )
    val top = sorted.take(maxRows)
    val max = top.maxOfOrNull { it.value } ?: 0L
    return top.map { (channel, minutes) ->
        ChannelUsage(
            name = nameOf(channel).ifBlank { "kanal" },
            minutes = minutes,
            fraction = if (max > 0L) minutes.toFloat() / max.toFloat() else 0f,
        )
    }
}

/** Kullanım karnesindeki toplam dakika (kanalı bilinmeyen kısmı ayrıca gösterilir). */
internal fun usageTotalMinutes(rows: List<UsageRow>): Long =
    rows.sumOf { it.minutes.coerceAtLeast(0) }
