package dev.eytb

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.session.MediaController
import androidx.media3.ui.PlayerView
import dev.eytb.gate.VideoSummary
import dev.eytb.playback.Playback
import dev.eytb.playback.PlaybackOutcome
import dev.eytb.playback.SourcePath
import dev.eytb.policy.DenyReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "EytbUi"

/**
 * Tek etkinlik, dört durak. Navigasyon kütüphanesi yok; rotalar burada açıkça yazılı.
 *
 * Sıra bilinçli:
 * 1. **İlk çalıştırma** — yalnızca `setup_done` false iken.
 * 2. **Kilitli** — `setup_done` var ama PIN kaydı okunamıyor (fail-closed).
 * 3. **Çocuk modu** — soğuk açılışın her zaman düştüğü yer.
 * 4. **Kapı → Ebeveyn modu** — PIN ile.
 *
 * Soğuk açılış **her zaman** çocuk modudur: ebeveyn modunun açık olup olmadığı bellekte
 * durur ([ParentSession]), diske yazılmaz.
 */
private sealed interface Screen {
    data object Child : Screen
    data class Player(val videoId: String, val title: String) : Screen
    data object Gate : Screen
    data object Parent : Screen
}

@Composable
fun EytbRoot(container: AppContainer, onPinScreenVisible: (Boolean) -> Unit) {
    // Sürümü oku: PIN kurulumu da ayar yazımı da buradan görünür.
    container.revision
    val pinState = container.pinState()

    var screen: Screen by remember { mutableStateOf<Screen>(Screen.Child) }

    val pinVisible = when (pinState) {
        PinState.NeedsSetup, PinState.Broken -> true
        is PinState.Ready -> screen is Screen.Gate
    }
    LaunchedEffect(pinVisible) { onPinScreenVisible(pinVisible) }

    when (pinState) {
        PinState.NeedsSetup -> FirstRunScreen(container, onDone = { screen = Screen.Child })
        PinState.Broken -> FailClosedScreen()
        is PinState.Ready -> ChildFlow(
            container = container,
            screen = screen,
            setScreen = { screen = it },
        )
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
    val locked = lock != null && (screen is Screen.Child || screen is Screen.Player)

    if (locked && lock != null) {
        LockScreen(
            reason = lock,
            window = container.window(),
            // Ebeveyn modu **erişilebilir** olmalı: süreyi uzatmanın tek yolu PIN.
            onParent = { setScreen(Screen.Gate) },
        )
        return
    }

    when (val current = screen) {
        Screen.Child -> ChildFeed(
            container = container,
            onOpen = { video -> setScreen(Screen.Player(video.videoId.value, video.title)) },
            onParent = { setScreen(Screen.Gate) },
        )

        is Screen.Player -> PlayerScreen(
            videoId = current.videoId,
            title = current.title,
            window = container.window(),
            onBack = { setScreen(Screen.Child) },
        )

        Screen.Gate -> PinGateScreen(
            container = container,
            onUnlocked = { setScreen(Screen.Parent) },
            onCancel = { setScreen(Screen.Child) },
        )

        Screen.Parent -> if (unlocked) {
            ParentScreen(
                container = container,
                onLock = {
                    // Önce rotayı çocuğa al, sonra kilitle: LaunchedEffect kapıya savurmasın.
                    setScreen(Screen.Child)
                    session.lock()
                },
            )
        } else {
            PinGateScreen(
                container = container,
                onUnlocked = { },
                onCancel = { setScreen(Screen.Child) },
            )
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
 */
@Composable
private fun ChildFeed(
    container: AppContainer,
    onOpen: (VideoSummary) -> Unit,
    onParent: () -> Unit,
) {
    val revision = container.revision
    val channels = remember(revision) { container.allowlist() }

    var videos by remember { mutableStateOf<List<VideoSummary>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var denyReason by remember { mutableStateOf<DenyReason?>(null) }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(revision) {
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
                channel to runCatching { container.content.latestUploads(channel, max = 25) }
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
        loading = false
    }

    Column(modifier = Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("eytb", style = MaterialTheme.typography.headlineMedium)
            OutlinedButton(onClick = onParent) { Text("Ebeveyn modu") }
        }
        Text(
            text = if (channels.isEmpty()) "kanal listesi boş" else "${channels.size} kanal",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )

        when {
            loading -> Row(
                modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                horizontalArrangement = Arrangement.Center,
            ) { CircularProgressIndicator() }

            channels.isEmpty() -> EmptyState(
                title = "Henüz kanal eklenmedi",
                body = "Çocuk modunda hiçbir video görünmez. Ebeveyn modunu açıp " +
                    "izlenecek kanalları ekle.",
                action = "Ebeveyn modu",
                onAction = onParent,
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
                onAction = onParent,
            )

            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(videos.orEmpty(), key = { it.videoId.value }) { video ->
                    VideoRow(
                        video = video,
                        channelName = container.channelName(video.channelId),
                        onClick = { onOpen(video) },
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyState(
    title: String,
    body: String,
    action: String?,
    onAction: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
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
        if (action != null) Button(onClick = onAction) { Text(action) }
    }
}

// ---------------------------------------------------------------------------- kilit

/**
 * **Uygulama kilidi** — bütçe bittiğinde ya da pencere kapandığında tam ekran.
 *
 * Tasarım kuralı (`docs/design/v1-screens.md` §4): azarlamayan, **tek cümle**, gerekçeli.
 * Ses yok, kırmızı yok, ikon yok. Tek ek eylem **ebeveyn modu**: süreyi uzatmanın tek yolu
 * PIN'dir; "devam et" gibi kimlik doğrulamasız bir kısayol **bilinçli olarak yok**.
 *
 * Kiosk değil: bu bir Compose ekranı, sistem kilidi değil. Çocuk ana ekrana ya da başka bir
 * uygulamaya gidebilir — orada video oynayamaz, çünkü oynatmanın tek yolu bu uygulamadır.
 */
@Composable
private fun LockScreen(
    reason: DenyReason,
    window: dev.eytb.policy.Window?,
    onParent: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "mola",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = refusalText(reason, window),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp),
        )
        OutlinedButton(
            modifier = Modifier.padding(top = 28.dp),
            onClick = onParent,
        ) { Text("Ebeveyn modu") }
    }
}

@Composable
private fun VideoRow(video: VideoSummary, channelName: String?, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = video.title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = listOfNotNull(
                    channelName ?: video.channelId.value,
                    formatDuration(video.durationSeconds),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------------------- player

@Composable
private fun PlayerScreen(
    videoId: String,
    title: String,
    window: dev.eytb.policy.Window?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var controller by remember { mutableStateOf<MediaController?>(null) }
    var connectionError by remember { mutableStateOf<String?>(null) }
    var outcome by remember { mutableStateOf<PlaybackOutcome?>(null) }

    /** "Tekrar dene": kaynağı **yeniden** çözer, yani kapı yeniden karar verir. */
    var attempt by remember { mutableIntStateOf(0) }

    // Bağlantı bir kez kurulur, ekran kapanınca bırakılır. **Oynatma durdurulmaz**:
    // oynatıcı serviste yaşar (ticket-07 §3.3).
    DisposableEffect(Unit) {
        val connection = Playback.connect(
            context = context,
            onReady = { controller = it },
            onError = { connectionError = "${it.javaClass.simpleName}: ${it.message}" },
            // Oynatma **sürerken** verilen durdurma kararı (bütçe bitti, kanal listeden
            // çıkarıldı): aynı `PlaybackOutcome` ailesi, aynı banner metni.
            onEnforced = { outcome = it },
        )
        onDispose { connection.release(context) }
    }

    // Kaynağı **servis** kurar: burada yalnızca video kimliği gidiyor (URL değil).
    LaunchedEffect(controller, videoId, attempt) {
        val ready = controller ?: return@LaunchedEffect
        Playback.prepare(
            controller = ready,
            videoId = videoId,
            startPositionMs = Playback.START_FROM_RESUME,
            onOutcome = { outcome = it },
        )
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        val playerView = remember {
            PlayerView(context).apply {
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                setControllerShowTimeoutMs(4_000)
            }
        }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { playerView },
            update = { view -> view.player = controller },
        )

        // Üst şerit: başlık + geri.
        Row(
            // Edge-to-edge targetSdk 36'da zorunlu: içerik sistem çubuklarının altına
            // çiziliyor, bu yüzden "Geri" düğmesi durum çubuğunun altında kalmasın.
            modifier = Modifier.fillMaxWidth().systemBarsPadding().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Button(onClick = onBack) { Text("Geri") }
            Text(
                text = title,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(start = 12.dp).weight(1f),
            )
            // "Yenile" her zaman duruyor, yalnızca hata banner'ında değil: video bittikten
            // sonra da kaynağı yeniden çözmek gerekebilir ve o an **kapı yeniden karar
            // verir** (kanal bu arada listeden çıkarıldıysa "izin yok" görünür).
            OutlinedButton(
                onClick = {
                    outcome = null
                    connectionError = null
                    attempt++
                },
            ) { Text("Yenile") }
        }

        // Sonuç katmanı: üç durum, üç ayrı metin. "İzin yok" ile "oynatılamıyor"
        // asla aynı görünmez (ticket-07 §5.4).
        val current = outcome
        val banner = connectionError ?: when (current) {
            is PlaybackOutcome.Refused -> refusalText(current.reason, window)
            is PlaybackOutcome.Unavailable -> "Video şu an oynatılamıyor — tekrar dene\n(${current.detail})"
            PlaybackOutcome.NetworkUnavailable -> "İnternet yok — bağlantı gelince tekrar dene"
            is PlaybackOutcome.Prepared -> null
            null -> null
        }

        if (banner != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xCC000000))
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = banner,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Button(
                    modifier = Modifier.padding(top = 16.dp),
                    onClick = {
                        // Kapı yeniden karar verir: kanal bu arada listeden çıkarıldıysa
                        // burada "izin yok" görünür, "teknik hata" değil.
                        outcome = null
                        connectionError = null
                        attempt++
                    },
                ) { Text("Tekrar dene") }
            }
        }

        if (current is PlaybackOutcome.Prepared) {
            Text(
                text = "kaynak: ${current.sourcePath.humanName()}",
                color = Color(0x99FFFFFF),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.BottomStart).padding(12.dp).systemBarsPadding(),
            )
        }
    }
}

/** Ret gerekçesi → kullanıcıya söylenecek cümle: tek kaynak [refusalText]. */

private fun SourcePath.humanName(): String = when (this) {
    SourcePath.DASH_MERGED -> "DASH (ses+video ayrı, merge)"
    SourcePath.PROGRESSIVE_MERGED -> "progressive (DASH kurulamadı)"
}

private fun formatDuration(seconds: Long): String {
    if (seconds <= 0) return "--:--"
    val minutes = seconds / 60
    val rest = seconds % 60
    return "%d:%02d".format(minutes, rest)
}
