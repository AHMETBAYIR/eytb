/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/screens/channel/ChannelTabController.kt
 * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.screens.channel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.eytb.gate.ChannelDetails
import dev.eytb.gate.ChannelPlaylist
import dev.eytb.gate.ContentSource
import dev.eytb.gate.UploadsCursor
import dev.eytb.gate.VideoSummary
import dev.eytb.policy.ChannelId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Özellik çıkarımı:
 *
 * Kaldırılanlar — hepsi Flow'un **veri katmanı**:
 * - **Paging 3** (`Pager`, `PagingConfig`, `FeedTabPagingSource`, `cachedIn`): eytb'de
 *   sayfalama `UploadsCursor` ile yürüyor ve tek sayfa motoru iki kaynak demek olurdu.
 * - `HiddenContent`, `WatchedIds`, `WatchState`, `hideMembersOnly`, filtre grupları
 *   (`ChannelFilterGroup`, `selectFilter`): eytb'de gizleme, izlendi süzgeci ve kanal içi
 *   sıralama yok — bunların hepsi Flow'un kendi veri katmanına bağlıydı.
 * - `YouTube.channelTab(...)` / `ChannelTabSource(params, continuation)`: sekme parametresi
 *   diye bir şey yok; her sekme kendi kapı yüzeyine gidiyor (bkz. `ChannelScreenTab.kt`).
 * - `seedSections` / `loadSections` (Home'un raf yapısı): Home sekmesi yok.
 *
 * Korunan davranış Flow'dan: sekmeler **tembel** yükleniyor (`ensureLoaded`), bir sekmenin
 * hatası diğerini düşürmüyor ve sekme yeniden açıldığında ilk sayfa yeniden istenmiyor.
 *
 * Eklenenler (bizim ürünümüz):
 * - **Çevrimdışı**: bir sekme bir kez yüklendiyse, sonraki bir hata onu **silmez**; liste
 *   yerinde kalır, üstüne tek satır uyarı düşer (`ChannelTabState.error`). Bu yüzden
 *   `load` hatası `copy(error = ...)` yapıyor, `ChannelTabState()` ile sıfırlamıyor.
 * - `errorText`: ham istisna metni arayüze çıkmaz (`docs/design/v1-screens.md` §4); metni
 *   çağıran kuruyor (kapı reddi ayrı cümle).
 */

/**
 * Tek bir sekmenin durumu. Veri alanları sekmeye göre anlamlı:
 * `videos`+`cursor` (Videolar), `playlists` (Oynatma listeleri), `about` (Hakkında).
 *
 * Tek bir veri sınıfında duruyorlar çünkü harita **sekme başına tek giriş** tutuyor
 * (Flow'un `Map<ChannelTabKind, ChannelTabState>`'i ile aynı şekil).
 */
internal data class ChannelTabState(
    val videos: List<VideoSummary> = emptyList(),
    /** Sonraki sayfa imleci; `null` = listenin sonu ya da henüz yüklenmedi. */
    val cursor: UploadsCursor? = null,
    val playlists: List<ChannelPlaylist> = emptyList(),
    /** **Canlı** sekmesi (ticket 37): yalnız şu an yayında olanlar. */
    val live: List<VideoSummary> = emptyList(),
    val about: ChannelDetails? = null,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    /** İlk sayfa bir kez **başarıyla** geldi mi? Hata durumunda "boş" ile "yüklenemedi"yi ayırır. */
    val loaded: Boolean = false,
    /** Elde veri varken oluşan hata: liste durur, üstüne tek satır uyarı düşer. */
    val error: String? = null,
) {
    /** Videolar sekmesinde yüklenecek başka sayfa var mı? */
    val canLoadMore: Boolean get() = cursor != null
}

/**
 * Kanal sekmelerinin verisini tutar: sekmeyi **ilk gösterildiğinde** yükler.
 *
 * Her okuma [ContentSource] üzerinden, yani kapıdan geçer (ADR-0001): bu sınıfın elinde
 * adres yok, yalnız kimlik (kanal, liste) ve özetler var.
 */
internal class ChannelTabController(
    private val channel: ChannelId,
    private val content: ContentSource,
    private val scope: CoroutineScope,
    /** Ham istisnayı tek cümleye çevirir; kapı reddi ayrı cümledir. */
    private val errorText: (Throwable) -> String,
) {

    private var states: Map<ChannelScreenTab, ChannelTabState> by mutableStateOf(emptyMap())

    fun stateOf(tab: ChannelScreenTab): ChannelTabState = states[tab] ?: ChannelTabState()

    /**
     * Sekmeyi yükle — zaten yüklüyse ya da yükleniyorsa hiçbir şey yapmaz.
     *
     * Flow'daki aynı isimli metot: sayfa açılışında **hiçbir** sekme önceden yüklenmiyor,
     * yalnız görünen sekme istek yapıyor.
     */
    fun ensureLoaded(tab: ChannelScreenTab) {
        val current = states[tab]
        if (current?.loaded == true || current?.isLoading == true) return
        load(tab)
    }

    /** "Yeniden dene": sekmeyi sıfırlar ve baştan yükler. */
    fun retry(tab: ChannelScreenTab) {
        states = states + (tab to ChannelTabState())
        load(tab)
    }

    /** Videolar sekmesinde sonraki sayfa. */
    fun loadMoreVideos() {
        val current = states[ChannelScreenTab.Videos] ?: return
        val cursor = current.cursor ?: return
        if (current.isLoading || current.isLoadingMore) return

        update(ChannelScreenTab.Videos) { it.copy(isLoadingMore = true, error = null) }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { content.channelUploads(channel, cursor = cursor) }
            }
            result.fold(
                onSuccess = { page ->
                    update(ChannelScreenTab.Videos) { state ->
                        state.copy(
                            // **Tekrarlar ayıklanır** (Flow `ContentDeduplication.kt:3-16`):
                            // imleç sayfa sınırında örtüşük öğe döndürüyor ve düz `+`
                            // birleştirmesi aynı videoyu iki kez listeye koyuyordu —
                            // `LazyVerticalGrid` kimlikle anahtarladığı için bu bir çökme.
                            videos = ChannelVideoMerge.append(state.videos, page.items),
                            cursor = page.next,
                            isLoadingMore = false,
                        )
                    }
                },
                onFailure = { error ->
                    // Sayfa alınamadı: **eldeki liste kalır**, yalnız tek satır uyarı düşer.
                    update(ChannelScreenTab.Videos) {
                        it.copy(isLoadingMore = false, error = errorText(error))
                    }
                },
            )
        }
    }

    private fun load(tab: ChannelScreenTab) {
        update(tab) { it.copy(isLoading = true, error = null) }
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { fetch(tab) } }
            result.fold(
                onSuccess = { loaded -> states = states + (tab to loaded) },
                onFailure = { error ->
                    // Önceki veri **silinmez** (çevrimdışı: son bilinen liste + tek satır uyarı).
                    update(tab) { it.copy(isLoading = false, error = errorText(error)) }
                },
            )
        }
    }

    /** Sekmenin tek isteği. Hepsi kapıdan ([ContentSource]) geçiyor. */
    private fun fetch(tab: ChannelScreenTab): ChannelTabState =
        when (tab) {
            ChannelScreenTab.Videos -> {
                val page = content.channelUploads(channel, cursor = null)
                ChannelTabState(videos = page.items, cursor = page.next, loaded = true)
            }

            // **Canlı** (ticket 37): yalnız gerçekten canlı olanlar. Boş liste "şu an yayın
            // yok" demek — uydurma satır yok; "gösterilmiyor" gibi bir yalan da yok.
            ChannelScreenTab.Live ->
                ChannelTabState(live = content.channelLive(channel), loaded = true)

            ChannelScreenTab.Playlists ->
                ChannelTabState(playlists = content.channelPlaylists(channel), loaded = true)

            ChannelScreenTab.About ->
                ChannelTabState(about = content.channelDetails(channel), loaded = true)
        }

    private fun update(tab: ChannelScreenTab, block: (ChannelTabState) -> ChannelTabState) {
        val current = states[tab] ?: ChannelTabState()
        states = states + (tab to block(current))
    }
}
