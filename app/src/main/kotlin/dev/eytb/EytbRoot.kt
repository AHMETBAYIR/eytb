package dev.eytb

import android.util.Log
import androidx.activity.compose.LocalActivity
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import dev.eytb.gate.uploadedAtText
import dev.eytb.playback.ContinueWatchingRule
import dev.eytb.playback.PlaybackRuntime
import dev.eytb.playback.WatchRow
import dev.eytb.policy.ChannelId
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
 * Tek etkinlik, **beş sekme** ve üç kapı durağı. Navigasyon kütüphanesi yok; rotalar
 * burada açıkça yazılı.
 *
 * Sıra bilinçli:
 * 1. **İlk çalıştırma** — PIN kaydı da `setup_done` işareti de yoksa (gerçekten kurulmamış).
 * 2. **Kilitli** — kayıt okunamıyor ya da bayrak var ama kayıt yok (fail-closed, parite #14).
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
internal sealed interface Screen {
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

    /**
     * **Tanıtımı yeniden gör** (ticket 53) — ebeveyn ekranındaki `Tanıtım` kartından açılır.
     *
     * Neden `PinState.NeedsSetup` dalı değil: ilk çalıştırmadaki tanıtım PIN kurulumunun
     * önünde ve bayrak `false` iken çiziliyor. Burada bayrak **zaten `true`** — yeniden açılış
     * onu yazmaz ([IntroOrigin]), PIN sormaz (oturum açık) ve çıkış PIN kurulumuna değil
     * [Screen.Parent]'a döner. Ekranların **ikinci kopyası yok**: aynı `IntroScreens`, tek
     * farklılık parametre.
     */
    data object Intro : Screen
}

/** Oynatıcıya verilen kuyruk: **yalnız kimlik**. İzin/adres taşımaz. */
internal data class PlaylistQueue(val ids: List<String>, val startIndex: Int)

/**
 * Çocuğun görebildiği duraklar. **Kilit** (bütçe/pencere) yalnızca bunları kapatır;
 * ebeveyn durakları serbest kalır, yoksa süre uzatmanın tek yolu (PIN) kapanırdı.
 */
/**
 * Durağın **ajan adı** — `op ui` çıktısındaki `screen` alanı (ticket 61).
 *
 * ASCII ve tek kelime: JSON'da Türkçe karakter bayt yer kaplar (1200 bayt bütçesi) ve ajan
 * bu alanı okumaz, karşılaştırır. `feed` adı ticket'taki örnekle aynı (`İzle`).
 */
internal fun Screen.probeName(): String =
    when (this) {
        is Screen.Tab ->
            when (tab) {
                EytbTab.Watch -> "feed"
                EytbTab.Channels -> "kanallar"
                EytbTab.History -> "gecmis"
                EytbTab.Lists -> "listeler"
                EytbTab.Parent -> "ebeveyn"
            }
        is Screen.ChannelVideos -> "kanal"
        is Screen.ChannelPlaylist -> "kanal-listesi"
        is Screen.Player -> "oynatici"
        is Screen.PlaylistDetail -> "liste"
        Screen.Profiles -> "profiller"
        Screen.Search -> "arama"
        Screen.Downloads -> "indirilenler"
        Screen.Gate -> "kapi"
        Screen.Parent -> "ebeveyn-panel"
        // İlk çalıştırmadaki tanıtımla **aynı ad**: ajan hangi tanıtımın çizildiğini addan
        // öğreniyor; ikinci bir ad uydurmak "bu başka bir ekran mı" sorusunu doğururdu.
        Screen.Intro -> "tanitim"
    }

/**
 * Kilit (bütçe/pencere) bu durakları kapatır.
 *
 * [Screen.Intro] **bilerek burada** (ticket 53): tanıtımı yeniden açmak bir ebeveyn yüzeyidir
 * ve kilitliyken [Screen.Gate] kazanır — kilit kararı tek yerden (`ChildFlow`), tanıtım bu
 * kararın dışında kalmaz.
 */
internal val Screen.isChild: Boolean
    get() =
        this is Screen.Tab ||
            this is Screen.ChannelVideos ||
            this is Screen.ChannelPlaylist ||
            this is Screen.Player ||
            this is Screen.PlaylistDetail ||
            this is Screen.Search ||
            this is Screen.Downloads ||
            this is Screen.Intro

/**
 * **Ebeveyn oturumunun açık kalabildiği rotalar** — yalnız ikisi: ebeveyn ekranı ve
 * ondan açılan tanıtım (ticket 53: geri dönüş PIN sormaz). Başka her rotaya geçiş oturumu
 * kilitler (`EytbRoot`'taki tek efekt).
 *
 * Neden kapalı liste: açık oturum ön plan süresini **saydırmıyor**
 * (`AppContainer.countsAsChildForeground`) ve `Ebeveyn` sekmesini PIN'siz bırakır.
 * Ebeveyn ekranındaki sekme başlığından `İzle`'ye basan bir veli kilitlemeyi atlayınca
 * çocuk bütçesiz izliyordu (kod denetimi bulgusu). `when` tam liste: yeni bir rota
 * sınıflandırılmadan derlenmez.
 */
internal val Screen.isParentRoute: Boolean
    get() =
        when (this) {
            is Screen.Parent, is Screen.Intro -> true
            is Screen.Tab,
            is Screen.ChannelVideos,
            is Screen.ChannelPlaylist,
            is Screen.Player,
            is Screen.PlaylistDetail,
            is Screen.Profiles,
            is Screen.Search,
            is Screen.Downloads,
            is Screen.Gate,
            -> false
        }

/**
 * **Geri hedefi — tek tablo.** Bir durağın geri tuşuyla döneceği yer.
 *
 * `null` = "daha geri gidilecek yer yok" — sekme kökü. Orada `EytbScreenScaffold` geri
 * dinleyicisi **kurmaz**, yani geri basışını sistem etkinliği bitirir (uygulamadan çıkış;
 * değişmedi).
 *
 * Tablo tek yerde: hedefi her ekranın içinde ayrı yazmak geri tuşunun ne yapacağını altı
 * yere dağıtıyordu. Arama (ticket 26) bu yüzden cihazda yanlış yere düşüyordu (2026-12-14)
 * ve tek bir test artık hepsini okuyor.
 */
internal fun backTarget(screen: Screen): Screen? =
    when (screen) {
        // **Arama** sekme değil, `İzle` başlığından açılıyor: geri feed'e döner.
        Screen.Search -> Screen.Tab(EytbTab.Watch)
        // **Tanıtımı yeniden gör** (ticket 53) veli ekranından açıldı: geri oraya döner,
        // PIN kurulumuna değil. Ön ekranda da dinleyici kurulur (`IntroScreens`), yani geri
        // basışı uygulamayı kapatmaz.
        Screen.Intro -> Screen.Parent
        Screen.Downloads -> Screen.Tab(EytbTab.Watch)
        Screen.Profiles -> Screen.Tab(EytbTab.Watch)
        is Screen.Player -> screen.back
        is Screen.PlaylistDetail -> Screen.Tab(EytbTab.Lists)
        is Screen.ChannelVideos -> Screen.Tab(EytbTab.Channels)
        // Kanal sayfası, **listeler sekmesi** açık: kullanıcı yukarı değil yana çıkar.
        is Screen.ChannelPlaylist ->
            Screen.ChannelVideos(
                channelId = screen.channelId,
                channelName = screen.channelName,
                tab = ChannelScreenTab.Playlists,
            )
        // Sekme kökü ve kapı: geri gidilecek iç sayfa yok.
        else -> null
    }

/**
 * **Kurulum bitince nereye** (ticket 52) — veli boş feed'e değil, kanal ekleyeceği yere insin.
 *
 * `Ebeveyn` sekmesinin kökü kapıdır (`PinGateScreen`): oturum kurulumda **açılmıyor**
 * (`PinHolder.completeSetup` yalnız kaydı ve varsayılan bütçe/pencereyi yazıyor), yani veli
 * demin belirlediği PIN'i bir kez daha girer — "PIN'siz ebeveyn modu yok" kuralı bozulmuyor.
 * `Screen.Parent` yazsaydık aynı kapı açılırdı ama **seçili sekme** `Ebeveyn` olmazdı; alt
 * çubukta nerede olduğunu görmek kurulumun son adımı.
 */
internal val AfterSetupScreen: Screen = Screen.Tab(EytbTab.Parent)

@Composable
fun EytbRoot(container: AppContainer, onPinScreenVisible: (Boolean) -> Unit) {
    // Sürümü oku: PIN kurulumu da ayar yazımı da buradan görünür.
    container.revision
    val pinState = container.pinState()
    // Profil listesi sürümle birlikte tazelenir: ebeveyn profil eklediğinde başlık ve
    // sayı anında değişmeli.
    val profiles = container.profiles()

    // **Durağın kendisi** de saklanıyor (denetim `lifecycle.md` #5): `configChanges`'te
    // listelenmeyen bir değişim (yazı boyutu, yoğunluk, dil) etkinliği yeniden kurarsa rota
    // `İzle`'ye sıfırlanıyordu — yeniden kurulum oynatıcıyı kompozisyondan çıkarıp sesi de
    // kesiyordu. Biçim ve sınır: `ScreenSaver.kt`.
    var screen: Screen by rememberSaveable(stateSaver = ScreenSaver) {
        mutableStateOf<Screen>(Screen.Tab(EytbTab.Watch))
    }

    // **Ajan kanalı** (ticket 61). Köprü "hangi ekrandayım" sorusunu buradan cevaplıyor,
    // yani ajanın ekrana bakıp tahmin etmesi gerekmiyor: durak **uygulamanın kendi**
    // `Screen` değeri. Etkinlik de buradan bağlanıyor (`LocalActivity`): semantik ağacı
    // okunacak pencere, o an çizilmiş olan penceredir. Release'te `UiSink` stub'dır.
    val activity = LocalActivity.current
    LaunchedEffect(activity) { if (activity != null) UiSink.attach(activity) }

    // **Akış oturumu** (denetim `feed-cards.md` #2): `Screen.Player` açılınca `ChildFeed`
    // kompozisyondan çıkıyor; veri ve kaydırma çıpası burada, yani **ekran geçişinin
    // üstünde** duruyor. Dönüşte liste yeniden çekilmiyor, başa da sarmıyor.
    // Anahtar **profil**: profil değişince geçmiş ve allowlist başka, oturum da yeni.
    val feedProfile = container.activeProfile().id
    val feed = remember(feedProfile) { FeedSession(lastVisit = container.lastFeedVisit()) }

    // Açılış seçimi **süreç başına bir kez** ve yalnız birden fazla profil varsa.
    // `rememberSaveable`: döndürmede seçim ekranı geri gelmez; profil zaten diske yazıldı
    // (`active_profile`), burada tutulan şey yalnız "bu açılışta soruldu" bilgisi.
    var profileChosen by rememberSaveable(profiles.size) { mutableStateOf(false) }

    // **Adı yazılan** durak, `screen`'den **daha geniş**: profil seçici, ilk kurulum ve
    // fail-closed kareleri `Screen` değeri taşımıyor ama ekranda görünen şey onlar. Ajan
    // "feed'deyim" sanıp profil seçicide dokunmasın diye ad tek yerde burada hesaplanıyor.
    val probeScreen =
        when (pinState) {
            // Tanıtım (ticket 52) ile PIN kurulumu ayrı kareler: ajan hangisinin çizildiğini
            // addan görsün, ekrana bakıp tahmin etmesin.
            PinState.NeedsSetup ->
                if (showsIntro(pinState, container.introSeen())) "tanitim" else "ilk-kurulum"
            PinState.Broken -> "kapali"
            is PinState.Ready ->
                if (!profileChosen && profiles.size > 1) "profiller" else screen.probeName()
        }
    LaunchedEffect(probeScreen) { UiSink.setScreen(probeScreen) }

    val pinVisible = when (pinState) {
        PinState.NeedsSetup, PinState.Broken -> true
        is PinState.Ready -> screen is Screen.Gate
    }
    LaunchedEffect(pinVisible) { onPinScreenVisible(pinVisible) }

    when (pinState) {
        // **Tanıtım** (ticket 52) PIN kurulumunun **önünde** ve yalnız bu dalda: o dalda çocuk
        // akışı, feed, allowlist yok — kuralı uygulayan bir kontrol değil, dalın kendisi
        // (`docs/research/onboarding-first-run.md` §3.1). `showsIntro` tek karar yeri; bayrak
        // `markIntroSeen()` ile yazılınca `bump()` aynı karede mevcut `FirstRunScreen`'e geçirir.
        PinState.NeedsSetup ->
            if (showsIntro(pinState, container.introSeen())) {
                IntroScreens(origin = IntroOrigin.FirstRun, onExit = container::markIntroSeen)
            } else {
                FirstRunScreen(container, onDone = { screen = AfterSetupScreen })
            }
        PinState.Broken -> FailClosedScreen(container)
        // Seçici ebeveyn rotasında **açılmaz**. Profil ekleyip silmek `profiles.size`'ı
        // değiştiriyor; `rememberSaveable(profiles.size)` bu nedenle seçimi sıfırlıyor ve
        // seçici, veliyi ekranının ortasında yarım kalan düzenlemelerinden koparıp açık
        // oturumun üstüne biniyordu (kod denetimi bulgusu). Yeni profil, veli bir çocuk
        // rotasına geçtiğinde sorulur.
        is PinState.Ready -> if (!profileChosen && profiles.size > 1 && !screen.isParentRoute) {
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
            // **Tek ölçüm** (ticket 58): pencere genişliği burada bir kez okunuyor. Çift panel
            // kararı ekranların **üstünde** verilmek zorunda — iki panel, iki ayrı `Screen`
            // durağının gövdesi yan yana çiziliyor. `EytbScreenScaffold` de bu sayıyı okuyor
            // (kendi ölçtüğünü değil): ray, ızgara ve çift panel aynı eşiğe bakıyor.
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalWindowWidth provides maxWidth) {
                    ChildFlow(
                        container = container,
                        feed = feed,
                        screen = screen,
                        setScreen = { screen = it },
                    )
                }
            }
        }
    }

    // **Günlük güncelleme popup'ı** (2026-12-16): günlük denetim yeni sürüm bulduysa kökün
    // üstünde modal dialog. `pendingUpdate` Compose durumudur; "Daha sonra" temizler.
    container.pendingUpdate?.let { info -> UpdatePromptDialog(container, info) }
}

@Composable
private fun ChildFlow(
    container: AppContainer,
    feed: FeedSession,
    screen: Screen,
    setScreen: (Screen) -> Unit,
) {
    val session = container.session
    val unlocked = session.unlocked
    val parentRoute = screen.isParentRoute

    // **Oturum tek yerden kilitlenir.** Ebeveyne ait olmayan her rotada oturum açık
    // kalamaz: ebeveyn ekranındaki sekme başlığından bir sekmeye basmak, kapıya gitmek —
    // hepsi buradan geçer. Açık kalan oturum ön plan süresini saydırmaz
    // (`countsAsChildForeground`) ve `Ebeveyn` sekmesini PIN'siz bırakırdı. Efekt bir kare
    // sonra oturur; bütçe tik'i saniyelik olduğundan en çok bir tik sayılmaz.
    //
    // Tersi: yeniden kilitlenme (arka plandan dönüş ya da "Kilitle") ebeveyn ekranını
    // kapatır. Doğrudan çocuk moduna düşmek yerine kapı gösteriliyor: çocuk, ebeveynin yarım
    // bıraktığı ekranın üstüne düşmesin.
    LaunchedEffect(unlocked, parentRoute) {
        if (unlocked && !parentRoute) session.lock()
        if (!unlocked && parentRoute) setScreen(Screen.Gate)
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

    // **Çift panel** (ticket 58). Karar burada, ekranların üstünde ve **tek** bir call
    // site'ta: panel açılıp kapanınca aynı `LazyListState` yeniden kullanılsın (geri dönüşte
    // liste başa sarmasın). Eşikler tek yerde: `EytbPaneScaffold.kt`
    // (`ChannelsTwoPaneLowerBound` 900 dp, `WidthClassExpandedLowerBound` 840 dp —
    // `docs/research/adaptive-tv.md` §2.3).
    val windowWidth = LocalWindowWidth.current
    val currentTab = (screen as? Screen.Tab)?.tab
    val wideChannels =
        channelsTwoPane(windowWidth) &&
            (screen is Screen.ChannelVideos || currentTab == EytbTab.Channels)
    val wideLists =
        listsTwoPane(windowWidth) &&
            (screen is Screen.PlaylistDetail || currentTab == EytbTab.Lists)
    // Kaydırma çıpası `ChildFlow`'da: panel kapanıp açılınca da, oynatıcıya gidip dönünce de
    // yaşıyor. Anahtar **sekme** (`paneScrollKey`), seçim değil: seçim anahtara girseydi her
    // detay açılışında yeni bir çıpa doğar, geri dönüşte liste başa sarardı. Eşik altında bu
    // iki state hiçbir şeyi değiştirmiyor (kullanılmıyorlar).
    val channelsPaneList =
        remember(paneScrollKey(EytbTab.Channels)) { androidx.compose.foundation.lazy.LazyListState() }
    val listsPaneList =
        remember(paneScrollKey(EytbTab.Lists)) { androidx.compose.foundation.lazy.LazyListState() }

    CompositionLocalProvider(LocalProfileChrome provides switcher) {
    if (wideChannels) {
        val selected = screen as? Screen.ChannelVideos
        ChannelsTab(
            container = container,
            onOpenChannel = { id, name -> setScreen(Screen.ChannelVideos(id.value, name)) },
            onSelectTab = selectTab,
            listState = channelsPaneList,
            detailTitle = selected?.channelName,
            onBack = { setScreen(Screen.Tab(EytbTab.Channels)) },
            detail = {
                if (selected == null) {
                    dev.eytb.ui.flow.ui.components.shared.FlowEmptyState(
                        title = "Kanal seç",
                        subtitle = "Soldan bir kanal seç; videoları hemen yanında açılsın.",
                    )
                } else {
                    // **Seçim anahtara giriyor** (iki panel düzeltmesi): sağ panel yerinden
                    // kalkmadan A'dan B'ye geçilir. `key` olmadan A'nın kaydırma konumu ve
                    // `remember` durumları B'ye taşınıyordu — cihazda ölçüldü: ikinci kanal
                    // sonsuz "yükleniyor"da kalıyordu (denetleyici yenileniyor, efekt yeniden
                    // koşmuyordu). Anahtarla sağ panel her seçimde sıfırdan kurulur.
                    androidx.compose.runtime.key(selected.channelId) {
                        ChannelVideosRoute(
                            container = container,
                            channelId = dev.eytb.policy.ChannelId(selected.channelId),
                            channelName = selected.channelName,
                            initialTab = selected.tab,
                            onBack = { setScreen(Screen.Tab(EytbTab.Channels)) },
                            onSelectTab = selectTab,
                            onOpenVideo = { video -> openPlayer(video, selected) },
                            onOpenPlaylist = { playlist ->
                                setScreen(
                                    Screen.ChannelPlaylist(
                                        channelId = selected.channelId,
                                        channelName = selected.channelName,
                                        playlistId = playlist.id,
                                        playlistName = playlist.name,
                                        expectedCount = playlist.videoCount,
                                    ),
                                )
                            },
                            embedded = true,
                        )
                    }
                }
            },
        )
    } else if (wideLists) {
        val selected = screen as? Screen.PlaylistDetail
        PlaylistsTab(
            container = container,
            onOpenPlaylist = { id, name -> setScreen(Screen.PlaylistDetail(id, name)) },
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
            listState = listsPaneList,
            detailTitle = selected?.title,
            onBack = { setScreen(Screen.Tab(EytbTab.Lists)) },
            detail = {
                if (selected == null) {
                    dev.eytb.ui.flow.ui.components.shared.FlowEmptyState(
                        title = "Liste seç",
                        subtitle = "Soldan bir liste seç; videoları burada, yanında görünsün.",
                    )
                } else {
                    // **Okuma ölçüsü**: sağ panel geniş ekranda 720 dp'yi geçmiyor (§T5).
                    // **Seçim anahtara giriyor** (Kanallar panelindeki gerekçeyle aynı):
                    // sağ panel yerinden kalkmadan A'dan B'ye geçilir; `key` olmadan A'nın
                    // kaydırma konumu ve `remember` durumları B'ye taşınırdı.
                    androidx.compose.runtime.key(selected.playlistId) {
                        ReadingMeasure {
                            PlaylistDetailRoute(
                                container = container,
                                playlistId = selected.playlistId,
                                fallbackTitle = selected.title,
                                onBack = { setScreen(Screen.Tab(EytbTab.Lists)) },
                                onSelectTab = selectTab,
                                onPlayQueue = { ids, startIndex, title ->
                                    val first = ids.getOrNull(startIndex) ?: return@PlaylistDetailRoute
                                    setScreen(
                                        Screen.Player(
                                            videoId = first,
                                            title = title,
                                            back = selected,
                                            queue = PlaylistQueue(ids, startIndex),
                                        ),
                                    )
                                },
                                embedded = true,
                            )
                        }
                    }
                }
            },
        )
    } else when (val current = screen) {
        is Screen.Tab -> when (current.tab) {
            EytbTab.Watch -> ChildFeed(
                container = container,
                feed = feed,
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
                            channelName =
                                channelDisplayName(
                                    container.channelName(video.channelId),
                                    video.channelId.value,
                                ),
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
            onBack = { backTarget(current)?.let(setScreen) },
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
            onBack = { backTarget(current)?.let(setScreen) },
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
            onBack = { backTarget(current)?.let(setScreen) },
        )

        is Screen.PlaylistDetail -> PlaylistDetailRoute(
            container = container,
            playlistId = current.playlistId,
            fallbackTitle = current.title,
            onBack = { backTarget(current)?.let(setScreen) },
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
            onBack = { backTarget(current)?.let(setScreen) },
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
            onBack = { backTarget(current)?.let(setScreen) },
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
                // **Tanıtımı yeniden gör** (ticket 53): bayrak yazılmaz, PIN sorulmaz
                // (oturum açık) ve çıkış buraya döner — `IntroOrigin.Replay`.
                onReopenIntro = { setScreen(Screen.Intro) },
            )
        } else {
            PinGateScreen(
                container = container,
                onUnlocked = { },
                onCancel = { setScreen(Screen.Tab(EytbTab.Watch)) },
                onSelectTab = selectTab,
            )
        }

        // **Yeniden açılan tanıtım** (ticket 53). Oturum kapalıysa çizilmez: kilit/kapı
        // kazanır, tanıtım PIN'siz açık bir yüzey olmaz.
        Screen.Intro -> if (unlocked) {
            IntroScreens(
                origin = IntroOrigin.Replay,
                onExit = { setScreen(Screen.Parent) },
            )
        } else {
            PinGateScreen(
                container = container,
                onUnlocked = { setScreen(Screen.Parent) },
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
            onBack = { backTarget(current)?.let(setScreen) },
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
 * **Çocuk modu** feed'i — **kanal allowlist**'teki kanalların videoları, sıralanmış.
 *
 * ## Kaynak yerel, ağ yok (ticket 35, ADR-0008)
 *
 * Liste **yerel indeksten** kuruluyor ([AppContainer.feedLanes] → `buildHomeFeedLanes` →
 * [dev.eytb.index.feed.OfflineRanker]). Bu bir kazanç, ödün değil: akış çevrimdışı
 * açılıyor, sıralama "ağdan gelen son 25" yerine cihazdaki havuzun tamamından yapılıyor.
 * Karşılığında akış **indeksin tazeliği** kadar taze: "Yenile" indeks turunu tetikliyor
 * (`IndexSweeper` → `GatedContentSource`, yani ağ yine tek kapıdan).
 *
 * ## Beş kural — `:data-index`'te, burada yalnız çizim
 *
 * Tazelik (1), yarıda kalanların ayrılması (2), kanal çeşitliliği (3), bitirilmişleri
 * geri çekme (4), taze kanal önyükleme (5): hepsi
 * [dev.eytb.index.feed.OfflineRanker] içinde, Android'siz ve ölçülebilir. Bu ekran
 * sıralamanın **ikinci bir kopyasını yazmıyor** — ADR-0001'in "tek yol" kuralının
 * sıralama tarafındaki karşılığı bu.
 *
 * Dört ayrı boş durum, dört ayrı metin: kanal yok, kanallar hazırlanıyor (indeks boş),
 * ret gerekçesi var (bütçe/pencere), gerçekten video yok. "Boş liste" ile "izin yok"
 * asla aynı görünmez.
 *
 * Görsel dil üslup D: tam genişlikte 16:9 thumbnail (12 dp yan boşluk, 16 dp köşe),
 * iki satır başlık, `kanal`, süre rozeti ve izleme ilerlemesi — kart bileşeni Flow'dan
 * kopyalandı (`ui/flow/.../card/MediaVideoCard.kt`). Avatar ve görüntüleme yok.
 *
 * ## "Yeni videolar" bölümü (ticket 13)
 *
 * Sıralı liste **son ziyaret** damgasına göre bölünür (`feedSections`, `:gate`): son
 * ziyaretten sonra yayınlananlar "Yeni videolar" başlığının altında, geri kalanı "Önceki
 * videolar" altında. `feedSections` **sırayı korur**, yani bölümleme sıralamayı ezmiyor —
 * "bitirilmiş video geri çekilir" kuralı kendi bölümü içinde de geçerli. Yaş etiketi tek
 * yerden (`uploadedAtText`, ticket 22) — "12 dk önce" metninin ikinci bir biçimi **yok**.
 */
/** Boş allowlist'te sıralayıcıyı çalıştırmadan kurulan boş bölmeler. */
private fun emptyLanes(): dev.eytb.index.feed.FeedLanes {
    val metrics = dev.eytb.index.feed.OfflineRanker()
        .rank(emptyList(), emptyList(), emptySet(), Instant.EPOCH)
        .metrics
    return dev.eytb.index.feed.FeedLanes(
        ranked = emptyList(),
        resume = emptyList(),
        channelNames = emptyMap(),
        metrics = metrics,
    )
}

/** Tek IO turunun fotoğrafı: bölmeler + tarama satırları + indeks sayacı. */
private class Loaded(
    val lanes: dev.eytb.index.feed.FeedLanes,
    val sweeps: List<dev.eytb.index.room.ChannelSweep>,
    val indexedVideos: Int,
)

@Composable
private fun ChildFeed(
    container: AppContainer,
    feed: FeedSession,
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
    // Kalan bütçe rozeti: kompozisyon başına **tek** `usageToday()` okuması.
    val budgetRemaining = container.usageToday().remaining?.value

    // **Tekrar izle** satırları: süzme `AppContainer.continueWatching`'te (allowlist taze
    // okunur, tek filtre yolu). Sürüme bağlı `remember`: kanal çıkarılınca şerit aynı
    // karede yeniden çizilir — anahtarsız `remember` "anında görünmez"i bozan tuzaktır.
    //
    // Şerit **hâlâ** ticket 12'nin `WatchRow` yolundan geliyor: sıralayıcı (kural 2) o
    // videoları ana sıradan çıkarır, ama şeridin kendisi ilerleme yüzdesini ve başlığı
    // satırdan çiziyor. İki yol, iki ayrı soru: "sırada ne var" ve "nerede kaldım".
    // **Akış durumu [feed]'te** (denetim `feed-cards.md` #2): `lanes`, `loading`, `error`,
    // `denyReason`, tarama satırları ve "Yenile" sayacı ekran geçişinin **üstünde** yaşıyor.
    // Burada `remember` olsalardı `Screen.Player` açılması hepsini siler, dönüşte liste hem
    // baştan çekilir hem başa sarardı. Tarama satırları + indeks sayacı: "kanallar
    // hazırlanıyor" ile "gösterilecek video yok" ayrımı (ticket 29, arama ekranıyla aynı).
    val watchShelf = remember(revision, feed.refresh) { container.continueWatching() }

    // **İndeks taraması** (ticket 29 → 35): akışın kaynağı artık yerel indeks, yani
    // "son güncelleme" ve "tarıyor" bilgisi de oradan. `sweepRevision` bir Compose durumu
    // (tarama bitince artıyor), dolayısıyla şerit kendiliğinden tazeleniyor.
    val sweepRevision = container.sweepRevision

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

    // **Son ziyaret** damgası artık [FeedSession]'da: bölümleme oturum boyunca sabit, ama
    // damga artık **ekran geçişinde de** kaybolmuyor (oynatıcıya gidip dönmek "yeni
    // videolar" bölümünü yeniden doğurmuyor).

    // **Kaydırma çıpası** ([FeedScroll]) kompozisyonun dışında yaşıyor: ızgara ondan
    // kuruluyor, dönüşte liste baştan başlamıyor (denetim `feed-cards.md` #2).
    //
    // **Tek** kaydırma durumu (ticket 34): dikeyde liste, yatayda ızgara ama ikisi de aynı
    // `LazyVerticalGrid`. `LazyColumn` ↔ ızgara değiştirmek konumu sıfırlardı. Öğe
    // anahtarları video kimliği, dolayısıyla sütun sayısı değişince de aynı video tepede kalır.
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = feed.scroll.initialIndex(),
        initialFirstVisibleItemScrollOffset = feed.scroll.initialOffset(),
    )
    // Çıpa **efektte** güncelleniyor, kompozisyonda değil (kopya: Flow `HomeFeedBody.kt:108-121`
    // `snapshotFlow`): kompozisyonda okumak her öğe geçişinde bütün feed'i yeniden çizerdi.
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
            .collect { (index, offset) -> feed.scroll.onScrolled(index, offset) }
    }
    // "Yeni videolar" düğmesi yalnız "başta mıyız" sorusunu soruyor: türetilmiş durum, yani
    // kaydırma feed gövdesini geçersizleştirmiyor (denetim `feed-cards.md` #5).
    val atTop by remember(gridState) { derivedStateOf { gridState.firstVisibleItemIndex == 0 } }
    val scope = rememberCoroutineScope()

    // **Görünüm** (ticket 17 → ticket 34): `LIST` = genişliğe göre otomatik (dikeyde tek
    // sütun, yatayda 2–3), `GRID` = her genişlikte sabit iki sütun. Sütun sayısı burada
    // değil, ölçülen genişlikle birlikte `rememberFeedGridLayout`'ta hesaplanıyor.
    // `container.revision` bu bileşende okunduğu için ebeveyn düzeni değiştirdiği anda
    // yeniden çizilir.
    val feedLayout = container.feedLayout()

    // Tazeleme anahtarı **allowlist değeri**, `revision` değil (ticket 17 risk R1):
    // görünüm yazmaları da `revision`'ı artırıyor, ve `revision` anahtar olsaydı her tema/
    // thumbnail/veri tasarrufu değişikliği bir **yeniden kurma** demek olurdu — ve anında
    // düşmesi gereken şey "kanal allowlist'ten çıktı"dır, görünüm değil. `channels`
    // `remember(revision)` içinden geliyor ama eşit listeler `equals` ile aynı sayılıyor:
    // allowlist değişince tazelenir, yalnız görünüm değişince tazelenmez.
    //
    // **Ağ yok** (ticket 35, ADR-0008): feed yerel indeksten kuruluyor. `refresh == 0`
    // (ekrana giriş) önbelleği kullanır, "Yenile" önbelleği **atlar** — yoksa düğme
    // hiçbir şey yapmıyormuş gibi görünürdü.
    //
    // **Aynı anahtar = yükleme yok** (denetim `feed-cards.md` #2): oynatıcıdan dönüş,
    // geri tuşu, sekme değişimi anahtarı değiştirmiyor; yani dönüşte kanal turu **yok**.
    val loadKey = feedLoadKey(channels, feed.refresh, sweepRevision)
    LaunchedEffect(loadKey) {
        if (!shouldReloadFeed(feed.loadedKey, loadKey)) return@LaunchedEffect

        feed.error = null
        feed.denyReason = null

        if (channels.isEmpty()) {
            feed.lanes = emptyLanes()
            feed.sweeps = emptyList()
            feed.indexedVideos = 0
            feed.loadedKey = loadKey
            return@LaunchedEffect
        }

        feed.loading = true
        // **Hepsi IO'da**: Room ana thread'de açılmaz (cihazda ölçüldü, `IndexSweepSection`
        // de bu yüzden `withContext(IO)` kullanıyor). Tek tur: bölmeler + tarama satırları
        // + indeks sayacı — üçü de aynı anın fotoğrafı.
        val built = withContext(Dispatchers.IO) {
            // İptal **yutulmaz**: `CancellationException` bir `Throwable` olduğu için
            // `runCatching` onu "feed kurulamadı" diye hataya çeviriyordu. Bugün görünür
            // etkisi yoktu (`withContext` dönüşünde iptal yeniden atılıyor) ama araya
            // konacak ilk `catch`/yazımla sessiz bir hataya dönüşürdü (`HomeFeedLoader.kt:418-422`).
            catchingCancellation {
                Loaded(
                    lanes = container.feedLanes(useCache = feed.refresh == 0),
                    sweeps = container.indexSweeps(),
                    indexedVideos = container.indexStatus().videoCount,
                )
            }
        }
        built.exceptionOrNull()?.let {
            Log.e(TAG, "feed kurulamadı", it)
            feed.error = "${it.javaClass.simpleName}: ${it.message}"
        }
        val result = built.getOrNull()
        feed.lanes = result?.lanes
        feed.sweeps = result?.sweeps.orEmpty()
        feed.indexedVideos = result?.indexedVideos ?: 0
        feed.loading = false
        // Hata da "yüklendi" sayılıyor: mesaj ekranda, tekrar denemek "Yenile" (anahtar
        // değişir). Aksi hâlde her yeniden kompozisyon aynı hatayı yeniden üretirdi.
        feed.loadedKey = loadKey

        // Liste boş: gerekçeyi **kapıdan** sor, tahmin etme (bütçe/pencere). İndeks
        // boşluğu ayrı bir durumdur ve "kanallar hazırlanıyor" diye yazılır.
        if (result != null && result.lanes.ranked.isEmpty()) {
            feed.denyReason = channels
                .mapNotNull { channel -> container.decisionFor(channel) as? dev.eytb.policy.PolicyDecision.Denied }
                .firstOrNull()
                ?.reason
            // İndeks hiç dolu değilse taramayı **başlat**: soğuk kurulumda akış ancak
            // böyle dolar. Zaten süren bir tarama varsa `IndexSweeper` ikincisini açmaz.
            if (result.indexedVideos == 0) container.startIndexing()
        }
    }

    // Feed görüldü damgası — liste çizildiği an. Diske yazma IO'da: `commit()` fsync
    // yapar, arayüz thread'inde çağırmak kare düşürür (`ChannelsTab` anlık görüntüsü
    // aynı sebeple IO'da yazılıyor). Yazılan anın okunandan farklı olduğuna dikkat:
    // bölümleme `feed.visitedAt` ile, sonraki ziyaret bu damgayla karşılaştırılır.
    LaunchedEffect(feed.refresh, feed.lanes) {
        if (feed.lanes?.ranked.isNullOrEmpty()) return@LaunchedEffect
        val stamp = container.now()
        withContext(Dispatchers.IO) { container.markFeedVisited(stamp) }
    }

    // Kanal adı **tek** yerden: bölmelerin tek turda çözdüğü ad, canlı depoyla yedek.
    val laneNames = remember(feed.lanes) { feed.lanes?.channelNames.orEmpty() }
    // Yedek **tek** yerden (ticket 71): ad yoksa `Kanal`, ham kimlik değil.
    val channelNameOf: (ChannelId) -> String = { id ->
        channelDisplayName(laneNames[id] ?: container.channelName(id), id.value)
    }

    // **Tazelik şeridi** (ticket 13 → 35): sayılar artık indeks taramasından geliyor,
    // çünkü akışın kaynağı yerel indeks. Yaş **epoch saniye** (`channel.last_refresh_at`)
    // — yazma tarafı da saniye (`IndexSweeper.nowSeconds`).
    val lastUpdated = remember(feed.sweeps) {
        feed.sweeps.mapNotNull { it.lastSweepAt }.maxOrNull()?.let { Instant.ofEpochSecond(it) }
    }
    // "Çevrimdışı" iddiası **yalnız** gösterilecek bir şey yokken ve indeks turu hata
    // verdiyse yazılıyor: akış yerelden kurulduğu için internetin yokluğu tek başına
    // akışı durdurmaz, ama ilk kurulumda durdurur. `looksOffline` burada kullanılamıyor:
    // tarama hatayı **metin** olarak saklıyor (`ChannelSweep.error`).
    val offline = feed.lanes?.ranked.isNullOrEmpty() && feed.sweeps.any { it.error != null }

    // **Gövde kararı tek saf fonksiyonda** (`feedFrame`, denetim `feed-cards.md` #1):
    // "henüz yüklenmedi" ile "boş" ayrı durumlar, bölümleme (ticket 13) sıralamanın
    // **üstüne** biniyor ve tekilleştirme çizimden **önce** yapılıyor (#15).
    val frame = feedFrame(
        videos = feed.lanes?.ranked,
        channels = channels,
        lastVisit = feed.visitedAt,
        error = feed.error,
        indexedVideos = feed.indexedVideos,
        offline = offline,
        lastUpdated = lastUpdated,
    )
    val sections = frame.sections

    // **Hızlı eylemler menüsü** (ticket 31): ekran başına bir tane. İndirme isteği burada
    // isteğe dönüşmüyor — menü kapanıyor, popup'ı kabuk (`QuickActionsHost`) açıyor.
    quickActionsFor?.let { video ->
        VideoQuickActionsBottomSheet(
            video = video,
            channelName = channelDisplayName(
                container.channelName(video.channelId),
                video.channelId.value,
            ),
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
        channelName = { video ->
            channelDisplayName(container.channelName(video.channelId), video.channelId.value)
        },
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
            EytbBudgetChip(remainingMinutes = budgetRemaining)
        },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                FreshnessStrip(
                    strip = frame.strip,
                    container = container,
                    loading = feed.loading,
                    onRefresh = {
                        // "Yenile" = **indeks turu** (ağ tek kapıdan, `IndexSweeper` →
                        // `GatedContentSource`). Akış kendini bu tur bitince tazeler
                        // (`sweepRevision`).
                        container.startIndexing(force = true)
                        feed.refresh++
                    },
                )

                when (frame.phase) {
                    // Henüz **denenmedi**: "video yok" demek yalan olurdu (denetim
                    // `feed-cards.md` #1). İlk kare bu dalda geçiyor.
                    FeedPhase.Loading -> Box(
                        modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) { CircularProgressIndicator() }

                    FeedPhase.NoChannels -> EmptyState(
                        title = "Henüz kanal eklenmedi",
                        body = "Çocuk modunda hiçbir video görünmez. Ebeveyn modunu açıp " +
                            "izlenecek kanalları ekle.",
                        action = "Ebeveyn modu",
                        onAction = { onSelectTab(EytbTab.Parent) },
                    )

                    // İndeks boş ama kanallar var: "gösterilecek video yok" **değil** —
                    // ilk tarama sürüyor (ticket 29'un ayrımı, arama ekranıyla aynı).
                    FeedPhase.Preparing -> EmptyState(
                        title = "Kanallar hazırlanıyor",
                        body = "İlk tarama sürüyor. Videolar indekslendikçe akışta görünecek.",
                        action = "Ebeveyn modu",
                        onAction = { onSelectTab(EytbTab.Parent) },
                    )

                    FeedPhase.Empty -> EmptyState(
                        title = feed.denyReason?.let { refusalText(it, container.window()) }
                            ?: "Gösterilecek video yok",
                        body = feed.denyReason?.let {
                            "Kanal listede; izleme şu an kapalı. Pencere ve günlük süre " +
                                "ebeveyn modundan değiştirilir."
                        } ?: feed.error?.let { "Akış kurulamadı:\n$it" }
                            ?: "Bu kanallarda indekslenmiş video yok.",
                        action = "Ebeveyn modu",
                        onAction = { onSelectTab(EytbTab.Parent) },
                    )

                    // Karışık gövde (şerit + başlıklar + kartlar) artık **tek** `LazyVerticalGrid`
                    // (ticket 34). "Yeni videolar" düğmesi aynı katmanda yüzüyor: kaydırmayla
                    // kaymıyor (Flow `HomeFeedBody`: aynı Box).
                    FeedPhase.Content -> BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        // Sütun sayısı **pencere** genişliğinden (ticket 34 → ticket 54), `Configuration
                        // .orientation`'dan değil: çoklu pencerede yarım ekran "yatay" olsa da dar
                        // kalır, katlanabilir cihazda pencere genişliği açıyla değişir. Ölçü **pencere**
                        // çünkü gezinme rayı da o sayıyla karar veriyor; rayın 80 dp'si ayrı geçiyor
                        // (`railWidth`) ve yalnız hücreyi daraltıyor — kendi ölçtüğü içerik genişliği
                        // 600 dp'de eşiğin altına düşüp tek sütuna geri çeviriyordu (§2.2, ticket 54).
                        // Kural tek yerde: `feedGridLayoutFor` (Flow kopyası).
                        val contentInsets = LocalContentInsets.current
                        val gridLayout =
                            rememberFeedGridLayout(
                                maxWidth = contentInsets.windowWidthOr(maxWidth),
                                columnPreference = feedLayout,
                                railWidth = contentInsets.railWidth,
                            )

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
                            item(
                                key = "continue-watching",
                                span = { GridItemSpan(maxLineSpan) },
                                contentType = FeedContentType.Shelf,
                            ) {
                                ContinueWatchingShelf(
                                    rows = watchShelf,
                                    channelName = { id -> container.channelLabel(id) },
                                    onOpen = onOpenVideo,
                                    onLongClick = { row -> longPress(row.toSummary()) },
                                )
                            }

                            // **Yeni videolar** bölümü (ticket 13). Grubu olmayan bir listeye başlık
                            // yazılmaz: tek bölümün etiketi gürültü olurdu. Başlıklar da tam
                            // genişlik, yani bölünme dikeyde ve yatayda **aynı** kalıyor.
                            if (sections.newVideos.isNotEmpty()) {
                                item(
                                    key = "section-new",
                                    span = { GridItemSpan(maxLineSpan) },
                                    contentType = FeedContentType.Header,
                                ) {
                                    FeedSectionHeader("Yeni videolar")
                                }
                                gridItems(
                                    sections.newVideos,
                                    key = { it.videoId.value },
                                    contentType = { FeedContentType.Card },
                                ) { video ->
                                    FeedVideoCard(
                                        video = video,
                                        container = container,
                                        onOpen = onOpen,
                                        onAddToPlaylist = { addToPlaylist = it },
                                        onLongClick = { longPress(video) },
                                        channelName = channelNameOf,
                                        // Hücre Flow'un otomatik alt sınırından darsa yoğun kart.
                                        dense = gridLayout.dense,
                                        modifier = animateMediaListItem(),
                                    )
                                }
                                if (sections.olderVideos.isNotEmpty()) {
                                    item(
                                        key = "section-old",
                                        span = { GridItemSpan(maxLineSpan) },
                                        contentType = FeedContentType.Header,
                                    ) {
                                        FeedSectionHeader("Önceki videolar")
                                    }
                                }
                            }
                            gridItems(
                                sections.olderVideos,
                                key = { it.videoId.value },
                                contentType = { FeedContentType.Card },
                            ) { video ->
                                FeedVideoCard(
                                    video = video,
                                    container = container,
                                    onOpen = onOpen,
                                    onAddToPlaylist = { addToPlaylist = it },
                                    onLongClick = { longPress(video) },
                                    channelName = channelNameOf,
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
                        //
                        // Kaydırma **kompozisyonda** okunmuyor (`atTop` türetilmiş durum):
                        // denetim `feed-cards.md` #5 — piksel başına tam feed yeniden çiziliyordu.
                        FlowNewItemsButton(
                            visible = sections.newCount > 0 && !atTop,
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
    onOpen: (VideoSummary) -> Unit,
    onAddToPlaylist: (VideoSummary) -> Unit,
    onLongClick: () -> Unit,
    /**
     * Kanal adı — **bölmelerden** (ticket 35).
     *
     * Flow'un `HomeChannelEnricher`'ı kanal başına bir kez ağdan künye çekiyordu; bizde
     * aynı fikir tek turda, **yerel**: ad `FeedLanes.channelNames`'te kanal başına bir
     * kez çözülmüş (`channelNamesOf`). Yedek `container.channelName` canlı kaynaktır:
     * snapshot'ta olmayan bir kanal (ör. yeni eklenmiş kanalın şerit satırı) yine adını
     * bulur. Kural tek: adın kaynağı allowlist deposu.
     */
    channelName: (ChannelId) -> String?,
    /** Yoğun kart mı? Karar `FeedGridLayout.dense`'ten geliyor; tek sütunda `false`. */
    dense: Boolean = false,
    /** Öğe animasyonu: `LazyGridItemScope.animateMediaListItem()` (ızgara da liste de aynı). */
    modifier: Modifier = Modifier,
) {
    // **Yaş etiketi kompozisyonda hesaplanıyor**, feed düzeyinde bir saat tiki yok (kopya:
    // Flow `VideoCardStacked.kt:149-166`): tik bütün listeyi yeniden çiziyordu (denetim
    // `feed-cards.md` #15). Kart zaten her yeniden çizildiğinde yaş tazelenir.
    val now = container.now()
    MediaVideoCard(
        video = video,
        channelName = channelName(video.channelId),
        uploadedLabel = video.uploadedAtText(now),
        watchProgress = watchProgressOf(video),
        onClick = { onOpen(video) },
        // Künyeyi **kart** üretiyor (ticket 68): başlık → kanal → tarih → süre. Burada ikinci
        // bir `accessibilityLabel` vardı ve tarihi düşürüyordu; aynı listede iki komşu kart
        // farklı okunuyordu.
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
 * Ölçü `ContinueWatchingShelf`'in "Kaldığın yerden" başlığıyla aynı (`titleMedium` bold,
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
    strip: FeedStrip,
    container: AppContainer,
    loading: Boolean,
    onRefresh: () -> Unit,
) {
    // Saat **burada** yaşıyor: "son güncelleme 12 dk önce" yaşlanmalı, ama tiki feed
    // gövdesini geçersizleştirmemeli (denetim `feed-cards.md` #15). State şeridin kendi
    // kapsamında olduğu için 30 sn'lik tik yalnız bu satırı yeniden çiziyor.
    // Saat **güvenilir** saatten (`container.now()`), cihaz saatinden değil — kanal
    // satırındaki yaş ile aynı çıpa (`ChannelsTab.rememberNow`).
    var now by remember { mutableStateOf(container.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            now = container.now()
        }
    }
    val summary = freshnessSummary(strip, now)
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
/**
 * Izgaranın **yeniden kullanım havuzu** türleri (`HomeFeedGrid.kt:91-96`, `:180`).
 *
 * Izgara tek bir `LazyVerticalGrid`; `contentType` verilmezse şerit, bölüm başlığı ve video
 * kartı **aynı** havuzda geri dönüştürülüyor. Üçünün ağacı bambaşka: karttan başlığa geri
 * dönüşümde Compose düğümleri yeniden kuruyor, yani ayrı havuzların önlediği iş tam da bu.
 */
internal enum class FeedContentType { Shelf, Header, Card }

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
    // **Snapshot state okuması** (denetim `feed-cards.md` #3): `WatchStore` bir `HashMap`,
    // Compose yazımlarını göremez. Yazma sayacı okunduğu için bu kart, **yalnız kendi**
    // satırı yazılınca yeniden çiziliyor — 30 sn'lik saati beklemiyor (`WatchProgressRevisions`).
    WatchProgressRevisions.readsOf(videoId)
    val durationMs = durationSeconds * 1000L
    val position = PlaybackRuntime.watch.positionOf(videoId)
    if (position <= 0L) return null
    if (!ContinueWatchingRule.canContinue(position, durationMs)) return null
    return position.toFloat() / durationMs.toFloat()
}

/** Süre rozeti de `contentDescription`'a dahil (spec §7): "Me at the zoo, 19 saniye". */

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
