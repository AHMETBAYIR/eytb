package dev.eytb

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.eytb.gate.VideoSummary
import dev.eytb.playback.PlaybackRuntime
import dev.eytb.policy.DenyReason
import dev.eytb.ui.flow.ui.components.shared.animateMediaListItem
import dev.eytb.ui.flow.ui.components.shared.card.MediaVideoCard
import dev.eytb.ui.flow.ui.components.shared.card.VideoCardDefaults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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

        is Screen.Player -> EytbPlayerScreen(
            container = container,
            videoId = current.videoId,
            title = current.title,
            onBack = { setScreen(Screen.Child) },
        )

        Screen.Gate -> PinGateScreen(
            container = container,
            onUnlocked = { setScreen(Screen.Parent) },
            onCancel = { setScreen(Screen.Child) },
            onWatchTab = { setScreen(Screen.Child) },
        )

        Screen.Parent -> if (unlocked) {
            ParentScreen(
                container = container,
                onLock = {
                    // Önce rotayı çocuğa al, sonra kilitle: LaunchedEffect kapıya savurmasın.
                    setScreen(Screen.Child)
                    session.lock()
                },
                onWatchTab = { setScreen(Screen.Child) },
            )
        } else {
            PinGateScreen(
                container = container,
                onUnlocked = { },
                onCancel = { setScreen(Screen.Child) },
                onWatchTab = { setScreen(Screen.Child) },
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
 *
 * Görsel dil üslup D: tam genişlikte 16:9 thumbnail (12 dp yan boşluk, 16 dp köşe),
 * iki satır başlık, `kanal · tarih`, süre rozeti ve izleme ilerlemesi — kart bileşeni
 * Flow'dan kopyalandı (`ui/flow/.../card/MediaVideoCard.kt`). Avatar ve görüntüleme yok.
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
    var refreshedAt by remember { mutableLongStateOf(0L) }
    var refresh by remember { mutableIntStateOf(0) }

    // "Son güncelleme: 12 dk önce" yaşlanmalı: şerit 30 sn'de bir yeniden çiziliyor.
    var clockTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            clockTick = System.currentTimeMillis()
        }
    }

    LaunchedEffect(revision, refresh) {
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
        refreshedAt = System.currentTimeMillis()
        loading = false
    }

    EytbScreenScaffold(
        title = "eytb",
        tab = EytbTab.Watch,
        onSelect = { if (it == EytbTab.Parent) onParent() },
        actions = {
            // Kalan bütçe rozeti: kalıcı tek bilgi (spec §3).
            EytbBudgetChip(remainingMinutes = container.usageToday().remaining?.value)
        },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            FreshnessStrip(
                channelCount = channels.size,
                lastUpdatedMillis = refreshedAt.takeIf { it > 0L },
                nowMillis = clockTick,
                loading = loading,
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

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    items(videos.orEmpty(), key = { it.videoId.value }) { video ->
                        MediaVideoCard(
                            video = video,
                            channelName = container.channelName(video.channelId),
                            watchProgress = watchProgressOf(video),
                            onClick = { onOpen(video) },
                            contentDescription = accessibilityLabel(video, container),
                            modifier = animateMediaListItem(),
                        )
                    }
                }
            }
        }
    }
}

/**
 * **Tazelik şeridi** — "Son güncelleme: 12 dk önce". NewPipe'ın
 * `feed_oldest_subscription_update` şeridinin karşılığı; sağda "Yenile".
 *
 * "Yeni videolar" sayısı gösterilmiyor: yeni/görülmüş ayrımı yok, olmayan bir sayıyı
 * uydurmak yanlış bilgi olurdu.
 */
@Composable
private fun FreshnessStrip(
    channelCount: Int,
    lastUpdatedMillis: Long?,
    nowMillis: Long,
    loading: Boolean,
    onRefresh: () -> Unit,
) {
    val summary =
        buildString {
            append("${channelCount} kanal")
            if (lastUpdatedMillis != null) {
                append(DOT)
                append("son güncelleme ${elapsedLabel(nowMillis - lastUpdatedMillis)}")
            }
        }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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

/** İzleme ilerlemesi oynatma katmanının **var olan** devam konumundan gelir. */
private fun watchProgressOf(video: VideoSummary): Float? {
    if (video.durationSeconds <= 0L) return null
    val position = PlaybackRuntime.resume.positionOf(video.videoId.value)
    if (position <= 0L) return null
    val fraction = position.toFloat() / (video.durationSeconds * 1000f)
    return fraction.takeIf { it in 0.01f..0.97f }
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
 * Ses yok, kırmızı yok, ikon yok. Tek ek eylem **ebeveyn modu**: süreyi uzatmanın tek yolu
 * PIN'dir; "devam et" gibi kimlik doğrulamasız bir kısayol **bilinçli olarak yok**.
 *
 * Kiosk değil: bu bir Compose ekranı, sistem kilidi değil.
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
                verticalArrangement = Arrangement.spacedBy(12.dp),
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
                )
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = onParent) { Text("Ebeveyn modu") }
            }
        }
    }
}
