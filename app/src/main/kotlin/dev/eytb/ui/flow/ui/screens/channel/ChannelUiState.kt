/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/screens/channel/ChannelUiState.kt
 * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.screens.channel

import dev.eytb.policy.ChannelId

/*
 * Özellik çıkarımı:
 *
 * Kaldırılanlar — hepsi Flow'un **veri katmanına** ait alanlar, ekran durumu değil:
 * - `header: ChannelHeader?` (InnerTube tipi), `tabs: ChannelTabDescriptor` (sekme listesi
 *   artık sabit, bkz. `ChannelScreenTab.kt`), `tabParams()` / `hasTab()`.
 * - `isLoadingVideos`, `videosError` (sekme başına durum `ChannelTabController`'da),
 *   `isGone` (Flow'un "kanal yok" durumu; eytb'de kanal allowlist'ten çıkınca sayfa boşalır).
 * - **Kanal içi arama** (`searchActive`, `searchQuery`, `searchResults`, `isSearching`,
 *   `searchContinuation`, `isLoadingMoreSearch`, `searchPlaylists`, `searchErrorLog`):
 *   arama kanalda değil, kendi ekranında (ticket 06). Kanal içi ikinci bir arama yolu,
 *   "allowlist dışına taşan arama" riski demek olurdu (ADR-0001).
 * - **Abonelik/bildirim/not/AI** alanları: eytb'de abonelik yok; kanal izni allowlist'ten
 *   gelir.
 * - `shouldLoadChannel(...)`: Flow bunu `SavedStateHandle` + tekrar ziyaret için tutuyor;
 *   bizde ekran `channelId` ile yeniden kuruluyor, istek `LaunchedEffect`'te.
 *
 * Eklenenler:
 * - [selectedTab] bizim enum'umuz (`ChannelScreenTab`), Flow'un `ChannelTabKind`'i değil.
 * - [name]: kanal adı allowlist'ten gelir (`ParentStore.channelName`), sayfa bunu ağ
 *   beklemeden yazabilsin diye durumda taşınıyor — çevrimdışı açılışta başlık boş kalmasın.
 */

/**
 * Kanal sayfasının **sayfa düzeyi** durumu: seçili sekme ve künye.
 *
 * Sekme **gövdelerinin** verisi burada değil, [ChannelTabController]'da: bir sekmenin
 * yükleniyor/hata durumu diğerini etkilememeli (Flow'un `tabStates` haritası ile aynı
 * ayrım, ama bizde Compose durumu).
 */
internal data class ChannelUiState(
    val channelId: ChannelId,
    /** Allowlist'ten gelen ad — ağ yokken de yazılabilir. */
    val name: String,
    /** Seçili sekme. Sekme değişimi kaydırma konumunu sıfırlar (`ChannelContent`). */
    val selectedTab: ChannelScreenTab = ChannelScreenTab.Videos,
)
