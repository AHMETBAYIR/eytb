package dev.eytb

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.eytb.gate.VideoSummary
import dev.eytb.index.room.SearchKey
import dev.eytb.index.room.SearchPage
import dev.eytb.index.room.SearchState
import dev.eytb.index.room.SearchView
import dev.eytb.index.room.VideoSearch
import dev.eytb.index.room.searchNote
import dev.eytb.index.room.searchView
import dev.eytb.index.room.shouldScrollToTop
import dev.eytb.index.room.truncated
import dev.eytb.ui.flow.ui.components.shared.FlowEmptyState
import dev.eytb.ui.flow.ui.components.shared.FlowErrorState
import dev.eytb.ui.flow.ui.components.shared.FlowGlyphs
import dev.eytb.ui.flow.ui.components.shared.FlowLoadingIndicator
import dev.eytb.ui.flow.ui.components.shared.FlowSearchField
import dev.eytb.ui.flow.ui.components.shared.FlowSpinner
import dev.eytb.ui.flow.ui.components.shared.animateMediaListItem
import dev.eytb.ui.flow.ui.components.shared.card.MediaVideoCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * **Arama** (ticket 26) — bir sekme değil, `İzle` başlığından açılan tam ekran görünüm.
 *
 * ## Sorgu yalnız yerel indekse gider
 *
 * Arama, **kanal allowlist**'teki kanalların videolarını tutan yerel FTS4 indeksinden
 * yapılır ([VideoSearch]): çevrimdışı da çalışır ve **hiçbir ağ isteği yapmaz** (ADR-0003).
 * Bu, ürünün "izin verilmeyen içeriğe giden yol yok" kuralının arama tarafındaki karşılığıdır
 * (ADR-0001) — YouTube'un `search` endpoint'i hiç çağrılmaz, çünkü uzak sonucu allowlist'e
 * göre elemek sayfalama boyunca kaçak riski taşır ve InnerTube'un en kırılgan yüzeyidir.
 *
 * ## Neden bu ekran Flow'dan **kopyalanmadı**
 *
 * Flow'un `ui/screens/search` ekranı YouTube'un tamamını arıyor (ağ + öneri + filtre
 * çipleri); bizim arama yolumuz yerel indeks. Kopyalanan şey **sunumsal** parçalar:
 * arama alanı ([FlowSearchField]) ve boş/sonuç durumları (`FlowEmptyState`). Satır ise
 * akışın **aynısı**: [MediaVideoCard] — thumbnail, iki satır başlık, kanal, süre,
 * izleme ilerlemesi; görüntüleme sayısı ve avatar yok. Öneri, yazarken tamamlama, sesli
 * arama, filtre ve "son aramalar" **bilinçli olarak yok**: sonuncusu, arama geçmişi
 * *tutmadığımız* için (aşağıdaki nota bakınız).
 *
 * ## Boş sorgu "son 10 arama" değil
 *
 * Sorgu kaydetmiyoruz. Çocuğun ne aradığını diske yazmak, ebeveynin görmediği bir iz
 * bırakır; üstelik bu bir arama ekranı, bir geçmiş ekranı değil. Bu yüzden boş sorguda tek
 * bir nötr davet var: "Ne izlemek istiyorsun?".
 */
@Composable
internal fun EytbSearchScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenVideo: (VideoSummary) -> Unit,
    onSelectTab: (EytbTab) -> Unit,
) {
    // `revision`: veli kanalı allowlist'ten çıkardığında sonuçlar **aynı karede** düşer —
    // indeks sorgusu canlı allowlist ile süzülüyor, ama ekran yeniden çizilmezse eski
    // liste ekranda kalırdı. Sürüm okuması bu yüzden dekorasyon değil, kabul ölçütü.
    val revision = container.revision
    // `sweepRevision`: indeks taraması ilerledikçe sonuçlar **kendiliğinden** tazelenir.
    // Bu satır olmadan çocuk aramayı açık tutarken indeks doluyor ama ekran donuyordu
    // (`search.md` #8).
    val sweepRevision = container.sweepRevision

    // Alan **odaklı** açılıyor: bu ekranın tek işi yazmak, çocuğu bir dokunuş daha
    // bekletmenin bir faydası yok. Klavye de **açıkça** isteniyor: `requestFocus` tek
    // başına yalnız odağı verir, klavyeyi açmaz (kopya: Flow `SearchScreen.kt:110-115`).
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }

    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    // "Yeniden dene" sayacı: hata dalından çıkışın tek yolu, ve `saveable` olduğu için
    // döndürme/yarıda kalan süreç bu niyeti hatırlar.
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    // `page` bilinçli olarak `remember` (saveable değil): sonuç **türetilmiş** bir veridir,
    // kaynağı yerel indeks. Diske/`Bundle`'a yazılıp geri getirilseydi, arada allowlist'ten
    // çıkarılmış bir kanalın satırları ekrana dönerdi. Konum **korunur**, sonuç **yeniden
    // üretilir** (`searchView` bayat sayfayı hiç göstermez).
    var page by remember { mutableStateOf<SearchPage?>(null) }
    var searching by remember { mutableStateOf(false) }
    // Liste konumu **hoisted**: sorgu değişince sıfırlayabilmek için elimizde olmalı.
    val listState = rememberLazyListState()
    // Son sonuçlanan sorgu; sonuçtan geri dönüşte liste yerinde kalır (`search.md` #2).
    var scrolledForQuery by rememberSaveable { mutableStateOf<String?>(null) }

    // **Efektin tek anahtarı**: sorgu + allowlist sürümü + tarama sürümü + deneme sayacı.
    // Tek nesne olması kasıtlı — yeni bir tetik eklemek burada tek alan demek.
    val key = SearchKey(
        query = text.text,
        allowlistRevision = revision,
        sweepRevision = sweepRevision,
        attempt = attempt,
    )

    // **250 ms debounce** (ticket maddesi): her tuş vuruşunda sorgu atılmaz. `LaunchedEffect`
    // anahtarı [key]: yeni vuruş önceki bekleyen turu **iptal eder**, yani son vuruştan
    // 250 ms sonra tek sorgu koşar. Sorgu **yerel** ve hızlı; yine de ana thread'de disk
    // okuması yapılmıyor.
    LaunchedEffect(key) {
        val query = key.query.trim()
        if (!VideoSearch.isSearchable(query)) {
            // Boş/anlamsız sorgu: 250 ms bekleme **ve MATCH** yok. Yalnız indeks sayaçları
            // okunuyor (`VideoSearch.search("")` → `Idle`), çünkü alan altındaki "indeks
            // henüz tamamlanmadı" satırı sorgudan bağımsız: boş ekranda da doğrudur.
            page = withContext(Dispatchers.IO) { container.search(query) }
            searching = false
            return@LaunchedEffect
        }
        delay(SEARCH_DEBOUNCE_MS)
        searching = true
        try {
            // İstisna **burada yakalanmıyor**, `VideoSearch` içinde duruma çevriliyor:
            // "sorgu patladı" bir ekran durumudur, kaçan bir istisna değil (`search.md` #1).
            page = withContext(Dispatchers.IO) { container.search(query) }
        } finally {
            searching = false
        }
    }

    val current = page
    val view = searchView(current, text.text)

    // **Yeni sorgu listeyi başa alır** (kopya: Flow `SearchScreen.kt:139-144`).
    // Sonucun gelmesini bekliyor: yükleme dalında liste kompozisyonda yok, kaydırılacak
    // konum da yok. Aynı sorguya dönüşte (`shouldScrollToTop` → `false`) konum korunur.
    LaunchedEffect(current?.query, view) {
        val query = current?.query ?: return@LaunchedEffect
        if (!shouldScrollToTop(scrolledForQuery, query)) return@LaunchedEffect
        scrolledForQuery = query
        if (listState.layoutInfo.totalItemsCount > 0) listState.scrollToItem(0)
    }

    EytbScreenScaffold(
        title = "Ara",
        tab = EytbTab.Watch,
        onSelect = onSelectTab,
        onBack = onBack,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            FlowSearchField(
                value = text,
                onValueChange = { text = it },
                placeholder = "Kanallarındaki videolarda ara",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                focusRequester = focusRequester,
                // Klavyenin **ara** tuşu (kopya: Flow `SearchScreen.kt:104-115`): odak bırakılır,
                // klavye iner. Sonuç zaten debounce ile geliyor; buradaki iş "aradım" niyetini
                // bildirmek ve sonuçların üstünde duran klavyeyi indirmek (`search.md` #3).
                onSearch = {
                    focusManager.clearFocus(force = true)
                    keyboard?.hide()
                },
                leadingIcon = {
                    Icon(
                        imageVector = FlowGlyphs.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                },
            )

            // **Tek satır, alanın altında.** İndeks kısmî ise söylenir; tamlık asla iddia
            // edilmez (`indexing-pinchflat.md` §8: tamlık `nextPage == null`'dır). Liste
            // kesildiyse o da burada: sessiz kesme yok (`search.md` #6).
            IndexNote(
                note = searchNote(current?.index, truncated = current?.truncated == true, limit = VideoSearch.DEFAULT_LIMIT),
                searching = searching,
            )

            // Dal sırası Flow'dan (`SearchResultsBody.kt:160-190`): **yükleme → hata → boş →
            // içerik**. Bizim `when`'imiz ilk ikisini atlıyordu (`search.md` #1, #4).
            when (view) {
                SearchView.Loading -> FlowLoadingIndicator()

                SearchView.Idle -> FlowEmptyState(
                    title = "Ne izlemek istiyorsun?",
                    subtitle = "İzin verilmiş kanalların videoları arasında ara.",
                )

                SearchView.NoChannels -> FlowEmptyState(
                    title = "Aranacak kanal yok",
                    subtitle = "İzlemek için bir kanal izin listesine eklenmemiş.",
                )

                SearchView.Preparing -> FlowEmptyState(
                    title = "Kanallar hazırlanıyor",
                    subtitle = "İlk videolar indekslenince buradan arayabilirsin.",
                )

                SearchView.NothingFound -> FlowEmptyState(
                    title = "\"${current?.let { (it.state as? SearchState.NothingFound)?.query ?: it.query }.orEmpty()}\" için bir şey bulunamadı",
                    subtitle = if (current?.index?.partial == true) {
                        // Kısmi indekste "yok" demek, olmadığını **bilmediğimiz** bir şeyi söylemek olurdu.
                        "Liste henüz tamamlanmadı; sonradan eklenen videolar burada görünmeyebilir."
                    } else {
                        "Başka bir kelime dene."
                    },
                )

                // Sorgu **çalıştırılamadı**: tek cümle + "Yeniden dene". Teknik ayrıntı
                // (`SearchState.Failed.reason`) çocuğa gösterilmiyor; düğme yeni bir tur açar.
                SearchView.Failed -> FlowErrorState(
                    error = "Arama yapılamadı. Bir daha denemek için dokun.",
                    onRetry = { attempt++ },
                )

                SearchView.Results -> {
                    val videos = (current?.state as? SearchState.Results)?.videos.orEmpty()
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 8.dp),
                    ) {
                        items(videos, key = { it.videoId.value }) { video ->
                            SearchVideoCard(
                                video = video,
                                channelName = channelDisplayName(container.channelName(video.channelId), video.channelId.value),
                                onClick = { onOpenVideo(video) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Arama debounce süresi — ticket 26'nın ölçüsü. Tek yerde. */
private const val SEARCH_DEBOUNCE_MS = 250L

/**
 * Alan altı tek satır: **"Arama yalnızca cihazdaki listeyi tarar"**.
 *
 * İki işi var:
 * 1. Ağa çıkılmadığını **söyler** — çocuk yeni yüklenmiş bir videoyu bulamadığında
 *    "arama bozuk" değil "liste eksik" diye okusun.
 * 2. İndeks kısmi ise bunu **ekler**; sessiz kalmaz, tamlık da iddia etmez.
 *
 * **Sayaç yazılmıyor.** İndeks kanal başına değil cihaz başına tek; `videoCount` bütün
 * profillerin kanallarını sayıyor. Ekranda "412 video" yazmak, aktif profilin allowlist'i
 * daha dar olduğunda yanlış bir tavan iddia ederdi. Sayı gerektiğinde (ticket 29'un ilerleme
 * satırı) **kapsamlı** bir sayaç gerekir; o gün yeri burasıdır.
 *
 * Metni burası **kurmuyor**: [searchNote] tek kaynak (kesme ve kısmîlik orada birleşiyor),
 * çünkü "ilk 100 sonuç gösteriliyor" cümlesi test edilebilir olmalı.
 */
@Composable
private fun IndexNote(note: String, searching: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (searching) {
            FlowSpinner(
                modifier =
                    Modifier
                        .size(12.dp)
                        .semantics { contentDescription = "Aranıyor" },
            )
        }
        Text(
            text = note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Sonuç satırı — akışın **aynısı** ([MediaVideoCard]), tek farkla: "listeye ekle" düğmesi
 * yok. Arama bir keşif yüzeyi; düğmeyi her satıra koymak künye satırını doldururdu ve
 * ekleme yolu zaten akış/kanal ekranında var.
 *
 * Oynatma yolu **değişmiyor**: dokunuş `Screen.Player`'a gider, yani video oynatılırken
 * `GatedContentSource.streams()` onu yine tek tek kontrol eder (ADR-0001). Arama sonucu
 * "önceden onaylanmış" değildir.
 */
@Composable
private fun LazyItemScope.SearchVideoCard(
    video: VideoSummary,
    channelName: String?,
    onClick: () -> Unit,
) {
    MediaVideoCard(
        video = video,
        channelName = channelName,
        uploadedLabel = null,
        watchProgress = watchProgressOf(video),
        onClick = onClick,
        contentDescription = listOfNotNull(
            video.title,
            channelName,
            formatDuration(video.durationSeconds).takeUnless { it == "--:--" },
        ).joinToString(", "),
        modifier = animateMediaListItem(),
    )
}

/**
 * `İzle` başlığındaki **arama girişi** (ticket 26: "arama bir sekme değil, başlıkta bir alan").
 *
 * Arama ekranındaki alanın **katlanmış** hâli: aynı hap, aynı renk, aynı köşe — dokununca
 * alan tam genişliğine açılıyor. Bir `IconButton` değil, çünkü çocuğun gördüğü şey bir
 * düğme değil bir **alan**: "buraya yazılır" hissi.
 */
@Composable
internal fun EytbSearchEntry(onClick: () -> Unit) {
    Surface(
        modifier =
            Modifier
                .height(40.dp)
                .clickable(onClick = onClick)
                .semantics { contentDescription = "Ara" },
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = FlowGlyphs.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "Ara",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
