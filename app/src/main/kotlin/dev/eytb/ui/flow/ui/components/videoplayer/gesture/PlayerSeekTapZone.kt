/*
 * Kaynak: Flow (GPL-3.0), ui/components/videoplayer/gesture/DoubleTapSeekZones.kt
 * eytb'ye uyarlanmıştır: `TapZone` adları, birikim sınıfı (eytb'de yoktu).
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.videoplayer.gesture

/**
 * Dokunuşun oynatıcı genişliğinde düştüğü bölge (`FW DoubleTapSeekZones.kt` `TapZone`'nun
 * eytb karşılığı: Flow'un `EDGE` şeridi bizde `PlayerDragGestures` tarafından ayrıca eleniyor,
 * çift dokunma kararında karşılığı yok).
 */
internal enum class SeekTapZone { BACK, CENTER, FORWARD }

/**
 * Aynı bölgede sayılan dokunuş penceresi. Flow: `DOUBLE_TAP_SEEK_WINDOW_MS = 800`.
 *
 * Neden Compose'un çift dokunma zaman aşımı (300 ms) yetmiyor: iki ayrı bölge yan yana
 * durduğunda hızlı ikinci dokunuş, birinci dokunuşun **bölgesine** değil kendi bölgesine
 * düşüyordu — aynı yerde iki kez dokunan çocuk bir geri bir ileri sarıyordu.
 */
internal const val DOUBLE_TAP_SEEK_WINDOW_MS = 800L

/** Dokunuşun bölgesi: ilk/üçte bir dilimler geri, son dilim ileri, orta oynat/duraklat. */
internal fun seekTapZone(
    x: Float,
    width: Float,
): SeekTapZone =
    when {
        width <= 0f -> SeekTapZone.CENTER
        x < width / 3f -> SeekTapZone.BACK
        x > width * 2f / 3f -> SeekTapZone.FORWARD
        else -> SeekTapZone.CENTER
    }

/**
 * Çift dokunma birikimi (`FW TapZone`): pencere açıkken gelen dokunuşlar **pencerenin**
 * bölgesinde sayılır, kendi bölgelerinde değil.
 *
 * Pencere ilk dokunuşta açılır ve ilk dokunuşun bölgesini taşır; pencere kapanınca sıradaki
 * dokunuş yeni bir pencere açar. Böylece aynı yere iki kez dokunmak **her zaman** aynı
 * bölgeye düşer — sınırın hangi tarafında kalındığı sonucu değiştirmez.
 */
internal class SeekTapAccumulator(
    private val windowMs: Long = DOUBLE_TAP_SEEK_WINDOW_MS,
) {
    private var zone: SeekTapZone = SeekTapZone.CENTER
    private var openedAtMs: Long = 0L
    private var open: Boolean = false

    /** Bu dokunuşun hangi bölgede sayılacağını döndürür ve pencereyi yönetir. */
    fun tap(
        x: Float,
        width: Float,
        nowMs: Long,
    ): SeekTapZone {
        val hit = seekTapZone(x, width)
        if (open && nowMs - openedAtMs <= windowMs) return zone
        zone = hit
        openedAtMs = nowMs
        open = true
        return hit
    }

    /** Pencereyi kapatır (oynatıcıdan çıkış, bölge dışı jest): sıradaki dokunuş yeniden açar. */
    fun reset() {
        open = false
    }
}
