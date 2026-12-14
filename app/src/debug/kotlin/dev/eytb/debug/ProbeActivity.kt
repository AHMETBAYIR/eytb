package dev.eytb.debug

// DEBUG ONLY — not in release.

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.util.EventLogger
import androidx.media3.ui.PlayerView
import dev.eytb.download.DownloadService
import dev.eytb.download.LocalPlaybackDecision
import dev.eytb.policy.VideoId

/**
 * **GEÇİCİ — YALNIZCA DEBUG.** Cihaz kanıtı için tek ekran.
 *
 * Neden bir Activity: foreground service'i yalnızca ön planda olan bir bileşen
 * başlatabilir (API 31+ arka plan FGS yasağı); `adb shell am start` ile açılan bir etkinlik
 * bu yasağın dışında. Aynı etkinlik **indirmeyi de oynatmayı da** tetikliyor, böylece
 * "ağ kapalıyken muxlanmış dosya oynuyor" kanıtı tek yerde görünüyor.
 *
 * Kullanım (adb) — **`exported="false"` (ticket 70)**, doğrudan `am start` artık çalışmaz.
 * Etkinliklerde güvenilir bir gönderen uid'i yoktur, o yüzden burada kapı değil **kapalı
 * yüzey** seçildi: tek giriş köprünün `op probe` komutu (aynı uid, aynı süreç).
 * ```
 * am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op probe --es cmd download --es video jNQXAC9IVRw --ez play true
 * am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op probe --es cmd play     --es video jNQXAC9IVRw
 * am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op probe --es cmd status   --es video jNQXAC9IVRw
 * am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op probe --es cmd revoke
 * am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op probe --es cmd allow
 * ```
 */
@UnstableApi
class ProbeActivity : Activity() {

    private var player: ExoPlayer? = null
    private var playerView: PlayerView? = null
    private var logView: TextView? = null
    private var statusView: TextView? = null

    private val handler = Handler(Looper.getMainLooper())
    private var playStartedAt = 0L
    private var lastPositionMs = 0L
    private var budgetTicks = 0

    /**
     * Her komutta `intent`'ten okunur (lazy değil): `am start` var olan görevi öne getirdiğinde
     * yeni niyet [onNewIntent]'e düşer ve `video` oradan gelebilir.
     */
    private val videoId: VideoId
        get() = VideoId(intent?.getStringExtra("video")?.takeIf { it.isNotBlank() } ?: DEFAULT_VIDEO)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        DownloadProbe.wire(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 16)
        }

        statusView = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFF000000.toInt())
        }
        root.addView(statusView)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button("durum") { refreshStatus() })
        row.addView(button("oynat") { startPlayback() })
        row.addView(button("iptal") { DownloadProbe.revoke(); refreshStatus() })
        row.addView(button("geri al") { DownloadProbe.allow(); refreshStatus() })
        root.addView(row)

        playerView = PlayerView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                2f,
            )
        }
        root.addView(playerView)

        logView = TextView(this).apply {
            textSize = 11f
            gravity = Gravity.START
        }
        root.addView(
            ScrollView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                )
                addView(logView)
            },
        )

        setContentView(root)

        handleCommand(intent)
    }

    /**
     * `am start` mevcut görevi öne getirdiğinde yeni etkinlik **kurulmaz**; komut buraya
     * düşer (adb: "Activity not started, its current task has been brought to the front").
     * Bu yüzden komut dağıtımı `onCreate`'te değil, tek bir yerde.
     */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleCommand(intent)
    }

    private fun handleCommand(intent: android.content.Intent?) {
        when (intent?.getStringExtra("cmd")) {
            "download" -> {
                refreshStatus()
                startDownload()
                // `--ez play true`: indirme bitince **aynı komutta** yerel oynatma başlar.
                // Neden: cihaz kanıtı iki ayrı `am start` gerektirmesin — bir indirme
                // 178 MB ve arada etkinliği yeniden açmak, "indirme + oynatma" kanıtını
                // iki bağımsız adım gibi gösteriyordu. Oynatma yolu **kapıdan** geçiyor
                // (`startPlayback` → `LocalPlaybackGate`), burada kısayol yok.
                if (intent?.getBooleanExtra("play", false) == true) awaitDownloadThenPlay()
            }
            "play" -> startPlayback()
            "revoke" -> { DownloadProbe.revoke(); refreshStatus() }
            "allow" -> { DownloadProbe.allow(); refreshStatus() }
            "stop" -> { stopPlayback(); refreshStatus() }
            else -> refreshStatus()
        }
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
    }

    private fun append(line: String) {
        Log.i(TAG, line)
        runOnUiThread {
            logView?.append(line + "\n")
        }
    }

    private fun refreshStatus() {
        val text = DownloadProbe.describe(videoId)
        statusView?.text = text
        Log.i(TAG, "STATUS\n$text")
        DownloadProbe.status(videoId)
    }

    // ------------------------------------------------------------------ indirme

    /**
     * İndirme terminal duruma gelene kadar (en fazla [PLAY_WAIT_MS]) bekler, sonra oynatır.
     * Karar **kapının**: `startPlayback()` dosya yoksa hiç oynatmıyor.
     */
    private fun awaitDownloadThenPlay() {
        val deadline = System.currentTimeMillis() + PLAY_WAIT_MS
        handler.postDelayed(object : Runnable {
            override fun run() {
                val record = DownloadProbe.library.get(videoId)
                when {
                    record == null || !record.state.isTerminal -> {
                        if (System.currentTimeMillis() < deadline) {
                            handler.postDelayed(this, PLAY_POLL_MS)
                        } else {
                            append("indirme bekleme süresi doldu (${record?.state})")
                        }
                    }

                    else -> {
                        append("indirme bitti: ${record.state}, izler=${record.tracks.size}")
                        refreshStatus()
                        startPlayback()
                    }
                }
            }
        }, PLAY_POLL_MS)
    }

    private fun startDownload() {
        DownloadProbe.wire(this)
        append("indirme başlatılıyor: ${videoId.value}")
        DownloadService.start(this, videoId)
        // Servis kendi bildirimini kurar; burada yalnızca durumu izleriz.
        handler.postDelayed({ refreshStatus() }, 2_000)
    }

    // ------------------------------------------------------------------ oynatma

    /**
     * Yerel dosya **kapıdan** geçmeden oynatılmaz.
     *
     * Bu, ADR-0001'in "yerel dosya kısayolu" anti-pattern'inin tam tersi: karar dosya
     * yolundan **önce** veriliyor; ret varsa oynatıcı hiç kurulmuyor.
     */
    private fun startPlayback() {
        DownloadProbe.wire(this)

        when (val decision = DownloadProbe.gate.decide(videoId)) {
            is LocalPlaybackDecision.Playable -> {
                append(
                    "KAPI: izin verdi (kalan ${decision.remaining}) — " +
                        decision.files.joinToString(", ") { "${it.name} ${it.length()}B" },
                )
                playLocal(decision.files)
            }

            is LocalPlaybackDecision.Refused -> {
                append("KAPI: REDDEDİLDİ reason=${decision.reason}")
                statusView?.text = "OYNATILAMAZ\n${decision.reason}"
                stopPlayback()
                refreshStatus()
            }

            is LocalPlaybackDecision.NotDownloaded -> {
                append("KAPI: yerel kopya yok")
                refreshStatus()
            }
        }
    }

    /**
     * ADR-0010: **N=1 → dosyayı doğrudan, N>1 → `MergingMediaSource`**.
     *
     * Karar `files.size`'tan: iz demeti kendini anlatıyor, eski `MuxPath` alanına bakmak
     * gerekmiyor (o alan kaldırıldı). webm çifti burada birleşiyor — cihazda `vp9`/`opus`
     * çözücüleri var, yani DVR kaydı iki dosyadan tek akış gibi oynuyor.
     */
    private fun playLocal(files: List<java.io.File>) {
        stopPlayback()

        val dataSource = DefaultDataSource.Factory(this)
        val factory = ProgressiveMediaSource.Factory(dataSource)
        val source: MediaSource = when {
            files.size > 1 -> MergingMediaSource(
                /* adjustPeriodTimeOffsets = */ true,
                /* clipDurations = */ true,
                factory.createMediaSource(MediaItem.fromUri(android.net.Uri.fromFile(files[0]))),
                factory.createMediaSource(MediaItem.fromUri(android.net.Uri.fromFile(files[1]))),
            )

            else -> factory.createMediaSource(MediaItem.fromUri(android.net.Uri.fromFile(files.first())))
        }

        val exo = ExoPlayer.Builder(this).build()
        player = exo
        playerView?.player = exo

        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                append("oynatma durumu: ${stateName(state)}")
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                append("isPlaying=$isPlaying")
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                append("HATA ${error.errorCodeName}: ${error.message}")
            }

            override fun onTracksChanged(tracks: Tracks) {
                tracks.groups.forEach { group ->
                    for (i in 0 until group.length) {
                        val format = group.getTrackFormat(i)
                        append(
                            "iz: ${if (group.type == androidx.media3.common.C.TRACK_TYPE_VIDEO) "video" else "audio"} " +
                                "${format.sampleMimeType} ${format.codecs} ${format.width}x${format.height}",
                        )
                    }
                }
            }
        })

        // MediaCodec kanıtı: ExoPlayer'ın kendi EventLogger'ı çözücü adını loglar
        // ("Video codec: c2.qti.avc.decoder"). Biz de ayrıca yazıyoruz.
        exo.addAnalyticsListener(EventLogger("EytbProbe"))
        exo.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                append("MediaCodec(video)=$decoderName (${initializationDurationMs}ms)")
            }

            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                append("MediaCodec(audio)=$decoderName (${initializationDurationMs}ms)")
            }
        })

        exo.setMediaSource(source)
        exo.prepare()
        exo.playWhenReady = true

        playStartedAt = System.currentTimeMillis()
        lastPositionMs = 0L
        budgetTicks = 0
        scheduleProgressTick()
    }

    /**
     * İlerleme + **günlük bütçe** muhasebesi.
     *
     * İndirilmiş içerikten izleme de bütçeyi tüketir (ADR-0001, ticket 10). Burada
     * oynatıcının **gerçek** ilerlemesi ölçülüp kapıya yazılıyor; bütçe bittiğinde
     * oynatma duruyor ("Bugünkü izleme süren doldu").
     */
    private fun scheduleProgressTick() {
        handler.postDelayed(object : Runnable {
            override fun run() {
                val exo = player ?: return
                val position = exo.currentPosition
                if (position > lastPositionMs) {
                    val delta = position - lastPositionMs
                    lastPositionMs = position
                    budgetTicks++

                    val use = DownloadProbe.gate.recordWatch(videoId, delta)
                    if (budgetTicks % 5 == 0 || position < 2_000) {
                        append(
                            "konum=${position}ms, süre=${exo.duration}ms, " +
                                "kalan bütçe=${use.remaining ?: "?"}, " +
                                "codec=${exo.videoFormat?.codecs}",
                        )
                    }
                    if (use.remaining == dev.eytb.policy.Minutes.ZERO) {
                        append("BÜTÇE BİTTİ — oynatma duruyor")
                        exo.pause()
                        handler.postDelayed({ refreshStatus() }, 300)
                        return
                    }
                    refreshStatusIfNeeded()
                }
                handler.postDelayed(this, 1_000)
            }
        }, 1_000)
    }

    private fun refreshStatusIfNeeded() {
        // Sadece durum satırı: log'u şişirmemek için her 10 saniyede bir.
        if (budgetTicks % 10 == 0) refreshStatus()
    }

    private fun stopPlayback() {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        playerView?.player = null
    }

    override fun onDestroy() {
        stopPlayback()
        super.onDestroy()
    }

    private fun stateName(state: Int): String = when (state) {
        Player.STATE_IDLE -> "IDLE"
        Player.STATE_BUFFERING -> "BUFFERING"
        Player.STATE_READY -> "READY"
        Player.STATE_ENDED -> "ENDED"
        else -> state.toString()
    }

    private companion object {
        const val TAG = "EytbProbe"

        /** "Me at the zoo" — 19 s, silinmesi pratikte imkânsız (ParentSeed ile aynı). */
        const val DEFAULT_VIDEO = "jNQXAC9IVRw"

        /** `--ez play true` bekleme temposu. */
        const val PLAY_POLL_MS = 3_000L

        /** 178 MB'lık bir indirme için bol; üst sınır yalnız testi asılı bırakmamak için. */
        const val PLAY_WAIT_MS = 20 * 60_000L

    }
}
