/*
 * Kaynak: Flow (GPL-3.0), ui/components/videoplayer/gesture/PlayerDragGestures.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.gesture

import android.media.AudioManager
import android.os.SystemClock
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.components.videoplayer.motion.PlayerGestureThresholds
import kotlin.math.abs

/*
 * Özellik çıkarımı — hedef: "jestler Flow'la aynı" (ticket 30 kabul listesi).
 *
 * **Kalan** (Flow'un kendi mantığı, satır satır):
 * - yatay sürükle = sar (±90 s'lik tam genişlik aralığı, 5 sn'de bir haptic, geri gelince iptal
 *   penceresi 2 sn),
 * - sol yarıda dikey sürükle = **parlaklık** (otomatik parlaklık eşiği -%5, uygulama penceresi
 *   başına en fazla 16 ms'de bir `screenBrightness` yazımı),
 * - sağ yarıda dikey sürükle = **ses** (sistem akışı doğru kaynak, `setStreamVolume`),
 * - kenar ölü bölgeleri (üst/alt 40 dp, yanlar) sistem geri jestine bırakılır.
 *
 * **Çıkarılanlar:**
 * - `SpeedSwipeDrag` / `PlayerSpeedSwipe` (iki parmakla hız) ve `EnhancedPlayerManager` çağrıları:
 *   oynatıcı bizde `MediaController`'dır, tek gerçek kaynak servistedir.
 * - Tam ekrandan çıkma sürüklemesi (`onExitFullscreen*`), "daha çok video" satırı
 *   (`onMoreVideos*`), mini-player köşe yapıştırma: ürünümüzde mini player ya da aşağı sürükleme
 *   ile küçültme yok — tam ekran düğmesi var (Flow'un kendi alt barı).
 * - **Ses güçlendirme** (`allowVolumeBoost`, %200): cihaz ses tavanının üstüne çıkmak bir çocuk
 *   uygulamasında istenmeyen bir kazanç; tavan %100.
 * - `isSeekLocked`: kilit modu yok. **Canlı yayın dalı artık var** (ticket 37) ama Flow'un
 *   `isLiveEdge` mantığı değil: canlıda yatay sürükleme **hiç sahiplenilmez**
 *   (`seekAllowed = false`), yani jest ne sarar ne de sarıyormuş gibi görünür.
 */

/** Distance from the top and bottom edges where drags are left to the controls beneath them. */
private val DragEdgeIgnore = 40.dp

private const val VERTICAL_DRAG_SENSITIVITY = 1.5f

/** Where a drag leaving auto brightness resumes from, and how far below zero one may bank. */
private const val AUTO_BRIGHTNESS_SEED = -0.06f
private const val AUTO_BRIGHTNESS_FLOOR = -0.12f

internal fun Modifier.playerDragGestures(
    currentPosition: State<() -> Long>,
    duration: State<Long>,
    onBrightnessChange: State<(Float) -> Unit>,
    onShowBrightnessChange: State<(Boolean) -> Unit>,
    onVolumeChange: State<(Float) -> Unit>,
    onShowVolumeChange: State<(Boolean) -> Unit>,
    onSeekDragChange: State<(Boolean) -> Unit>,
    onSeekDragUpdate: State<(targetMs: Long, deltaMs: Long) -> Unit>,
    onSeekCancelArmed: State<(Boolean) -> Unit>,
    onSeekCommit: State<(targetMs: Long) -> Unit>,
    brightnessLevel: State<() -> Float>,
    volumeLevel: State<() -> Float>,
    maxVolume: State<Int>,
    audioManager: State<AudioManager?>,
    /**
     * Pencere parlaklığının tek okuma/yazma yeri ([WindowBrightness]). Etkinliğin kendisi
     * değil, çünkü parlaklık **geri verilmesi** gereken bir şey (denetim `player-ui.md` #4).
     */
    windowBrightness: State<WindowBrightness>,
    sideEdgeIgnorePx: State<Float>,
    haptics: HapticFeedback,
    lastBrightnessApplied: FloatArray,
    lastBrightnessAppliedAt: LongArray,
    /**
     * Yatay sürükleme **sarabilir mi** (ticket 37)?
     *
     * `false` (canlı yayın) → yatay eksen hiç sahiplenilmez (`onAxisAccepted` reddeder):
     * jest ne sarar ne de ekranda bir sarma baloncuğu açar. Dikey jestler (parlaklık/ses)
     * etkilenmez. "Yut ama gösterme" değil, **sahiplenmemek**: sahiplenilen bir jest,
     * altındaki katmanın (burada oynatıcı yüzeyi) dokunuşunu da keserdi.
     */
    seekAllowed: State<Boolean>,
): Modifier {
    val currentPositionProvider by currentPosition
    val currentDuration by duration
    val currentOnBrightnessChange by onBrightnessChange
    val currentOnShowBrightnessChange by onShowBrightnessChange
    val currentOnVolumeChange by onVolumeChange
    val currentOnShowVolumeChange by onShowVolumeChange
    val currentOnSeekDragChange by onSeekDragChange
    val currentOnSeekDragUpdate by onSeekDragUpdate
    val currentOnSeekCancelArmed by onSeekCancelArmed
    val currentOnSeekCommit by onSeekCommit
    val currentBrightnessLevel by brightnessLevel
    val currentVolumeLevel by volumeLevel
    val currentMaxVolume by maxVolume
    val currentAudioManager by audioManager
    val currentWindowBrightness by windowBrightness
    val currentSideEdgeIgnorePx by sideEdgeIgnorePx
    val currentSeekAllowed by seekAllowed

    return this.pointerInput(Unit) {
        val thresholds = PlayerGestureThresholds(density)
        var lastVolumeStep = -1
        val brightnessTicks = GestureTicker { haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) }
        val volumeTicks = GestureTicker { haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) }

        // Each vertical drag accumulates its own level rather than re-reading the one it just
        // published. The callbacks are snapshot state and a pointer handler can run several times
        // between two frames, so the read-back lags the write: every event after the first in a
        // frame started from a stale base, which is what made brightness jitter and made volume
        // appear to slide back down when a second swipe continued from a boosted level.
        var volumeGestureLevel = Float.NaN
        var brightnessGestureLevel = Float.NaN

        // Sürükle-sar durumu kendi sınıfında (`PlayerSeekDrag`): tabanın canlı konumdan
        // okunması ve iptal edilen jestin sıfırlanması orada, JVM'de test edilerek duruyor.
        var seekDrag: PlayerSeekDrag? = null

        fun applyBrightnessDrag(dy: Float) {
            val screenHeight = size.height.toFloat()
            if (screenHeight <= 0f) return

            if (brightnessGestureLevel.isNaN()) {
                val level = currentBrightnessLevel()
                // Auto reads as -1; seed just under the auto threshold so the first upward nudge
                // leaves auto instead of jumping to whatever brightness it had before.
                brightnessGestureLevel = if (level < 0f) AUTO_BRIGHTNESS_SEED else level
            }

            val delta = -dy / screenHeight * VERTICAL_DRAG_SENSITIVITY
            // Tracked slightly below zero so the auto threshold stays reachable, and clamped so a
            // long downward drag cannot bank travel the user then has to undo.
            brightnessGestureLevel = (brightnessGestureLevel + delta).coerceIn(AUTO_BRIGHTNESS_FLOOR, 1f)

            // Auto brightness logic: if dragging down past -5%
            val newBrightness =
                if (brightnessGestureLevel < -0.05f) {
                    -1.0f // Auto mode
                } else {
                    brightnessGestureLevel.coerceIn(0f, 1f)
                }

            currentOnBrightnessChange(newBrightness)

            brightnessTicks.onStep(gestureLevelStep(newBrightness))

            val now = SystemClock.uptimeMillis()
            val brightnessDelta = abs(newBrightness - lastBrightnessApplied[0])
            val timeDelta = now - lastBrightnessAppliedAt[0]
            // Apply window brightness only when the change is perceptible
            // or 16 ms has elapsed; this keeps WindowManager relayouts off
            // every drag tick so the video pipeline doesn't drop frames.
            if (brightnessDelta > 0.004f || timeDelta >= 16L) {
                currentWindowBrightness.write(newBrightness)
                lastBrightnessApplied[0] = newBrightness
                lastBrightnessAppliedAt[0] = now
            }
            currentOnShowBrightnessChange(true)
        }

        fun systemVolumeFraction(): Float? {
            val max = currentMaxVolume
            if (max <= 0) return null
            val system = currentAudioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: return null
            return (system.toFloat() / max).coerceIn(0f, 1f)
        }

        fun applyVolumeDrag(dy: Float) {
            val screenHeight = size.height.toFloat()
            if (screenHeight <= 0f) return

            if (volumeGestureLevel.isNaN()) {
                // The system stream is the source of truth (#1062): the remembered level goes
                // stale whenever the volume moves outside the player, so each gesture starts from
                // what the stream actually holds.
                volumeGestureLevel = systemVolumeFraction() ?: currentVolumeLevel().coerceIn(0f, 1f)
            }

            val delta = -dy / screenHeight * VERTICAL_DRAG_SENSITIVITY
            volumeGestureLevel = (volumeGestureLevel + delta).coerceIn(0f, 1f)
            val newVolumeLevel = volumeGestureLevel
            currentOnVolumeChange(newVolumeLevel)

            val newVolume = (newVolumeLevel * currentMaxVolume).toInt()
            if (newVolume != lastVolumeStep) {
                currentAudioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, newVolume, 0)
                lastVolumeStep = newVolume
            }
            volumeTicks.onStep(volumeGestureStep(newVolumeLevel, currentMaxVolume))
            currentOnShowVolumeChange(true)
        }

        // Her jest kendi `PlayerSeekDrag` örneğini kurar: taban **o an** canlı konumdan okunur,
        // yakalanmış bir sayıdan değil (denetim `player-ui.md` #5).
        fun newSeekDrag(): PlayerSeekDrag =
            PlayerSeekDrag(
                positionProvider = currentPositionProvider,
                undoAwayPx = thresholds.seekUndoAway,
                undoBackPx = thresholds.seekUndoBack,
                listener =
                    object : PlayerSeekDrag.Listener {
                        override fun onDragChange(dragging: Boolean) = currentOnSeekDragChange(dragging)

                        override fun onDragUpdate(targetMs: Long, deltaMs: Long) =
                            currentOnSeekDragUpdate(targetMs, deltaMs)

                        override fun onCancelArmed(armed: Boolean) = currentOnSeekCancelArmed(armed)

                        override fun onCommit(targetMs: Long) = currentOnSeekCommit(targetMs)

                        override fun onTick() =
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)

                        override fun onConfirm() =
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    },
            )

        try {
            detectPlayerDrags(
                onDragStart = { offset ->
                    lastVolumeStep = -1
                    volumeGestureLevel = Float.NaN
                    brightnessGestureLevel = Float.NaN
                    brightnessTicks.reset()
                    volumeTicks.reset()
                    seekDrag = null

                    // The side dead zones belong to the system's back gesture and to nothing else: a
                    // swipe that starts there is on its way out of the app, and claiming it is what
                    // turned a back swipe into a seek (#1068).
                    val sideIgnore = currentSideEdgeIgnorePx
                    val topBottomIgnore = DragEdgeIgnore.toPx()
                    offset.y >= topBottomIgnore &&
                        size.height - offset.y >= topBottomIgnore &&
                        offset.x >= sideIgnore &&
                        size.width - offset.x >= sideIgnore
                },
                onAxisAccepted = { axis ->
                    when (axis) {
                        // Canlıda yatay ekseni **sahiplenmiyoruz** (ticket 37): sarılacak bir
                        // konum yok, o yüzden jest hiç başlamıyor.
                        PlayerDragAxis.HORIZONTAL -> currentSeekAllowed && currentDuration > 0L
                        PlayerDragAxis.VERTICAL -> true
                    }
                },
                onDrag = { change, delta, axis ->
                    when (axis) {
                        PlayerDragAxis.HORIZONTAL -> {
                            val drag =
                                seekDrag ?: newSeekDrag().also {
                                    it.begin()
                                    seekDrag = it
                                }
                            drag.update(delta.x, size.width.toFloat(), currentDuration)
                        }

                        // Sol yarı parlaklık, sağ yarı ses — Flow'un ayrımı, dokunuşun **başladığı**
                        // x'e değil, o anki x'e göre.
                        PlayerDragAxis.VERTICAL ->
                            if (change.position.x < size.width / 2) {
                                applyBrightnessDrag(delta.y)
                            } else {
                                applyVolumeDrag(delta.y)
                            }
                    }
                },
                onDragEnd = { axis ->
                    if (axis == PlayerDragAxis.HORIZONTAL) {
                        seekDrag?.end(commit = true)
                        seekDrag = null
                    }
                },
                onDragCancel = { axis ->
                    if (axis == PlayerDragAxis.HORIZONTAL) {
                        seekDrag?.end(commit = false)
                        seekDrag = null
                    }
                    if (axis == PlayerDragAxis.VERTICAL) {
                        currentOnShowBrightnessChange(false)
                        currentOnShowVolumeChange(false)
                    }
                },
            )
        } finally {
            // Bir sistem devralması (telefon araması, geri jesti) bu coroutine'i **doğrudan**
            // iptal eder: ne `onDragEnd` ne `onDragCancel` çalışır (upstream #906). Sıfırlama
            // burada olmazsa `scrubbing` `true` kalır, 250 ms'lik konum yoklaması susar ve
            // kontroller hiç gizlenmez — süre/sarmal okuması donar (denetim `player-ui.md` #2).
            // Kopya: Flow `PlayerDragGestures.kt:583-597`.
            seekDrag?.abort()
            seekDrag = null
            currentOnShowBrightnessChange(false)
            currentOnShowVolumeChange(false)
        }
    }
}
