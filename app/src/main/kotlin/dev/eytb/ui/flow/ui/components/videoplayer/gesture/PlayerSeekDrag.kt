/*
 * Kaynak: Flow (GPL-3.0), ui/components/videoplayer/gesture/PlayerDragGestures.kt
 * (sürükle-sar bloğu + `finally` koruması, upstream #906)
 * eytb'ye uyarlanmıştır: Android'e dokunmayan (JVM'de test edilen) sınıf, geri çağırma arayüzü.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.gesture

import android.os.SystemClock
import kotlin.math.abs

/** Tam genişlikte yatay sürüklemenin karşılığı olan süre. */
private const val SEEK_DRAG_SPAN_MS = 90_000L

/** Sürüklerken haptic tıklamaları arasındaki hedef farkı. */
private const val SEEK_DRAG_HAPTIC_STEP_MS = 5_000L

/** Sürükleme başlangıcına dönüldükten sonra "vazgeç" teklifinin açık kaldığı süre. */
private const val SEEK_CANCEL_WINDOW_MS = 2_000L

/**
 * Yatay sürüklemenin (sarma) **durumu ve kuralları** — Compose'dan bağımsız.
 *
 * Denetim `player-ui.md` #2 ve #5'in tamiri bu sınıfın sözleşmesinde duruyor:
 *
 * 1. **Taban canlı konumdur.** [begin] tabanı [positionProvider]'dan okur; 250 ms'de bir
 *    yoklanan `positionMs` bir *kopya* değil, oynatıcının o andaki konumu verilir
 *    ([PlayerPosition]). Yoklamadan okuyan bir taban, ilk karede hedefi geri/ileri
 *    sıçratıyordu.
 * 2. **İptal edilen jest oyuncuyu bırakır.** Bir sistem devralması (telefon araması, geri
 *    jesti) pointer coroutine'ini **doğrudan** iptal eder: ne `onDragEnd` ne `onDragCancel`
 *    çalışır (upstream #906). O yüzden [abort] ayrı bir yol; `finally` bunu çağırır ve
 *    `scrubbing` bayrağı `true` kalmaz (kalmazsa konum yoklaması susar, kontroller hiç
 *    gizlenmez — süre/sarmal okuması donar).
 */
internal class PlayerSeekDrag(
    /**
     * **Canlı** konum. Her [begin] çağrısında yeniden okunur; taban asla yakalanmış bir
     * sayı değildir.
     */
    private val positionProvider: () -> Long,
    private val undoAwayPx: Float,
    private val undoBackPx: Float,
    private val listener: Listener,
) {
    internal interface Listener {
        fun onDragChange(dragging: Boolean)

        fun onDragUpdate(targetMs: Long, deltaMs: Long)

        fun onCancelArmed(armed: Boolean)

        fun onCommit(targetMs: Long)

        /** Haptic tık — sürükleme boyunca. */
        fun onTick() = Unit

        /** Haptic onay — "vazgeç" teklifi açıldığında. */
        fun onConfirm() = Unit

        fun nowMs(): Long = SystemClock.uptimeMillis()
    }

    var started = false
        private set

    var baseMs = 0L
        private set

    var targetMs = 0L
        private set

    private var travelPx = 0f
    private var farthestPx = 0f
    private var cancelArmedAtMs = -1L
    private var lastHapticMs = 0L

    val cancelArmed: Boolean
        get() = cancelArmedAtMs >= 0L

    fun begin() {
        baseMs = positionProvider()
        targetMs = baseMs
        lastHapticMs = baseMs
        travelPx = 0f
        farthestPx = 0f
        cancelArmedAtMs = -1L
        started = true
        listener.onDragUpdate(targetMs, 0L)
        listener.onDragChange(true)
    }

    fun update(dx: Float, widthPx: Float, durationMs: Long) {
        if (!started || widthPx <= 0f || durationMs <= 0L) return

        travelPx += dx
        val spanMs = minOf(SEEK_DRAG_SPAN_MS, durationMs)
        val rawTarget = baseMs + (travelPx / widthPx * spanMs).toLong()
        val clamped = rawTarget.coerceIn(0L, durationMs)
        // Hedef sınıra dayandıysa biriken yol da kırpılır: yoksa geri dönerken kullanıcı
        // hiç gitmediği mesafeyi geri almak zorunda kalırdı.
        if (clamped != rawTarget) travelPx = (clamped - baseMs).toFloat() / spanMs * widthPx
        targetMs = clamped

        listener.onDragUpdate(clamped, clamped - baseMs)

        if (abs(clamped - lastHapticMs) >= SEEK_DRAG_HAPTIC_STEP_MS) {
            lastHapticMs = clamped
            listener.onTick()
        }
        updateCancel()
    }

    fun end(commit: Boolean) {
        val cancelled = cancelArmed
        if (cancelled) {
            cancelArmedAtMs = -1L
            listener.onCancelArmed(false)
        }
        if (commit && !cancelled && targetMs != baseMs) listener.onCommit(targetMs)
        started = false
        listener.onDragChange(false)
    }

    /**
     * **Jest iptal edildi** (coroutine iptali, sistem devralması): sarma **uygulanmaz**.
     *
     * `finally`'den çağrılır; başlamamış bir jest için hiçbir şey yayınlamaz (ekranı
     * gereksiz yere "sürükleniyor"dan çıkarmaya çalışmak, sonraki jestin bayrağını
     * ezebilirdi).
     */
    fun abort() {
        if (!started) return
        end(commit = false)
    }

    // Sürükleme başlangıcından iyice uzaklaşıp geri gelmek, sarmayı çağırmayı teklif eder:
    // orada bırakmak oynatmayı olduğu yerde bırakır. Teklif bir süre sonra düşer.
    private fun updateCancel() {
        farthestPx = maxOf(farthestPx, abs(travelPx))
        val now = listener.nowMs()
        val back = farthestPx >= undoAwayPx && abs(travelPx) <= undoBackPx
        val armed = cancelArmed
        when {
            back && !armed -> {
                cancelArmedAtMs = now
                listener.onConfirm()
                listener.onCancelArmed(true)
            }

            armed && (!back || now - cancelArmedAtMs > SEEK_CANCEL_WINDOW_MS) -> {
                cancelArmedAtMs = -1L
                farthestPx = abs(travelPx)
                listener.onCancelArmed(false)
            }
        }
    }
}

/**
 * Oynatıcının **o andaki** konumu; oynatıcı yoksa son yoklamaya düşer.
 *
 * Neden ayrı bir tip: `playerDragGestures` bir `() -> Long` alıyor ve bu sağlayıcı
 * `rememberUpdatedState` içinde yaşıyor; ham `positionMs` verildiğinde taban 250 ms'e kadar
 * eski olabiliyordu (denetim `player-ui.md` #5). Sarmalama burada, tek yerde: ekran
 * `PlayerPosition(playerPosition = { controller?.currentPosition }, polledPosition = { positionMs })`
 * verir, taban daima canlı konumdan okunur.
 */
internal class PlayerPosition(
    private val playerPosition: () -> Long?,
    private val polledPosition: () -> Long,
) : () -> Long {
    override fun invoke(): Long = playerPosition()?.takeIf { it >= 0L } ?: polledPosition()
}
