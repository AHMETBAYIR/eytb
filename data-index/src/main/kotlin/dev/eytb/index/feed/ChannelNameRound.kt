/*
 * Kaynak: Flow (GPL-3.0), ui/screens/home/HomeChannelEnricher.kt (64 satır)
 * eytb'ye uyarlanmıştır: ağ turu ve avatar zenginleştirmesi çıkarıldı; kalan tek fikir
 * "kanal başına bir kez künye" — kaynak artık yerel allowlist deposu.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.index.feed

import dev.eytb.gate.VideoSummary
import dev.eytb.policy.ChannelId

/**
 * Kanal adlarını **kanal başına bir kez** çözer.
 *
 * Flow'un `HomeChannelEnricher`'ı bunu ağdan yapıyordu: eksik kanal künyesini ve avatarı
 * `enrichMissingChannelMetadata` ile çekip satırlara yazıyordu. Bizde:
 *
 * - **Ad** zaten yerel: kanal allowlist'i adıyla birlikte `:policy` deposunda duruyor.
 *   Ağa çıkmak için bir sebep yok — çıkmak "çevrimdışı sıralama" iddiasını da bozardı.
 * - **Avatar yok.** Kanal avatarı 258 satır için 258 ek ağ isteği demek; üstelik
 *   `VideoSummary` avatar alanı taşımıyor (ADR-0005: iki veri modeli yan yana yaşamaz).
 *
 * Kalan fikir, ölçülebilir olan: aynı kanal için **tek** sorgu. Kart çizimi kanal
 * başına bir kez çözer, satır başına değil — 258 kart, 3 kanal, 3 çözüm.
 *
 * Sonuç **snapshot**'tır: kanal adı sonradan değişirse eski ad görünür. Bu bilinçli —
 * adın kaynağı allowlist, ve allowlist değiştiğinde anahtar değişir
 * ([FeedCache.keyOf]), yani bölmeler zaten yeniden kurulur.
 */
fun channelNamesOf(
    videos: List<VideoSummary>,
    nameOf: (ChannelId) -> String?,
): Map<ChannelId, String> {
    val names = LinkedHashMap<ChannelId, String>()
    for (video in videos) {
        if (names.containsKey(video.channelId)) continue
        nameOf(video.channelId)?.let { names[video.channelId] = it }
    }
    return names
}
