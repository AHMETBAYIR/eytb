/*
 * Kaynak: Flow (GPL-3.0), ui/components/library/PlaylistDetailHeader.kt (sayaç) ve
 *         ui/screens/playlists/PlaylistDetailList.kt — görünürlük fikri, kod değil.
 * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.lists

import dev.eytb.policy.AllowList

/*
 * Flow'da bu kural bir **UDF**'de (Flow'un `PlaylistDetailUiState`) yaşıyordu; bizde saf
 * fonksiyon. Çıkarılanlar: uzak liste birleştirme (`remoteItems`), beğeni sayacı, "indirilen
 * videolar" işareti, müzik/ses ayrımı, arama/süzme/sıralama çipleri.
 *
 * **Korunan tek şey ticket'ın cümlesi**: "Kanal allowlist'ten çıkarılırsa o öğeler listede
 * görünmez olur; liste kalır, öğe dönerse geri gelir."
 */

/**
 * Ekranın gördüğü öğeler: görünenler + **gizlenen sayısı**.
 *
 * `hiddenCount` neden taşınıyor: "boş liste" ile "12 videosu var ama hiçbiri şu an izinli
 * değil" aynı şey değil. Birincisi yeni liste, ikincisi kanalı çıkarılmış liste — ekran
 * ikincisinde sayıyı söyleyip ne olduğunu anlatıyor (brief §7.5'in önerisi kabul edildi:
 * sessiz boşluk, "liste kayboldu" hissi veriyor).
 */
data class VisibleItems(
    val visible: List<PlaylistItem>,
    val hiddenCount: Int,
) {
    val total: Int get() = visible.size + hiddenCount

    val isEmpty: Boolean get() = visible.isEmpty()

    /** Liste dolu ama hiçbir öğe izinli değil: iki farklı "boş"tan ikincisi. */
    val isFullyHidden: Boolean get() = visible.isEmpty() && hiddenCount > 0
}

/**
 * Görünürlük — **yalnızca allowlist üyeliği**.
 *
 * `PolicyEngine.decideChannel` **kullanılmıyor**, bilerek: o bütçeyi ve program penceresini
 * de sorar. Kullanılsaydı bugün süre dolduğunda liste "boş" görünürdü ve ticket'ın
 * "kanal çıkarılınca görünmez, geri eklenince geri gelir" kuralı bozulurdu — iki farklı
 * "boş" aynı şeyi gösterirdi (aynı gerekçe: `AppContainer.history`,
 * `dev.eytb.playback.historySections`).
 *
 * Öğeler **silinmez**, gizlenir: kanal geri eklendiğinde aynı pozisyonda döner.
 */
fun visibleItems(items: List<PlaylistItem>, allowList: AllowList): VisibleItems {
    val ordered = PlaylistRules.ordered(items)
    val visible = ordered.filter { allowList.contains(it.channelId) }
    return VisibleItems(visible = visible, hiddenCount = ordered.size - visible.size)
}
