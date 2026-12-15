package dev.eytb

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.eytb.gate.ChannelPlaylist
import dev.eytb.gate.ContentDenied
import dev.eytb.gate.VideoSummary
import dev.eytb.gate.uploadedAtText
import dev.eytb.policy.ChannelId
import dev.eytb.policy.LogRef
import dev.eytb.ui.flow.ui.components.channel.ChannelRow
import dev.eytb.ui.flow.ui.components.shared.FlowEmptyState
import dev.eytb.ui.flow.ui.components.shared.animateMediaListItem
import dev.eytb.ui.flow.ui.components.shared.FlowLoadingIndicator
import dev.eytb.ui.flow.ui.components.shared.card.cardCaption
import dev.eytb.ui.flow.ui.screens.channel.ChannelScreen
import dev.eytb.ui.flow.ui.screens.channel.ChannelScreenTab
import dev.eytb.ui.flow.ui.screens.channel.ChannelTabController
import dev.eytb.ui.flow.ui.screens.channel.ChannelUiState
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private const val TAG = "EytbChannels"

/**
 * RSS akışı yoksa extractor yedeğinde istenen üst sınır: son videonun **anı** yeter
 * (tarih + künye ondan türüyor).
 */
private const val LATEST_PROBE_MAX = 1

/**
 * Tazelemede **aynı anda** kaç kanal sorgulanacak (ticket 42).
 *
 * Seri döngü, `n` kanalda `n × RTT` demekti: 3 kanal = 3 ağ turu, bir kanalın yavaşlığı
 * diğerlerinin verisini geciktiriyordu. Üst sınır var çünkü allowlist büyüdüğünde sınırsız
 * `async` YouTube'a istek yağmuru olurdu (ve cihazda soket/ısı maliyeti).
 */
private const val PROBE_CONCURRENCY = 3

/**
 * **Kanallar sekmesi** — kanal allowlist'i, satır satır.
 *
 * ## Veri yolu (ADR-0001)
 *
 * Liste **tek kaynaktan** okunur: [AppContainer.allowlist] (yani `ParentStore`). Kanalın
 * son videosu (tazelik) **önce RSS akışından** okunur (`AppContainer.channelFeedSource`,
 * tek GET, ~5 KB, extractor yok); akış yoksa/boşsa `AppContainer.content.latestUploads`
 * yedeğine düşülür — o da [dev.eytb.gate.GatedContentSource] üzerinden geçer. Kanal
 * sayfası `AppContainer.content.channelUploads` ile gelir (yine kapıdan). Bu dosya **yeni
 * bir içerik yolu açmıyor**: RSS yalnız "son video anı" sinyali, video/akış taşımaz ve
 * yalnız allowlist'teki kanallar için çağrılır; kart dokunuşu mevcut oynatıcıya
 * (`Screen.Player` → `EytbPlayerScreen` → kapı) gidiyor.
 *
 * ## Kanal çıkarılınca liste anında güncellenir
 *
 * `revision` okunuyor: ebeveyn bir kanalı çıkarınca `AppContainer.removeChannel` onu
 * artırır, `remember(revision)` + `LaunchedEffect(revision)` yeniden çalışır.
 *
 * ## Çevrimdışı
 *
 * İki katman: (1) satırlar önce [ChannelSnapshotStore]'daki **son bilinen anlık
 * görüntüden** çizilir, yani liste ağ olmadan da doludur; (2) tazeleme başarısız olursa
 * listenin üstüne tek satırlık uyarı düşer, liste **kaybolmaz**. Kanal sayfası ise ağ
 * hatasında çökmez: tek satır hata + "Yeniden dene" (`ChannelPageState`).
 *
 * ## Satırdaki sayılar
 *
 * Ad, "son video 2 gün önce" ve "bugün 45 dk". **Abone sayısı ve görüntüleme yok** (ürün
 * kararı, `docs/design/v1-screens.md` §D). Ticket 19'un istediği "o kanaldan izlenen video
 * sayısı" **yazılmıyor**: eytb'de kalıcı izleme geçmişi henüz yok (ticket 12/20), yani o
 * sayının gerçek bir kaynağı yok — olmayan bir sayıyı göstermek, projenin "uydurma veri
 * yazılmaz" kuralını (`VideoSummary.uploadedAt` KDoc'u) bozar. Onun yerine **defterde
 * gerçekten duran** kanal başına dakika gösteriliyor (`AppContainer.usageToday`).
 */
@Composable
internal fun ChannelsTab(
    container: AppContainer,
    onOpenChannel: (ChannelId, String) -> Unit,
    onSelectTab: (EytbTab) -> Unit,
    /** Kaydırma çıpası — çift panelde (ticket 58) üstte tutuluyor ki panel açılıp kapanınca korunsun. */
    listState: LazyListState = rememberLazyListState(),
    /** Çift panelde sağ panelin başlığı; `null` = tek panel (bugünkü düzen). */
    detailTitle: String? = null,
    /** Çift panelde geri: sağ paneldeki kanalı kapatır, listeyi bırakır. */
    onBack: () -> Unit = {},
    /** Çift panelde sağ panel — yoksa ekran bugünkü gibi tek panel çiziliyor. */
    detail: (@Composable () -> Unit)? = null,
) {
    val revision = container.revision
    val channels = remember(revision) { container.allowlist() }
    val now = rememberNow(container)

    var rows by remember { mutableStateOf<List<ChannelRowState>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var stale by remember { mutableStateOf(false) }
    var lastFetchedAt by remember { mutableStateOf<Instant?>(null) }
    var refresh by remember { mutableIntStateOf(0) }

    LaunchedEffect(revision, refresh) {
        // 1) Anında: son bilinen anlık görüntü. Ağ yoksa liste yine de dolu açılır.
        // Kullanım **bir kez** okunur: kanal başına `usageToday()` çağırmak her satır için
        // politika motoru + defter okuması demekti.
        val snapshotUsage = container.usageToday()
        rows = channels.map { id -> snapshotRow(container, id, snapshotUsage.perChannel[id]) }
        lastFetchedAt = channels.mapNotNull { container.channelSnapshots.fetchedAt(it) }.maxOrNull()
        stale = false

        if (channels.isEmpty()) {
            loading = false
            return@LaunchedEffect
        }

        loading = true
        // Kanal başına ayrı: bir kanalın hatası diğer satırları düşürmesin (feed ile aynı kural).
        // Anlık görüntü **IO thread'inde** yazılıyor: `commit()` fsync yapar, arayüz
        // thread'inde çağırmak kare düşürür.
        val fetchedAt = container.now()
        // **Sınırlı paralel** (ticket 42) — kanal başına ayrı: bir kanalın hatası diğer
        // satırları düşürmesin (feed ile aynı kural). Yalnız **ağ** kısmı paralel; disk
        // yazımı aşağıda tek sırada kalıyor.
        // Tazelik probu (ticket 25): önce RSS (tek GET, extractor yok), yoksa extractor
        // yedeği. Hangi kanala sorulacağı `channels` — yani allowlist — ile sınırlı.
        val probe =
            ChannelFreshnessProbe(
                feed = { id -> container.channelFeedSource.feed(id) },
                fallback = { id ->
                    container.content.latestUploads(id, max = LATEST_PROBE_MAX)
                        .firstOrNull()
                        ?.uploadedAt
                },
            )
        val fetched = withContext(Dispatchers.IO) {
            coroutineScope {
                val limit = Semaphore(PROBE_CONCURRENCY)
                channels
                    .map { id ->
                        async {
                            id to limit.withPermit { probe.probe(id) }
                        }
                    }
                    .awaitAll()
            }
        }

        // Anlık görüntü **tek sırada** yazılıyor: `commit()` fsync yapar ve iki kanalın
        // kaydı eşzamanlı yazılırsa dosya yarışı doğar. Ağ paralel, disk seri.
        // (`record()` IO thread'inde: arayüz thread'inde fsync kare düşürür.)
        withContext(Dispatchers.IO) {
            for ((id, result) in fetched) {
                result.onSuccess { lastVideoAt ->
                    container.channelSnapshots.record(
                        channel = id,
                        lastVideoAt = lastVideoAt,
                        fetchedAt = fetchedAt,
                    )
                }
            }
        }

        val fresh = LinkedHashMap<ChannelId, Instant?>()
        var failures = 0
        for ((id, result) in fetched) {
            if (result.isFailure) {
                failures++
                Log.w(TAG, "kanal tazelenemedi: ${LogRef.of(id.value)}", result.exceptionOrNull())
            }
            fresh[id] = result.getOrNull()
        }

        val usage = container.usageToday()
        rows = channels.map { id ->
            ChannelRowState(
                channelId = id,
                name = container.channelLabel(id),
                // Tazeleme başarısız olduysa **anlık görüntüye düşülür**: satır künyesini
                // kaybetmez, yalnızca "ne zaman görüldü" bilgisi eskide kalır.
                lastVideoAt = fresh[id] ?: container.channelSnapshots.lastVideoAt(id),
                watchedToday = usage.perChannel[id],
            )
        }
        lastFetchedAt = if (failures == 0) fetchedAt else lastFetchedAt
        stale = failures > 0
        loading = false
    }

    val budgetRemaining = container.usageToday().remaining?.value

    EytbScreenScaffold(
        title = detailTitle ?: "Kanallar",
        tab = EytbTab.Channels,
        onSelect = onSelectTab,
        // **Çift panelde geri** (ticket 58): sağ panelde bir kanal açıksa geri onu kapatıyor,
        // liste solda **yerinde** kalıyor (kaydırma çıpası üstte: `listState`).
        onBack = detailTitle?.let { onBack },
        actions = { EytbBudgetChip(remainingMinutes = budgetRemaining) },
        // Sağ panel (çift panelde): kanal sayfası, çerçevesiz.
        secondPane = detail,
        paneStartWidth = ChannelListPaneWidth,
    ) {
        ChannelsListContent(
            channels = channels,
            rows = rows,
            loading = loading,
            stale = stale,
            lastFetchedAt = lastFetchedAt,
            now = now,
            zone = container.clock.zone,
            listState = listState,
            // 240 dp'lik panelde "3 kanal · son güncelleme 12 dk önce" sığmıyor:
            // sayaç kalıyor, yaş metni düşüyor.
            compactStrip = detail != null,
            onRefresh = { refresh++ },
            onOpenChannel = onOpenChannel,
            onSelectTab = onSelectTab,
        )
    }
}

/**
 * Kanal listesinin **gövdesi** — çerçevesiz (ticket 58).
 *
 * Tek panelde ve çift panelin sol kolonunda **aynı** composable: yapı, anahtarlar ve satır
 * ritmi iki yerde ayrışmasın. Eşik altında (`<900 dp`) `detail` `null`, yani düğüm ağacı
 * bugünküyle aynı.
 */
@Composable
private fun ChannelsListContent(
    channels: List<ChannelId>,
    rows: List<ChannelRowState>,
    loading: Boolean,
    stale: Boolean,
    lastFetchedAt: Instant?,
    now: Instant,
    zone: ZoneId,
    listState: LazyListState,
    compactStrip: Boolean,
    onRefresh: () -> Unit,
    onOpenChannel: (ChannelId, String) -> Unit,
    onSelectTab: (EytbTab) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (channels.isNotEmpty()) {
            ChannelListStrip(
                channelCount = channels.size,
                stale = stale,
                lastFetchedAt = lastFetchedAt,
                now = now,
                loading = loading,
                compact = compactStrip,
                onRefresh = onRefresh,
            )
        }

        when {
            loading && rows.isEmpty() -> FlowLoadingIndicator()

            channels.isEmpty() -> FlowEmptyState(
                title = "Henüz kanal yok",
                subtitle = "Çocuk modunda hiçbir video görünmez. Ebeveyn modunu açıp " +
                    "izlenecek kanalları ekle.",
                action = {
                    OutlinedButton(onClick = { onSelectTab(EytbTab.Parent) }) {
                        Text("Ebeveyn modu")
                    }
                },
            )

            else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                items(rows, key = { it.channelId.value }) { row ->
                    ChannelRow(
                        name = row.name,
                        avatarUrl = null,
                        supportingText = supportingTextOf(row, now, zone),
                        onClick = { onOpenChannel(row.channelId, row.name) },
                        modifier = animateMediaListItem(),
                    )
                }
            }
        }
    }
}

/**
 * Listenin üst şeridi: "3 kanal · son güncelleme 12 dk önce" + "Yenile"; ağ yoksa
 * "son bilinen liste (çevrimdışı)" — ve yaş **korunur** (ticket 13 ile aynı kural).
 *
 * Yaş `:gate`'in `uploadedAtText`'inden (ticket 22): feed'in tazelik şeridi ile aynı
 * merdiven, aynı sözcükler. İki sekme aynı soruyu aynı kelimelerle cevaplasın.
 *
 * Uyarı metni **tek cümle** ve suçlayıcı değil (`docs/design/v1-screens.md` §0.2).
 */
@Composable
private fun ChannelListStrip(
    channelCount: Int,
    stale: Boolean,
    lastFetchedAt: Instant?,
    now: Instant,
    loading: Boolean,
    /** 240 dp'lik sol panelde yaş metni sığmıyor (ticket 58): sayaç + "Yenile" kalır. */
    compact: Boolean = false,
    onRefresh: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text =
                buildString {
                    append("$channelCount kanal")
                    if (stale) append("$DOT son bilinen liste (çevrimdışı)")
                    if (!compact) {
                        uploadedAtText(lastFetchedAt, now)?.let {
                            append("$DOT son güncelleme $it")
                        }
                    }
                },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onRefresh, enabled = !loading) {
            Text(if (loading) "Yükleniyor" else "Yenile")
        }
    }
}

/** Satır künyesi: "son video 2 gün önce · bugün 45 dk". Bilinmeyen parça yazılmaz. */
private fun supportingTextOf(row: ChannelRowState, now: Instant, zone: ZoneId): String? {
    val lastVideo = row.lastVideoAt?.let {
        "son video " + uploadedAtText(it, now, zone)
    }
    val watched = row.watchedToday?.value?.takeIf { it > 0L }?.let { "bugün $it dk" }
    return listOfNotNull(lastVideo, watched).joinToString(DOT).ifEmpty { null }
}

/** A snapshot-only row: everything the cache knows, no network. */
private fun snapshotRow(
    container: AppContainer,
    id: ChannelId,
    watchedToday: dev.eytb.policy.Minutes?,
): ChannelRowState =
    ChannelRowState(
        channelId = id,
        name = container.channelLabel(id),
        lastVideoAt = container.channelSnapshots.lastVideoAt(id),
        watchedToday = watchedToday,
    )

private data class ChannelRowState(
    val channelId: ChannelId,
    val name: String,
    val lastVideoAt: Instant?,
    val watchedToday: dev.eytb.policy.Minutes?,
)

// ---------------------------------------------------------------- kanal sayfası

/**
 * Kanal sayfası rotası — **Flow kopyası ekran** (`ChannelScreen`) + bizim veri bağlantısı.
 *
 * ## Neden burada, `ChannelScreen`'de değil
 *
 * Flow'un `ChannelScreen`'i `hiltViewModel()` ile VM'i kendisi kuruyor. eytb'de DI yok:
 * ekran **durumsuz** (girdi olarak durum + denetleyici alır), veri bağlantısı burada
 * kuruluyor. Böylece kopyalanan UI dosyaları `:app`'in konteynerini hiç görmüyor ve
 * test/önizleme için tek girdi kalıyor.
 *
 * ## Kapı (ADR-0001)
 *
 * Tüm okumalar `container.content` üzerinden: `channelUploads`, `channelPlaylists`,
 * `playlistItems`, `channelDetails` — hepsi `GatedContentSource`'tan geçiyor. Ekranın
 * elinde adres yok; karta dokunuş `Screen.Player` durağına gidiyor (aynı tek yol).
 *
 * ## Kanal allowlist'ten çıkınca
 *
 * `revision` okunuyor: ebeveyn kanalı çıkarınca `AppContainer.removeChannel` onu artırır.
 * `allowed` o an `false` olur ve sayfa **anında** kapanır (`onBack`) — "izni kalkan
 * içerik ekranda kalmasın" kuralının kanal sayfasındaki karşılığı.
 *
 * ## Çevrimdışı
 *
 * Denetleyici bir sekmeyi bir kez yüklediyse sonraki hata onu **silmez**: liste yerinde
 * kalır, üstüne tek satır uyarı düşer (`ChannelTabState.error` → `ChannelInlineWarning`).
 * Hiç yüklenemezse `ChannelRequestErrorState` + "Yeniden dene" — çökme yok.
 */
@Composable
internal fun ChannelVideosRoute(
    container: AppContainer,
    channelId: ChannelId,
    channelName: String,
    initialTab: ChannelScreenTab = ChannelScreenTab.Videos,
    onBack: () -> Unit,
    onSelectTab: (EytbTab) -> Unit,
    onOpenVideo: (VideoSummary) -> Unit,
    onOpenPlaylist: (ChannelPlaylist) -> Unit,
    /** Çift panelin sağ yarısında çiziliyor: kendi rayı/üst çubuğu yok (ticket 58). */
    embedded: Boolean = false,
) {
    val revision = container.revision
    val allowed = remember(channelId, revision) { container.allowlist().contains(channelId) }
    // Ad **canlı** okunuyor (ticket 71): ad sonradan gelirse (ticket 47 + `revision`) başlık
    // ve kart künyesi aynı karede tazelenir; gezinme anında yakalanmış ham kimlik ekranda kalmaz.
    val displayName =
        remember(revision, channelId) {
            channelDisplayName(container.channelName(channelId) ?: channelName, channelId.value)
        }
    LaunchedEffect(allowed) { if (!allowed) onBack() }

    val scope = rememberCoroutineScope()
    val now = rememberNow(container)
    var selectedTab by remember(channelId, initialTab) { mutableStateOf(initialTab) }

    // Yer imi durumu **tek** okuma: 9 liste satırı her karede depoyu ayrı ayrı sorgulamasın.
    // `revision` anahtarda: kaydet/kaldır ikonu aynı karede dönmeli.
    val savedPlaylistIds = remember(revision) {
        container.savedChannelPlaylists().map { it.playlistId }.toHashSet()
    }

    // Denetleyici **yalnız kanala** bağlı: yer imi kaydetmek `revision`'ı artırıyor, ama
    // sekme verisini yeniden yüklemek gereksiz bir istek olurdu (ve listeyi başa sarardı).
    // Allowlist'ten çıkışta sayfa zaten kapanıyor (`allowed`), yani eski izinle yüklenmiş
    // liste ekranda kalmıyor.
    val controller = remember(channelId) {
        ChannelTabController(
            channel = channelId,
            content = container.content,
            scope = scope,
            errorText = { error -> errorLine(container, error) },
        )
    }

    ChannelScreen(
        uiState = ChannelUiState(channelId = channelId, name = displayName, selectedTab = selectedTab),
        controller = controller,
        now = now,
        feedLayout = container.feedLayout(),
        onBack = onBack,
        onSelectTab = onSelectTab,
        onTabSelected = { tab -> selectedTab = tab },
        onRetryTab = { tab -> controller.retry(tab) },
        onOpenVideo = onOpenVideo,
        onOpenPlaylist = onOpenPlaylist,
        // Yer imi durumu `revision`'dan okunuyor: kaydet/kaldır aynı karede ikona yansımalı.
        isPlaylistSaved = { playlistId -> playlistId in savedPlaylistIds },
        onTogglePlaylistSave = { playlist ->
            container.toggleSavedChannelPlaylist(channelId, displayName, playlist)
        },
        watchProgress = { video -> watchProgressOf(video) },
        accessibilityLabel = { video ->
            // Kanaldaki kart da **aynı** üreticiden geçiyor (ticket 68): burada kanal adı
            // yoktu, feed'de tarih yoktu — aynı listede iki komşu kart farklı okunuyordu.
            cardCaption(
                title = video.title,
                channel = displayName,
                date = uploadedAtText(video.uploadedAt, now, container.clock.zone),
                duration = formatDuration(video.durationSeconds),
            )
        },
        embedded = embedded,
    )
}

/**
 * Hata metni — **tek cümle**, ham istisna metni yok (`docs/design/v1-screens.md` §4).
 *
 * Kapı reddi ayrı cümle: ret bir ağ hatası gibi görünmemeli (aynı ayrım oynatıcıda da var).
 */
private fun errorLine(container: AppContainer, error: Throwable): String =
    when (error) {
        is ContentDenied -> refusalText(error.reason, container.window())
        else -> "Kanal yüklenemedi. Bağlantını denetle."
    }

// --------------------------------------------------------------------- zaman

/**
 * "2 gün önce" çağrıldığı ana göre değişir: ekran açıkken metin yaşlanmalı, yoksa
 * "12 dk önce" yazısı bir saat sonra hâlâ "12 dk önce" der. 30 sn feed ile aynı ritim.
 */
@Composable
private fun rememberNow(container: AppContainer): Instant {
    var now by remember { mutableStateOf(container.now()) }
    LaunchedEffect(container) {
        while (true) {
            delay(30_000L)
            now = container.now()
        }
    }
    return now
}
