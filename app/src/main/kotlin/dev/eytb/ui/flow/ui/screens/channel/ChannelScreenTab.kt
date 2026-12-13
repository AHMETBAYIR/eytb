/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/screens/channel/ChannelScreenTab.kt
 * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.screens.channel

/*
 * Özellik çıkarımı — sekme listesi artık **sabit**:
 *
 * Flow sekmeleri kanalın yanıtından türetiyor (`ChannelTabDescriptor`, `params`,
 * `ChannelTabKind.Search/Store/Shorts/Posts/Home/Podcasts/Courses`), çünkü Flow bir
 * "YouTube istemcisi"dir ve ne varsa onu gösterir. eytb'de sekme kümesi **ürün kararı**
 * (ticket 36): `Videolar · Canlı · Oynatma listeleri · Hakkında`. Bu yüzden:
 *
 * - `params` / `ChannelTabDescriptor` yok: biz kimlikle sekme açmıyoruz, dört sabit gövde
 *   çiziyoruz. Kapıya giden şey de bu dört gövdenin verisi (`channelUploads`,
 *   `channelPlaylists`, `playlistItems`), sekme parametresi değil.
 * - `HIDDEN_TABS` (Search, Store) yok: arama kanal içinde değil, kendi ekranında (ticket 06);
 *   Store diye bir şey yok.
 * - `hasAboutContent()` kapısı yok: Hakkında sekmesi **her zaman** var. Flow, başlıkta
 *   gösterilecek bir alan yoksa sekmeyi gizliyordu; bizde künye kaynağı tek
 *   (`channelDetails`) ve boş açıklama "sekme yok" değil "açıklama yok" demek.
 */

/**
 * Kanal sayfasının sekmeleri — **sıra ürün kararı** (ticket 36), bu yüzden enum sırası
 * aynı zamanda görünen sıradır.
 *
 * `null`/`params` taşımıyor: her sekmenin verisi kendi kapı yüzeyinden geliyor
 * (`Videos` → `channelUploads`, `Playlists` → `channelPlaylists`, `About` →
 * `channelDetails`). `Live` ticket 37'ye kadar boş durum gösteriyor.
 */
internal enum class ChannelScreenTab(val title: String) {
    Videos("Videolar"),
    Live("Canlı"),
    Playlists("Oynatma listeleri"),
    About("Hakkında"),
    ;

    /** Hakkında bir **okuma** yüzeyi: ızgara/liste değil, düz metin. */
    val isAbout: Boolean get() = this == About
}

/** Akışkan sayfa düzeni ızgarayı ölçülen genişlikten kuruyor; bu sabit liste onu besliyor. */
internal fun channelScreenTabs(): List<ChannelScreenTab> = ChannelScreenTab.entries
