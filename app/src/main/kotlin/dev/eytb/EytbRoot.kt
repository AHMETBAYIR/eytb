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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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

/** İki ekran. Bildirim/deep link geldiğinde üçüncü bir yol değil, aynı kapı. */
private sealed interface Screen {
    data object Feed : Screen
    data class Player(val videoId: String, val title: String) : Screen
}

@Composable
fun EytbRoot(container: AppContainer) {
    var screen: Screen by remember { mutableStateOf(Screen.Feed) }

    when (val current = screen) {
        Screen.Feed -> FeedScreen(
            container = container,
            onOpen = { video -> screen = Screen.Player(video.videoId.value, video.title) },
        )
        is Screen.Player -> PlayerScreen(
            videoId = current.videoId,
            title = current.title,
            onBack = { screen = Screen.Feed },
        )
    }
}

// ---------------------------------------------------------------------------- feed

@Composable
private fun FeedScreen(container: AppContainer, onOpen: (VideoSummary) -> Unit) {
    val channel = container.channels.firstOrNull()
    var videos by remember { mutableStateOf<List<VideoSummary>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(channel) {
        if (channel == null) {
            videos = emptyList()
            return@LaunchedEffect
        }
        loading = true
        try {
            // Ağ + extraction: ana thread'de değil. `latestUploads` zaten kapıdan geçiyor.
            videos = withContext(Dispatchers.IO) {
                container.content.latestUploads(channel, max = 25)
            }
        } catch (e: Exception) {
            Log.e(TAG, "feed yüklenemedi", e)
            error = "${e.javaClass.simpleName}: ${e.message}"
        } finally {
            loading = false
        }
    }

    Column(modifier = Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
        Text("eytb", style = MaterialTheme.typography.headlineMedium)
        Text(
            text = channel?.let { "kanal: ${it.value}" } ?: "kanal yok (allowlist boş)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )

        when {
            loading -> Row(
                modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                horizontalArrangement = Arrangement.Center,
            ) { CircularProgressIndicator() }

            error != null -> Text(
                text = "Feed yüklenemedi\n$error",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )

            videos?.isEmpty() == true -> Text(
                text = "Gösterilecek video yok — kanal allowlist'te değil ya da kanal akışı boş.",
                style = MaterialTheme.typography.bodyMedium,
            )

            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(videos.orEmpty(), key = { it.videoId.value }) { video ->
                    VideoRow(video = video, onClick = { onOpen(video) })
                }
            }
        }
    }
}

@Composable
private fun VideoRow(video: VideoSummary, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = video.title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = "${video.videoId.value} · ${formatDuration(video.durationSeconds)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------------------- player

@Composable
private fun PlayerScreen(videoId: String, title: String, onBack: () -> Unit) {
    val context = LocalContext.current
    var controller by remember { mutableStateOf<MediaController?>(null) }
    var connectionError by remember { mutableStateOf<String?>(null) }
    var outcome by remember { mutableStateOf<PlaybackOutcome?>(null) }

    // Bağlantı bir kez kurulur, ekran kapanınca bırakılır. **Oynatma durdurulmaz**:
    // oynatıcı serviste yaşar (ticket-07 §3.3).
    DisposableEffect(Unit) {
        val connection = Playback.connect(
            context = context,
            onReady = { controller = it },
            onError = { connectionError = "${it.javaClass.simpleName}: ${it.message}" },
        )
        onDispose { connection.release(context) }
    }

    // Kaynağı **servis** kurar: burada yalnızca video kimliği gidiyor (URL değil).
    LaunchedEffect(controller, videoId) {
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
                modifier = Modifier.padding(start = 12.dp),
            )
        }

        // Sonuç katmanı: üç durum, üç ayrı metin. "İzin yok" ile "oynatılamıyor"
        // asla aynı görünmez (ticket-07 §5.4).
        val current = outcome
        val banner = connectionError ?: when (current) {
            is PlaybackOutcome.Refused -> refusalText(current.reason)
            is PlaybackOutcome.Unavailable -> "Video şu an oynatılamıyor — tekrar dene\n(${current.detail})"
            PlaybackOutcome.NetworkUnavailable -> "İnternet yok — bağlantı gelince tekrar dene"
            is PlaybackOutcome.Prepared -> null
            null -> null
        }

        if (banner != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xCC000000))
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = banner,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                )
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

/** Ret gerekçesi → kullanıcıya söylenecek cümle. Hiçbiri "hata" demez. */
private fun refusalText(reason: DenyReason): String = when (reason) {
    DenyReason.CHANNEL_NOT_ALLOWED -> "Bu kanal izinli listede değil."
    DenyReason.NO_SCHEDULE_CONFIGURED -> "İzleme saati ayarlanmamış."
    DenyReason.OUTSIDE_SCHEDULE -> "Şu an izleme saati değil."
    DenyReason.NO_BUDGET_CONFIGURED -> "Günlük süre ayarlanmamış."
    DenyReason.BUDGET_EXHAUSTED -> "Bugünkü izleme süren doldu."
    DenyReason.UNDECIDABLE -> "Şu an karar verilemiyor; sonra tekrar dene."
}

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
