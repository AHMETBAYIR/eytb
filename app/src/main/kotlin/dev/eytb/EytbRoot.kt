package dev.eytb

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.eytb.gate.VideoSummary
import dev.eytb.gate.chronological
import dev.eytb.gate.feedSections
import dev.eytb.gate.uploadedAtText
import dev.eytb.playback.ContinueWatchingRule
import dev.eytb.playback.PlaybackRuntime
import dev.eytb.playback.WatchRow
import dev.eytb.policy.DenyReason
import dev.eytb.ui.flow.ui.components.rememberFeedGridLayout
import dev.eytb.ui.flow.ui.screens.channel.ChannelScreenTab
import dev.eytb.ui.flow.ui.components.shared.FlowNewItemsButton
import dev.eytb.ui.flow.ui.components.shared.FlowSpinner
import dev.eytb.ui.flow.ui.components.shared.animateMediaListItem
import dev.eytb.ui.flow.ui.components.shared.card.MediaVideoCard
import dev.eytb.ui.flow.ui.components.shared.quickactions.QuickActionsHost
import dev.eytb.ui.flow.ui.components.shared.quickactions.VideoQuickActionsBottomSheet
import dev.eytb.ui.flow.ui.components.shared.quickactions.VideoQuickActionsState
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "EytbUi"

/*
 * **Izgara sütun sayısı** (ticket 34) artık **ölçülen genişlikten** türetiliyor: kural tek
 * yerde, `ui/flow/ui/components/FeedGridLayout.kt` (`feedGridLayoutFor`, Flow kopyası). Sabit
 * iki sütun (ticket 17) kalktı: dikeyde tek sütun — yani mevcut liste —, yatayda (ya da geniş
 * pencerede) sığdığı kadar sütun, en fazla üç. Sabit bir `GRID_COLUMNS` **yok**: olsaydı
 * katlanabilir ve çoklu pencere yanlış davranırdı.
 */

/**
 * Feed sayfasının kanal başına istediği video sayısı — tek yerde (ticket 13).
 *
 * Debug köprüsünün `feed` op'u da aynı sayıyı okuyor: ayrı bir sabit, ekrandaki sayı ile
 * köprüdeki sayının ayrışması demek olurdu.
 */
internal const val FEED_PAGE_SIZE = 25

/**
 * Tek etkinlik, **beş sekme** ve üç kapı durağı. Navigasyon kütüphanesi yok; rotalar
 * burada açıkça yazılı.
 *
 * Sıra bilinçli:
 * 1. **İlk çalıştırma** — yalnızca `setup_done` false iken.
 * 2. **Kilitli** — `setup_done` var ama PIN kaydı okunamıyor (fail-closed).
 * 3. **Çocuk modu** — soğuk açılışın her zaman düştüğü yer: `Screen.Tab(Watch)`.
 * 4. **Kapı → Ebeveyn modu** — PIN ile.
 *
 * Soğuk açılış **her zaman** çocuk modudur: ebeveyn modunun açık olup olmadığı bellekte
 * durur ([ParentSession]), diske yazılmaz.
 *
 * ## Sekme yığını
 *
 * Her sekme kendi kökünü taşır (`Screen.Tab(tab)`); bir sekmenin **iç** sayfası ayrı bir
 * duraktır (`Screen.ChannelVideos`). Alt çubuk her durakta görünür, yani çocuk hiçbir
 * ekranda "kilitli" kalmaz — bu, kiosk yasağının (`AGENTS.md`) arayüz karşılığı.
 * Sekmeye dokunmak o sekmenin köküne döner (LibreTube'ın `popUpTo(start)` davranışı,
 * `MainActivity.kt:195-231`).
 */
private sealed interface Screen {
    /** Bir sekmenin kökü. */
    data class Tab(val tab: EytbTab) : Screen

    /** Kanallar sekmesinin iç sayfası: bir kanalın videoları + sekmeleri. */
    data class ChannelVideos(
        val channelId: String,
        val channelName: String,
        /** Geri dönüşte açılacak sekme: liste detayından dönüş **aynı** sekmeye düşsün. */
        val tab: ChannelScreenTab = ChannelScreenTab.Videos,
    ) : Screen

    /**
     * Bir **kanal listesi**nin detayı (ticket 36) — kanal sayfasının "Oynatma listeleri"
     * sekmesinden açılır.
     *
     * Yerel `Screen.PlaylistDetail`'ten ayrı bir durak: o çocuğun **kendi** listesi
     * (`:lists`, ticket 21), bu ise YouTube'daki bir **içerik** listesi. İkisi
     * karıştırılmamalı (ticket 36 tablosu): yerel liste düzenlenir, kanal listesi yalnız
     * izlenir ve her öğesi oynatma anında kapıdan geçer (ADR-0007).
     */
    data class ChannelPlaylist(
        val channelId: String,
        val channelName: String,
        val playlistId: String,
        val playlistName: String,
        /**
         * Kaydın bildirdiği öğe sayısı (`null` = bilinmiyor).
         *
         * "Liste boş" ile "liste **dolu ama izinli video yok**" ayrımı bu sayıya dayanıyor
         * (`:lists/SavedChannelPlaylist.savedPlaylistEmptiness`): kanal allowlist'ten
         * çıktığında liste boşalır ve arayüz tek satır açıklama yazar — sessiz boş ekran yok.
         */
        val expectedCount: Int? = null,
    ) : Screen

    /** Oynatıcı; [back] oynatıcıdan çıkınca dönülecek durak (feed ya da kanal sayfası). */
    data class Player(
        val videoId: String,
        val title: String,
        val back: Screen,
        /**
         * **Kuyruk** — yalnız kimlikler + başlangıç indeksi (ticket 21).
         *
         * `null` = tek video. Dolu olduğunda bile URL taşımaz: her kimlik sırası
         * geldiğinde serviste kapıdan (`ContentSource.streams`) yeniden geçer. Liste
         * "önceden onaylanmış" değildir (ADR-0001).
         */
        val queue: PlaylistQueue? = null,
    ) : Screen

    /** Bir liste detayı: `back` liste sekmesi (silme sonrası dönülecek durak). */
    data class PlaylistDetail(
        val playlistId: dev.eytb.lists.PlaylistId,
        val title: String,
    ) : Screen

    /**
     * **Profil seçimi** — açılışta (yalnız `profiles.size > 1` ise) ve uygulama içinde
     * üst bardaki göstergeden. Şifre yok (ADR-0006): bu bir yetki sorusu değil, "kim
     * izliyor" sorusu.
     */
    data object Profiles : Screen

    /** **Arama** (ticket 26) — sekme değil: İzle başlığındaki alandan açılan tam ekran. */
    data object Search : Screen

    /**
     * **İndirilenler** (ticket 27) — sekme değil (beş sekme sabit): İzle'nin başlığındaki
     * indirme simgesinden açılan tam ekran. Çocuğa **bir dokunuş** uzakta, çünkü indirdiği
     * videoyu izlemek meşru bir istek ve çevrimdışıyken tek yol bu sayfa.
     */
    data object Downloads : Screen

    data object Gate : Screen

    data object Parent : Screen
}

/** Oynatıcıya verilen kuyruk: **yalnız kimlik**. İzin/adres taşımaz. */
internal data class PlaylistQueue(val ids: List<String>, val startIndex: Int)

/**
 * Çocuğun görebildiği duraklar. **Kilit** (bütçe/pencere) yalnızca bunları kapatır;
 * ebeveyn durakları serbest kalır, yoksa süre uzatmanın tek yolu (PIN) kapanırdı.
 */
private val Screen.isChild: Boolean
    get() =
        this is Screen.Tab ||
            this is Screen.ChannelVideos ||
            this is Screen.ChannelPlaylist ||
            this is Screen.Player ||
            this is Screen.PlaylistDetail ||
            this is Screen.Search ||
            this is Screen.Downloads

@Composable
fun EytbRoot(container: AppContainer, onPinScreenVisible: (Boolean) -> Unit) {
    // Sürümü oku: PIN kurulumu da ayar yazımı da buradan görünür.
    container.revision
    val pinState = container.pinState()
    // Profil listesi sürümle birlikte tazelenir: ebeveyn profil eklediğinde başlık ve
    // sayı anında değişmeli.
    val profiles = container.profiles()

    var screen: Screen by remember { mutableStateOf<Screen>(Screen.Tab(EytbTab.Watch)) }

    // Açılış seçimi **süreç başına bir kez** ve yalnız birden fazla profil varsa.
    // `rememberSaveable`: döndürmede seçim ekranı geri gelmez; profil zaten diske yazıldı
    // (`active_profile`), burada tutulan şey yalnız "bu açılışta soruldu" bilgisi.
    var profileChosen by rememberSaveable(profiles.size) { mutableStateOf(false) }

    val pinVisible = when (pinState) {
        PinState.NeedsSetup, PinState.Broken -> true
        is PinState.Ready -> screen is Screen.Gate
    }
    LaunchedEffect(pinVisible) { onPinScreenVisible(pinVisible) }

    when (pinState) {
        PinState.NeedsSetup -> FirstRunScreen(container, onDone = { screen = Screen.Tab(EytbTab.Watch) })
        PinState.Broken -> FailClosedScreen()
        is PinState.Ready -> if (!profileChosen && profiles.size > 1) {
            ProfilePickerScreen(
                profiles = profiles,
                active = container.activeProfile().id,
                onPick = { id ->
                    container.switchProfile(id)
                    profileChosen = true
                },
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .systemBarsPadding(),
            )
        } else {
            ChildFlow(
                container = container,
                screen = screen,
                setScreen = { screen = it },
            )
        }
    }
}

@Composable
private fun ChildFlow(
    container: AppContainer,
    screen: Screen,
    setScreen: (Screen) -> Unit,
) {
    val session = container.session
    val unlocked = session.unlocked

    // Yeniden kilitlenme (arka plandan dönüş ya da "Kilitle") ebeveyn ekranını kapatır.
    // Doğrudan çocuk moduna düşmek yerine kapı gösteriliyor: çocuk, ebeveynin yarım
    // bıraktığı ekranın üstüne düşmesin.
    LaunchedEffect(unlocked) {
        if (!unlocked && screen is Screen.Parent) setScreen(Screen.Gate)
    }

    // **Uygulama kilidi**: bütçe bittiğinde ya da pencere kapandığında durdurulan şey
    // tek bir video değil uygulamanın kendisidir. Oynatma servisi zaten durduruldu
    // (`SessionSupervisor` → `PlaybackRuntime.requestStop`); burada çocuk ekranının
    // yerine kilit gelir. **Kiosk değil** (AGENTS.md): kilit yalnızca uygulamanın içinde,
    // sistem çubuğu, bildirim gölgesi ve ana ekran serbest kalır.
    val lock = container.lockReason

    if (lock != null && screen.isChild) {
        LockScreen(
            reason = lock,
            window = container.window(),
            // Ebeveyn modu **erişilebilir** olmalı: süreyi uzatmanın tek yolu PIN.
            onParent = { setScreen(Screen.Gate) },
        )
        return
    }

    /** Sekmeye dokunuş: `Ebeveyn` kapıya, gerisi o sekmenin köküne. */
    val selectTab: (EytbTab) -> Unit = { tab ->
        setScreen(if (tab == EytbTab.Parent) Screen.Gate else Screen.Tab(tab))
    }

    /** Bir videoyu aç: **tek** oynatma yolu ([Screen.Player] → `EytbPlayerScreen` → kapı). */
    val openPlayer: (VideoSummary, Screen) -> Unit = { video, from ->
        setScreen(Screen.Player(video.videoId.value, video.title, back = from))
    }

    // **Profil göstergesi**: üst bar tek yerde çizildiği için gösterge de tek yerden
    // veriliyor. Tek profilde `null` — gösterge yok, seçim ekranı yok (ADR-0006).
    val switcher = if (container.profiles().size > 1) {
        val active = container.activeProfile()
        ProfileChrome(
            name = active.name,
            position = active.position,
            count = container.profiles().size,
            onOpen = { setScreen(Screen.Profiles) },
        )
    } else {
        null
    }

    CompositionLocalProvider(LocalProfileChrome provides switcher) {
    when (val current = screen) {
        is Screen.Tab -> when (current.tab) {
            EytbTab.Watch -> ChildFeed(
                container = container,
                onOpen = { video -> openPlayer(video, current) },
                // Şeritten açılış da **aynı** oynatma durağına gider: depodan gelen alanlar
                // (başlık) yolu değiştirmez, oynatma yine `Screen.Player` → kapı.
                onOpenVideo = { videoId, title ->
                    setScreen(Screen.Player(videoId, title, back = current))
                },
                // "Kanala git" (ticket 31): menünün **yeni bir içerik yolu açmadığı** yer.
                // Hedef, Kanallar sekmesinin aynı iç sayfası; liste orada, her öğe sırası
                // geldiğinde `channelUploads` ile **kapıdan** yeniden okunuyor (ADR-0001).
                onOpenChannel = { video ->
                    setScreen(
                        Screen.ChannelVideos(
                            channelId = video.channelId.value,
                            channelName = container.channelName(video.channelId) ?: "Kanal",
                        ),
                    )
                },
                onOpenSearch = { setScreen(Screen.Search) },
                // **İndirilenler** (ticket 27): İzle başlığındaki simge, tek dokunuş.
                onOpenDownloads = { setScreen(Screen.Downloads) },
                onSelectTab = selectTab,
            )

            EytbTab.Channels -> ChannelsTab(
                container = container,
                onOpenChannel = { id, name ->
                    setScreen(Screen.ChannelVideos(id.value, name))
                },
                onSelectTab = selectTab,
            )

            EytbTab.History -> HistoryTab(
                container = container,
                // Satıra dokunmak **yeni bir oynatma yolu değil**: aynı `Screen.Player`
                // durağı, aynı kapı (`EytbPlayerScreen` → `Playback` → servis → `ContentSource`).
                onOpen = { videoId, title ->
                    setScreen(Screen.Player(videoId, title, back = current))
                },
                onSelectTab = selectTab,
            )

            EytbTab.Lists -> PlaylistsTab(
                container = container,
                onOpenPlaylist = { id, name ->
                    setScreen(Screen.PlaylistDetail(id, name))
                },
                // **Kanaldan kaydedilen** liste: yerel listenin detayı değil, kapıdan geçen
                // kanal listesi ekranı (ADR-0007). Kaynak kanal kimliği saklanıyor.
                onOpenChannelPlaylist = { saved ->
                    setScreen(
                        Screen.ChannelPlaylist(
                            channelId = saved.channelId.value,
                            channelName = saved.channelName,
                            playlistId = saved.playlistId,
                            playlistName = saved.name,
                            expectedCount = saved.videoCount,
                        ),
                    )
                },
                onSelectTab = selectTab,
            )

            // `Ebeveyn` buraya hiç düşmez: `selectTab` onu kapıya çeviriyor.
            EytbTab.Parent -> PinGateScreen(
                container = container,
                onUnlocked = { setScreen(Screen.Parent) },
                onCancel = { setScreen(Screen.Tab(EytbTab.Watch)) },
                onSelectTab = selectTab,
            )
        }

        is Screen.ChannelVideos -> ChannelVideosRoute(
            container = container,
            channelId = dev.eytb.policy.ChannelId(current.channelId),
            channelName = current.channelName,
            initialTab = current.tab,
            onBack = { setScreen(Screen.Tab(EytbTab.Channels)) },
            onSelectTab = selectTab,
            onOpenVideo = { video -> openPlayer(video, current) },
            // Liste **yeni bir oynatma yolu değil**: detay ekranı öğeleri yine kapıdan
            // (`playlistItems`) okuyor ve satıra dokunuş yine `Screen.Player` (ADR-0001).
            onOpenPlaylist = { playlist ->
                setScreen(
                    Screen.ChannelPlaylist(
                        channelId = current.channelId,
                        channelName = current.channelName,
                        playlistId = playlist.id,
                        playlistName = playlist.name,
                        expectedCount = playlist.videoCount,
                    ),
                )
            },
        )

        is Screen.ChannelPlaylist -> ChannelPlaylistRoute(
            container = container,
            playlistId = current.playlistId,
            playlistName = current.playlistName,
            channelName = current.channelName,
            expectedCount = current.expectedCount,
            // Geri: kanal sayfası, **listeler sekmesi** açık (kullanıcı yukarı değil yana çıkar).
            onBack = {
                setScreen(
                    Screen.ChannelVideos(
                        channelId = current.channelId,
                        channelName = current.channelName,
                        tab = ChannelScreenTab.Playlists,
                    ),
                )
            },
            onSelectTab = selectTab,
            onPlayQueue = { ids, startIndex, title ->
                // Kuyruk yalnız **kimlik** taşır; her öğe oynatılırken kapıdan yeniden geçer
                // (ADR-0007 + ADR-0001).
                val first = ids.getOrNull(startIndex) ?: return@ChannelPlaylistRoute
                setScreen(
                    Screen.Player(
                        videoId = first,
                        title = title,
                        back = current,
                        queue = PlaylistQueue(ids, startIndex),
                    ),
                )
            },
        )

        is Screen.Player -> EytbPlayerScreen(
            container = container,
            videoId = current.videoId,
            title = current.title,
            queue = current.queue,
            onBack = { setScreen(current.back) },
        )

        is Screen.PlaylistDetail -> PlaylistDetailRoute(
            container = container,
            playlistId = current.playlistId,
            fallbackTitle = current.title,
            onBack = { setScreen(Screen.Tab(EytbTab.Lists)) },
            onSelectTab = selectTab,
            onPlayQueue = { ids, startIndex, title ->
                // Kuyruk **yalnız kimlik** taşır; oynatma yolu değişmiyor: aynı
                // `Screen.Player` → `EytbPlayerScreen` → kapı. `back` liste detayı, yani
                // oynatıcıdan çıkınca listeye dönülüyor.
                val first = ids.getOrNull(startIndex) ?: return@PlaylistDetailRoute
                setScreen(
                    Screen.Player(
                        videoId = first,
                        title = title,
                        back = current,
                        queue = PlaylistQueue(ids, startIndex),
                    ),
                )
            },
        )

        // **Arama** (ticket 26). Oynatma yolu değişmiyor: satıra dokunmak yine
        // `Screen.Player` → kapı. Arama sonucu izin **değildir** (ADR-0001).
        Screen.Search -> EytbSearchScreen(
            container = container,
            onBack = { setScreen(Screen.Tab(EytbTab.Watch)) },
            onOpenVideo = { video ->
                setScreen(Screen.Player(video.videoId.value, video.title, back = Screen.Search))
            },
            onSelectTab = selectTab,
        )

        // **İndirilenler** (ticket 27). Oynatma yolu değişmiyor: satır yine `Screen.Player`
        // → kapı. Sayfa dosya yolu (URI) taşımıyor, yalnız video **kimliği**.
        Screen.Downloads -> DownloadsScreen(
            container = container,
            onOpen = { videoId, title ->
                setScreen(Screen.Player(videoId, title, back = Screen.Downloads))
            },
            onBack = { setScreen(Screen.Tab(EytbTab.Watch)) },
            onSelectTab = selectTab,
        )

        Screen.Gate -> PinGateScreen(
            container = container,
            onUnlocked = { setScreen(Screen.Parent) },
            onCancel = { setScreen(Screen.Tab(EytbTab.Watch)) },
            onSelectTab = selectTab,
        )

        Screen.Parent -> if (unlocked) {
            ParentScreen(
                container = container,
                onLock = {
                    // Önce rotayı çocuğa al, sonra kilitle: LaunchedEffect kapıya savurmasın.
                    setScreen(Screen.Tab(EytbTab.Watch))
                    session.lock()
                },
                onSelectTab = selectTab,
            )
        } else {
            PinGateScreen(
                container = container,
                onUnlocked = { },
                onCancel = { setScreen(Screen.Tab(EytbTab.Watch)) },
                onSelectTab = selectTab,
            )
        }

        // **Profil seçimi** (uygulama içi): şifre yok, geçiş anında etkili. Seçimden sonra
        // feed'e dönülüyor — oynatıcıda kalmak, eski profilin videosunu yeni profilin
        // süresiyle oynatmaya çalışmak olurdu (kapı reddederdi, ama kafa karıştırırdı).
        Screen.Profiles -> EytbScreenScaffold(
            title = "Profil",
            tab = EytbTab.Watch,
            onSelect = selectTab,
            onBack = { setScreen(Screen.Tab(EytbTab.Watch)) },
        ) {
            // Seçim sayfasında gösterge yok: göstergenin işi buraya getirmek, burada
            // tekrar etmesi gürültü olurdu.
            CompositionLocalProvider(LocalProfileChrome provides null) {
                ProfilePickerScreen(
                    profiles = container.profiles(),
                    active = container.activeProfile().id,
                    onPick = { id ->
                        container.switchProfile(id)
                        setScreen(Screen.Tab(EytbTab.Watch))
                    },
                )
            }
        }
    }
    }
}

// ---------------------------------------------------------------------------- feed

/**
 * **Çocuk modu** feed'i — **kanal allowlist**'teki kanalların son videoları.
 *
 * Video listesi kapıdan geçer ([AppContainer.content]); liste boşsa **neden** boş olduğu
 * yazılır. Dört ayrı durum, dört ayrı metin: kanal yok, ret gerekçesi var, ağ hatası,
 * gerçekten video yok. "Boş liste" ile "izin yok" asla aynı görünmez.
 *
 * Görsel dil üslup D: tam genişlikte 16:9 thumbnail (12 dp yan boşluk, 16 dp köşe),
 * iki satır başlık, `kanal`, süre rozeti ve izleme ilerlemesi — kart bileşeni Flow'dan
 * kopyalandı (`ui/flow/.../card/MediaVideoCard.kt`). Avatar ve görüntüleme yok.
 *
 * ## "Yeni videolar" bölümü (ticket 13)
 *
 * Liste **tek zaman eksenine** oturur (`chronological`) ve **son ziyaret** damgasına göre
 * bölünür (`feedSections`): son ziyaretten sonra yayınlananlar "Yeni videolar" başlığının
 * altında, geri kalanı "Önceki videolar" altında. Kural `:gate`'te, çünkü orada emülatörsüz
 * test ediliyor; burada yalnız çizim var. Yaş etiketi de tek yerden (`uploadedAtText`,
 * ticket 22) — "12 dk önce" metninin ikinci bir biçimi **yok**.
 */
@Composable
private fun ChildFeed(
    container: AppContainer,
    onOpenSearch: () -> Unit,
    /** **İndirilenler** (ticket 27): İzle başlığındaki simge. */
    onOpenDownloads: () -> Unit,
    onOpen: (VideoSummary) -> Unit,
    onOpenVideo: (videoId: String, title: String) -> Unit,
    /** "Kanala git" (ticket 31): aynı [Screen.ChannelVideos] durağı, kapıdan okunuyor. */
    onOpenChannel: (VideoSummary) -> Unit,
    onSelectTab: (EytbTab) -> Unit,
) {
    val revision = container.revision
    val channels = remember(revision) { container.allowlist() }

    // **Tekrar izle** satırları: süzme `AppContainer.continueWatching`'te (allowlist taze
    // okunur, tek filtre yolu). Sürüme bağlı `remember`: kanal çıkarılınca şerit aynı
    // karede yeniden çizilir — anahtarsız `remember` "anında görünmez"i bozan tuzaktır.
    var videos by remember { mutableStateOf<List<VideoSummary>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var denyReason by remember { mutableStateOf<DenyReason?>(null) }
    var loading by remember { mutableStateOf(false) }
    var refreshedAt by remember { mutableStateOf<Instant?>(null) }
    var offline by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val watchShelf = remember(revision, refresh) { container.continueWatching() }

    // "Listeye ekle" yüzeyi (ticket 21) — kart başına bir düğme, tek sayfa.
    var addToPlaylist by remember { mutableStateOf<VideoSummary?>(null) }

    // **Hızlı eylemler** (ticket 31): uzun basma menüsü, indirme popup'ı ve geri bildirim kabuğu.
    // Kabuk ekran başına **bir kez** kuruluyor (`QuickActionsHost` KDoc'u).
    var quickActionsFor by remember { mutableStateOf<VideoSummary?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val quickActions = remember(container) { VideoQuickActionsState(container) }
    // Titreşim **çağıranda**: menüyü açan tek yer burası, kart kendi haptiğini bilmiyor
    // (Flow'da da titreşim eylemde, kartta değil).
    val haptics = LocalHapticFeedback.current
    val longPress: (VideoSummary) -> Unit = { video ->
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        quickActionsFor = video
    }

    // **Son ziyaret** damgası (ticket 13). Oturum başında **bir kez** okunur ve bu
    // oturumun bölümlemesini belirler; yazılan yeni damga bir sonraki ziyaret içindir.
    // `remember` anahtarsız: `revision` ile bağlansaydı ebeveynin her ayar değişikliği
    // "yeni videolar" bölümünü yeniden doğururdu.
    val lastVisit = remember { container.lastFeedVisit() }

    // "Son güncelleme: 12 dk önce" yaşlanmalı: şerit 30 sn'de bir yeniden çiziliyor.
    // Saat **güvenilir** saatten (`container.now()`), cihaz saatinden değil — kanal
    // satırındaki yaş ile aynı çıpa (`ChannelsTab.rememberNow`).
    var now by remember { mutableStateOf(container.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            now = container.now()
        }
    }

    // **Tek** kaydırma durumu (ticket 34): dikeyde liste, yatayda ızgara ama ikisi de aynı
    // `LazyVerticalGrid`. `LazyColumn` ↔ ızgara değiştirmek konumu sıfırlardı; ayrıca
    // `rememberLazyGridState` kendi `Saver`'ıyla `rememberSaveable` tabanlı, yani döndürme
    // (ve `configChanges` sayesinde yeniden kurulmayan aktivite) konumu koruyor. Öğe
    // anahtarları video kimliği, dolayısıyla sütun sayısı değişince de aynı video tepede kalır.
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()

    // **Görünüm** (ticket 17 → ticket 34): `LIST` = genişliğe göre otomatik (dikeyde tek
    // sütun, yatayda 2–3), `GRID` = her genişlikte sabit iki sütun. Sütun sayısı burada
    // değil, ölçülen genişlikle birlikte `rememberFeedGridLayout`'ta hesaplanıyor.
    // `container.revision` bu bileşende okunduğu için ebeveyn düzeni değiştirdiği anda
    // yeniden çizilir.
    val feedLayout = container.feedLayout()

    // Tazeleme anahtarı **allowlist değeri**, `revision` değil (ticket 17 risk R1):
    // görünüm yazmaları da `revision`'ı artırıyor, ve `revision` anahtar olsaydı her tema/
    // thumbnail/veri tasarrufu değişikliği bir **ağ turu** demek olurdu — çevrimdışıyken
    // liste silinip "Ağ ya da kaynak hatası" yazardı. `channels` `remember(revision)`
    // içinden geliyor ama eşit listeler `equals` ile aynı sayılıyor: allowlist değişince
    // tazelenir, yalnız görünüm değişince tazelenmez.
    LaunchedEffect(channels, refresh) {
        error = null
        denyReason = null

        if (channels.isEmpty()) {
            videos = emptyList()
            return@LaunchedEffect
        }

        loading = true
        // Kanal başına ayrı: bir kanalın hatası diğerlerini düşürmesin.
        val fetched = withContext(Dispatchers.IO) {
            channels.map { channel ->
                channel to runCatching { container.content.latestUploads(channel, max = FEED_PAGE_SIZE) }
            }
        }
        val collected = fetched.flatMap { (_, result) -> result.getOrDefault(emptyList()) }
        val failures = fetched.mapNotNull { (_, result) -> result.exceptionOrNull() }

        if (collected.isEmpty()) {
            // Liste boş: gerekçeyi kapıdan sor, tahmin etme.
            denyReason = channels
                .mapNotNull { channel -> container.decisionFor(channel) as? dev.eytb.policy.PolicyDecision.Denied }
                .firstOrNull()
                ?.reason
            failures.firstOrNull()?.let {
                Log.e(TAG, "feed yüklenemedi", it)
                error = "${it.javaClass.simpleName}: ${it.message}"
            }
        }

        videos = collected
        // **Yaş yalnız başarılı turda tazelenir** (ticket 13): kısmi/başarısız turda
        // "son güncelleme az önce" demek, olmayan bir tazelemenin yaşını yazmak olurdu.
        // Son bilinen yaş korunur; `ChannelListStrip` ile aynı kural.
        if (failures.isEmpty()) refreshedAt = container.now()
        // "İnternet yok" iddiası için **bütün** kanallar ağ sınıfı hatayla düşmeli:
        // tek kanalın ayrıştırma hatası internetin yokluğu değildir (`looksOffline`).
        offline = failures.isNotEmpty() && failures.all(::looksOffline)
        loading = false
    }

    // Feed görüldü damgası — liste çizildiği an. Diske yazma IO'da: `commit()` fsync
    // yapar, arayüz thread'inde çağırmak kare düşürür (`ChannelsTab` anlık görüntüsü
    // aynı sebeple IO'da yazılıyor). Yazılan anın okunandan farklı olduğuna dikkat:
    // bölümleme `lastVisit` ile, sonraki ziyaret bu damgayla karşılaştırılır.
    LaunchedEffect(refresh, videos) {
        if (videos.isNullOrEmpty()) return@LaunchedEffect
        val stamp = container.now()
        withContext(Dispatchers.IO) { container.markFeedVisited(stamp) }
    }

    // Tek zaman ekseni + bölümleme (`:gate`, kural tek yerde). Yaş etiketi de tek yerde:
    // `uploadedAtText` (ticket 22) — burada ikinci bir "dk önce" biçimi yazılmıyor.
    val ordered = remember(videos) { chronological(videos.orEmpty()) }
    val sections = remember(ordered, lastVisit) { feedSections(ordered, lastVisit) }

    // **Hızlı eylemler menüsü** (ticket 31): ekran başına bir tane. İndirme isteği burada
    // isteğe dönüşmüyor — menü kapanıyor, popup'ı kabuk (`QuickActionsHost`) açıyor.
    quickActionsFor?.let { video ->
        VideoQuickActionsBottomSheet(
            video = video,
            channelName = container.channelName(video.channelId),
            state = quickActions,
            onDismiss = { quickActionsFor = null },
            // Kanalın kendi sayfası yok: hedef Kanallar sekmesinin **aynı** iç sayfası.
            onOpenChannel = {
                quickActionsFor = null
                onOpenChannel(video)
            },
        )
    }

    // Kabuk: indirme popup'ı + snackbar (geri bildirim). Bir kez, ekranın kabuğunda.
    QuickActionsHost(
        snackbarHostState = snackbar,
        container = container,
        state = quickActions,
        channelName = { video -> container.channelName(video.channelId) },
    )

    EytbScreenScaffold(
        title = "eytb",
        tab = EytbTab.Watch,
        onSelect = onSelectTab,
        actions = {
            // **İndirilenler** (ticket 27): tek dokunuş, çocuğun kendi indirmeleri.
            EytbDownloadsEntry(onClick = onOpenDownloads)
            // **Arama girişi** (ticket 26): sekme değil, başlıkta bir alan.
            EytbSearchEntry(onClick = onOpenSearch)
            // Kalan bütçe rozeti: kalıcı tek bilgi (spec §3).
            EytbBudgetChip(remainingMinutes = container.usageToday().remaining?.value)
        },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                FreshnessStrip(
                    channelCount = channels.size,
                    lastUpdated = refreshedAt,
                    now = now,
                    loading = loading,
                    offline = offline,
                    onRefresh = { refresh++ },
                )

                when {
                    loading && videos.isNullOrEmpty() -> Box(
                        modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) { CircularProgressIndicator() }

                    channels.isEmpty() -> EmptyState(
                        title = "Henüz kanal eklenmedi",
                        body = "Çocuk modunda hiçbir video görünmez. Ebeveyn modunu açıp " +
                            "izlenecek kanalları ekle.",
                        action = "Ebeveyn modu",
                        onAction = { onSelectTab(EytbTab.Parent) },
                    )

                    videos.isNullOrEmpty() -> EmptyState(
                        title = denyReason?.let { refusalText(it, container.window()) }
                            ?: "Gösterilecek video yok",
                        body = denyReason?.let {
                            "Kanal listede; izleme şu an kapalı. Pencere ve günlük süre " +
                                "ebeveyn modundan değiştirilir."
                        } ?: error?.let { "Ağ ya da kaynak hatası:\n$it" }
                            ?: "Kanalların son video listesi boş döndü.",
                        action = "Ebeveyn modu",
                        onAction = { onSelectTab(EytbTab.Parent) },
                    )

                    // Karışık gövde (şerit + başlıklar + kartlar) artık **tek** `LazyVerticalGrid`
                    // (ticket 34). "Yeni videolar" düğmesi aynı katmanda yüzüyor: kaydırmayla
                    // kaymıyor (Flow `HomeFeedBody`: aynı Box).
                    else -> BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        // Sütun sayısı **ölçülen genişlikten** (ticket 34), `Configuration
                        // .orientation`'dan değil: çoklu pencerede yarım ekran "yatay" olsa da dar
                        // kalır, katlanabilir cihazda pencere genişliği açıyla değişir — ikisi de doğru
                        // davranır, çünkü buradaki sayı ızgaranın **kendi** genişliği. Kural tek
                        // yerde: `feedGridLayoutFor` (Flow kopyası).
                        val gridLayout = rememberFeedGridLayout(maxWidth = maxWidth, columnPreference = feedLayout)

                        // **Tek** kapsayıcı, tek `LazyGridState`: dikeyde `GridCells.Fixed(1)` =
                        // bugünkü liste, yatayda 2–3 sütun. Liste ayrı bir `LazyColumn` kalsaydı
                        // döndürme kaydırma konumunu sıfırlardı (iki ayrı durum nesnesi, iki ayrı
                        // öğe indeksi); tek ızgarada indeks aynı kalıyor ve `rememberSaveable`
                        // tabanlı saver konumu taşıyor.
                        LazyVerticalGrid(
                            state = gridState,
                            columns = gridLayout.cells,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding =
                                PaddingValues(
                                    start = gridLayout.contentPadding,
                                    end = gridLayout.contentPadding,
                                    bottom = 8.dp,
                                ),
                            verticalArrangement = Arrangement.spacedBy(gridLayout.rowSpacing),
                        ) {
                            // **Tekrar izle** — feed'in **üstünde**, ilk kartın üstünde (ticket 12).
                            // Tam genişlik (`maxLineSpan`): kaydırılabilir şerit bir hücreye
                            // sıkışmaz. Otomatik oynatmanın yerine geçen tek şey bu: geriye bakar,
                            // sıradaki videoyu üretmez (ADR-0001).
                            item(key = "continue-watching", span = { GridItemSpan(maxLineSpan) }) {
                                ContinueWatchingShelf(
                                    rows = watchShelf,
                                    channelName = { id -> container.channelName(id) },
                                    onOpen = onOpenVideo,
                                    onLongClick = { row -> longPress(row.toSummary()) },
                                )
                            }

                            // **Yeni videolar** bölümü (ticket 13). Grubu olmayan bir listeye başlık
                            // yazılmaz: tek bölümün etiketi gürültü olurdu. Başlıklar da tam
                            // genişlik, yani bölünme dikeyde ve yatayda **aynı** kalıyor.
                            if (sections.newVideos.isNotEmpty()) {
                                item(key = "section-new", span = { GridItemSpan(maxLineSpan) }) {
                                    FeedSectionHeader("Yeni videolar")
                                }
                                gridItems(sections.newVideos, key = { it.videoId.value }) { video ->
                                    FeedVideoCard(
                                        video = video,
                                        container = container,
                                        now = now,
                                        onOpen = onOpen,
                                        onAddToPlaylist = { addToPlaylist = it },
                                        onLongClick = { longPress(video) },
                                        // Hücre Flow'un otomatik alt sınırından darsa yoğun kart.
                                        dense = gridLayout.dense,
                                        modifier = animateMediaListItem(),
                                    )
                                }
                                if (sections.olderVideos.isNotEmpty()) {
                                    item(key = "section-old", span = { GridItemSpan(maxLineSpan) }) {
                                        FeedSectionHeader("Önceki videolar")
                                    }
                                }
                            }
                            gridItems(sections.olderVideos, key = { it.videoId.value }) { video ->
                                FeedVideoCard(
                                    video = video,
                                    container = container,
                                    now = now,
                                    onOpen = onOpen,
                                    onAddToPlaylist = { addToPlaylist = it },
                                    onLongClick = { longPress(video) },
                                    dense = gridLayout.dense,
                                    modifier = animateMediaListItem(),
                                )
                            }
                        }

                        // **"Yeni videolar (3)"** — NewPipe'ın `feed_new_items` düğmesinin karşılığı
                        // (ticket 13). Görünürlük tek kaynaktan: yeni öğe var **ve** liste başında
                        // değil. Liste zaten baştaysa düğme "gördüğün şeyin yerine git" derdi;
                        // başa dönüldüğü an kendiliğinden kaybolur (Flow'un yana kaydırıp kapatması
                        // bu yüzden kopyalanmadı). Izgarada da aynı düğme: iki düzen aynı davranışı
                        // paylaşır, ikinci bir "yeni öğe" yolu yok.
                        val firstVisible = gridState.firstVisibleItemIndex
                        FlowNewItemsButton(
                            visible = sections.newCount > 0 && firstVisible > 0,
                            label = "Yeni videolar (${sections.newCount})",
                            onClick = { scope.launch { gridState.animateScrollToItem(0) } },
                            modifier = Modifier.align(Alignment.TopCenter),
                        )
                    }
                }
            }
            SnackbarHost(
                hostState = snackbar,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    addToPlaylist?.let { video ->
        AddToPlaylistSheet(
            container = container,
            video = video,
            onDismiss = { addToPlaylist = null },
            onSelectTab = onSelectTab,
        )
    }
}

/**
 * Akış kartındaki "listeye ekle" düğmesi — 40 dp dokunma hedefi (kart içi, künye satırı
 * yüksekliğini büyütmesin), `contentDescription` ile.
 */
@Composable
private fun AddToPlaylistButton(onClick: () -> Unit) {
    Box(
        modifier =
            Modifier
                .size(40.dp)
                .clickable(onClick = onClick)
                .semantics { contentDescription = "Listeye ekle" },
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Icon(
            imageVector = dev.eytb.ui.flow.ui.components.shared.FlowGlyphs.PlaylistAdd,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Tek akış kartı — **iki bölümde de aynı** kart, tek yerde yazılı (ticket 13).
 *
 * `uploadedLabel` burada veriliyor: künye satırı `kanal · 2 gün önce` oluyor ve etiket
 * `:gate`'in `VideoSummary.uploadedAtText`'inden geliyor (ticket 22). Tarihi olmayan
 * videoda etiket `null` döner ve satır yalnız kanalı yazar — "bilinmiyor" yazılmaz.
 *
 * Oynatma yolu değişmiyor: dokunuş mevcut `Screen.Player` durağına gider (ADR-0001).
 *
 * `onLongClick` (ticket 31): uzun basma hızlı eylemler menüsünü açar; titreşim ve menü
 * durumu çağıranda (`ChildFeed`), kartta yalnız iletiliyor.
 *
 * `dense` artık çağrı yerinde uydurulmuyor (ticket 34): sütun kuralı hücre Flow'un otomatik
 * alt sınırından (`FeedCardMinWidth`) darsa yoğun kartı seçiyor. Yataydaki 2–3 sütun tam boy
 * kartla çizilir — kart küçülür ama yazı küçülmez, yoğunluk normal kalır.
 */
@Composable
private fun FeedVideoCard(
    video: VideoSummary,
    container: AppContainer,
    now: Instant,
    onOpen: (VideoSummary) -> Unit,
    onAddToPlaylist: (VideoSummary) -> Unit,
    onLongClick: () -> Unit,
    /** Yoğun kart mı? Karar `FeedGridLayout.dense`'ten geliyor; tek sütunda `false`. */
    dense: Boolean = false,
    /** Öğe animasyonu: `LazyGridItemScope.animateMediaListItem()` (ızgara da liste de aynı). */
    modifier: Modifier = Modifier,
) {
    MediaVideoCard(
        video = video,
        channelName = container.channelName(video.channelId),
        uploadedLabel = video.uploadedAtText(now),
        watchProgress = watchProgressOf(video),
        onClick = { onOpen(video) },
        contentDescription = accessibilityLabel(video, container),
        modifier = modifier,
        // **Listeye ekle** (ticket 21): künye satırının sağında, oynatmayı
        // başlatmadan. Tek yazma; oynatma yolu değişmiyor (ADR-0001).
        trailing = { AddToPlaylistButton(onClick = { onAddToPlaylist(video) }) },
        dense = dense,
        onLongClick = onLongClick,
    )
}

/**
 * Feed'in bölüm başlığı: "Yeni videolar" / "Önceki videolar".
 *
 * Ölçü `ContinueWatchingShelf`'in "Tekrar izle" başlığıyla aynı (`titleMedium` bold,
 * 12 dp yan boşluk): iki başlık aynı ekranda duruyor, farklı ağırlıkta olmaları bir hata
 * gibi okunurdu. Kart dokunma hedefleri büyütülmüyor (ürün kararı: normal yoğunluk).
 */
@Composable
private fun FeedSectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/**
 * **Tazelik şeridi** — "3 kanal · son güncelleme 12 dk önce". NewPipe'ın
 * `feed_oldest_subscription_update` şeridinin karşılığı; sağda "Yenile".
 *
 * Dört durumu tek satırda söylüyor (ticket 13):
 *
 * | Durum | Metin |
 * |---|---|
 * | taze | `3 kanal · son güncelleme az önce` |
 * | yenileniyor | aynı metin + **spinner**, sağda "Yükleniyor" |
 * | çevrimdışı | `3 kanal · çevrimdışı · son güncelleme 2 sa önce` |
 * | hiç başarılı tur yok | `3 kanal · çevrimdışı` (yaş uydurulmaz) |
 *
 * Yaş `:gate`'in `uploadedAtText`'inden geliyor (ticket 22) — kanal satırındaki "son video
 * 2 gün önce" ile **aynı** merdiven. Burada ikinci bir biçim yazılsaydı iki ekran aynı
 * soruya farklı cevap verirdi.
 *
 * **Trending/öneri yok** (ticket 13 son maddesi): şerit yalnız allowlist'in sayısını ve
 * kendi yenileme yaşını yazıyor; ikinci bir içerik kaynağı önermiyor.
 */
@Composable
private fun FreshnessStrip(
    channelCount: Int,
    lastUpdated: Instant?,
    now: Instant,
    loading: Boolean,
    offline: Boolean,
    onRefresh: () -> Unit,
) {
    val summary =
        buildString {
            append("${channelCount} kanal")
            if (offline) append("${DOT}çevrimdışı")
            uploadedAtText(lastUpdated, now)?.let { append("$DOT son güncelleme $it") }
        }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (loading) {
            FlowSpinner(
                modifier =
                    Modifier
                        .size(14.dp)
                        .semantics { contentDescription = "Yenileniyor" },
            )
        }
        Text(
            text = summary,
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

/**
 * "İnternet yok" iddiasının ön koşulu: hata **ağ sınıfı** mı?
 *
 * `:app` extractor tiplerini görmediği için `IOException` ailesiyle sınırlı bir ayrım
 * yapılıyor: `UnknownHostException`, `ConnectException`, `SocketTimeoutException` hep
 * `IOException`'dır; ayrıştırma hataları değildir (`ParsingException` → `ExtractionException`).
 * Tek kanalın ayrıştırma hatası yüzünden şeridin "çevrimdışı" demesi, ebeveyne olmayan bir
 * sorunu göstermek olurdu.
 */
private fun looksOffline(error: Throwable): Boolean =
    error is java.io.IOException ||
        error is java.net.UnknownHostException ||
        error is java.net.ConnectException ||
        error is java.net.SocketTimeoutException

/**
 * İzleme ilerlemesi oynatma katmanının **kalıcı** devam konumundan gelir (ticket 12).
 *
 * Kanal sayfası da aynı yardımcıyı kullanıyor: iki ekranın aynı video için farklı bir
 * ilerleme çizmesi, "yerimi kaybettim" hissinin en kolay sebebi olurdu.
 *
 * Bant artık **şeritle aynı** kural ([ContinueWatchingRule], %3–%90). Önce %1–%97 idi:
 * iki ekranın aynı video için farklı şey söylemesi tek kuralın kopyalanmış olduğunu
 * gösteriyordu; kural tek yerde duruyor.
 *
 * Okuma **bellekten** ([dev.eytb.playback.WatchStore]): buradan diske gidilseydi her
 * kaydırma bir SQLite sorgusu olurdu (ticket 12 risk 2).
 */
internal fun watchProgressOf(video: VideoSummary): Float? =
    watchProgressOf(video.videoId, video.durationSeconds)

/**
 * "Kaldığın yerden" satırını hızlı eylemler menüsünün konusuna çevirir (ticket 31).
 *
 * Menü bir [VideoSummary] istiyor; şerit satırı [WatchRow]. Alanlar **satırdan** geliyor,
 * uydurulmuyor: `durationMs` → saniye (tek dönüşüm), thumbnail Flow'un aynı türetmesiyle
 * ([watchThumbnailUrl]). `uploadedAt` taşınmıyor (satırda yok) ve `isShort` **bilinmiyor**
 * (`null`) — "sıfır uydurma" kuralı.
 *
 * Bu dönüşüm **içerik yolu açmıyor**: menüdeki hiçbir eylem bu özetle video oynatmıyor;
 * oynatma hâlâ `Screen.Player` → kapı (ADR-0001).
 */
private fun WatchRow.toSummary(): VideoSummary =
    VideoSummary(
        videoId = video,
        channelId = channel,
        title = title,
        durationSeconds = (durationMs / 1000L).coerceAtLeast(0L),
        thumbnailUrl = watchThumbnailUrl(video.value),
        isShort = null,
    )

/**
 * Aynı kural, liste satırları için: bir [dev.eytb.lists.PlaylistItem] künyesi `VideoSummary`
 * değil, ama ilerleme bandının tek kaynağı [PlaybackRuntime.watch] — iki ayrı biçim
 * yazılsaydı biri diğerinden sapardı (feed / geçmiş / kanal / liste aynı bandı çizer).
 */
internal fun watchProgressOf(videoId: dev.eytb.policy.VideoId, durationSeconds: Long): Float? {
    if (durationSeconds <= 0L) return null
    val durationMs = durationSeconds * 1000L
    val position = PlaybackRuntime.watch.positionOf(videoId)
    if (position <= 0L) return null
    if (!ContinueWatchingRule.canContinue(position, durationMs)) return null
    return position.toFloat() / durationMs.toFloat()
}

/** Süre rozeti de `contentDescription`'a dahil (spec §7): "Me at the zoo, 19 saniye". */
private fun accessibilityLabel(video: VideoSummary, container: AppContainer): String {
    val channel = container.channelName(video.channelId)
    return listOfNotNull(
        video.title,
        channel,
        formatDuration(video.durationSeconds).takeUnless { it == "--:--" },
    ).joinToString(", ")
}

@Composable
private fun EmptyState(
    title: String,
    body: String,
    action: String?,
    onAction: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (action != null) OutlinedButton(onClick = onAction) { Text(action) }
    }
}

// ---------------------------------------------------------------------------- kilit

/**
 * **Uygulama kilidi** — bütçe bittiğinde ya da pencere kapandığında tam ekran.
 *
 * Tasarım kuralı (`docs/design/v1-screens.md` §4): azarlamayan, **tek cümle**, gerekçeli.
 * Ses yok, kırmızı yok, ikon yok, **etiket yok** — kartın içinde yalnız "ne oldu + ne zaman
 * devam eder" cümlesi ve **tek** düğme var (ticket 14 maddesi birebir okunuyor).
 *
 * Tek ek eylem **ebeveyn modu**: süreyi uzatmanın tek yolu PIN'dir; "devam et" gibi kimlik
 * doğrulamasız bir kısayol **bilinçli olarak yok** (Flow'un `TimesUpScreen`'inde var, bizde
 * bir hata olurdu).
 *
 * Kiosk değil: bu bir Compose ekranı, sistem kilidi değil. Geri tuşu burada bir `BackHandler`
 * ile yutulmuyor — tuş uygulamadan çıkar, ama kilidi **açmaz**: gerekçe politikadan geliyor
 * (`SessionSupervisor` → `AppContainer.lockReason`), bir ekran bayrağından değil. Uygulama
 * yeniden açıldığında kilit yerinde durur (cihaz kanıtı: `reports/ticket-14/`).
 */
@Composable
private fun LockScreen(
    reason: DenyReason,
    window: dev.eytb.policy.Window?,
    onParent: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .systemBarsPadding()
                .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EytbCard {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = refusalText(reason, window),
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
                OutlinedButton(onClick = onParent) { Text("Ebeveyn modu") }
            }
        }
    }
}
