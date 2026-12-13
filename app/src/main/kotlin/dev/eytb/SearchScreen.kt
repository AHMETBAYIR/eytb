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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.eytb.gate.VideoSummary
import dev.eytb.index.room.IndexDigest
import dev.eytb.index.room.SearchPage
import dev.eytb.index.room.SearchState
import dev.eytb.index.room.VideoSearch
import dev.eytb.ui.flow.ui.components.shared.FlowEmptyState
import dev.eytb.ui.flow.ui.components.shared.FlowGlyphs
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

    // Alan **odaklı** açılıyor: bu ekranın tek işi yazmak, çocuğu bir dokunuş daha
    // bekletmenin bir faydası yok.
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }

    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var page by remember { mutableStateOf<SearchPage?>(null) }
    var searching by remember { mutableStateOf(false) }

    // **250 ms debounce** (ticket maddesi): her tuş vuruşunda sorgu atılmaz. `LaunchedEffect`
    // anahtarı metnin kendisi: yeni vuruş önceki bekleyen turu **iptal eder**, yani son
    // vuruştan 250 ms sonra tek sorgu koşar. `revision` de anahtarda: allowlist değişimi
    // aynı metni yeniden sorgular (sonuç kümesi daralmış olabilir).
    LaunchedEffect(text.text, revision) {
        val query = text.text
        if (!VideoSearch.isSearchable(query)) {
            // Boş/anlamsız sorgu: 250 ms bekleme **ve MATCH** yok. Yalnız indeks sayaçları
            // okunuyor (`VideoSearch.search("")` → `Idle`), çünkü alan altındaki "indeks
            // henüz tamamlanmadı" satırı sorgudan bağımsız: boş ekranda da doğrudur.
            page = withContext(Dispatchers.IO) { container.search("") }
            searching = false
            return@LaunchedEffect
        }
        delay(SEARCH_DEBOUNCE_MS)
        searching = true
        // Sorgu **yerel** ve hızlı; yine de ana thread'de disk okuması yapılmıyor.
        page = withContext(Dispatchers.IO) { container.search(query) }
        searching = false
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
            // edilmez (`indexing-pinchflat.md` §8: tamlık `nextPage == null`'dır).
            IndexNote(digest = page?.index, searching = searching)

            val current = page
            when {
                current == null || current.state is SearchState.Idle -> FlowEmptyState(
                    title = "Ne izlemek istiyorsun?",
                    subtitle = "İzin verilmiş kanalların videoları arasında ara.",
                )

                current.state is SearchState.NoChannels -> FlowEmptyState(
                    title = "Aranacak kanal yok",
                    subtitle = "İzlemek için bir kanal izin listesine eklenmemiş.",
                )

                current.state is SearchState.Preparing -> FlowEmptyState(
                    title = "Kanallar hazırlanıyor",
                    subtitle = "İlk videolar indekslenince buradan arayabilirsin.",
                )

                current.state is SearchState.NothingFound -> FlowEmptyState(
                    title = "\"${(current.state as SearchState.NothingFound).query}\" için bir şey bulunamadı",
                    subtitle = if (current.index.partial) {
                        // Kısmi indekste "yok" demek, olmadığını **bilmediğimiz** bir şeyi söylemek olurdu.
                        "Liste henüz tamamlanmadı; sonradan eklenen videolar burada görünmeyebilir."
                    } else {
                        "Başka bir kelime dene."
                    },
                )

                else -> {
                    val videos = (current.state as SearchState.Results).videos
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 8.dp),
                    ) {
                        items(videos, key = { it.videoId.value }) { video ->
                            SearchVideoCard(
                                video = video,
                                channelName = container.channelName(video.channelId),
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
 */
@Composable
private fun IndexNote(digest: IndexDigest?, searching: Boolean) {
    val base = "Arama yalnızca cihazdaki listeyi tarar"
    val note = buildString {
        append(base)
        if (digest?.partial == true) append("$DOT indeks henüz tamamlanmadı")
    }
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
            maxLines = 1,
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
