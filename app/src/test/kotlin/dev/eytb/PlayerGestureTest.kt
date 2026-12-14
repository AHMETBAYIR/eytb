package dev.eytb

import dev.eytb.ui.flow.ui.components.videoplayer.gesture.ActivityWindowBrightness
import dev.eytb.ui.flow.ui.components.videoplayer.gesture.BRIGHTNESS_OVERRIDE_NONE
import dev.eytb.ui.flow.ui.components.videoplayer.gesture.PlayerPosition
import dev.eytb.ui.flow.ui.components.videoplayer.gesture.PlayerSeekDrag
import dev.eytb.ui.flow.ui.components.videoplayer.gesture.WindowBrightness
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Oynatıcı jestleri — denetim `player-ui.md` #2, #3, #4, #5.
 *
 * Bu dört bulgunun ortak yanı: **kopyalanan jest kodundan düşen koruma blokları**. Hepsi
 * emülatörsüz kanıtlanabilir olduğu için davranış burada kilitleniyor; mutlu yol (sürükle,
 * bırak, sar) tek başına hiçbirini yakalamıyordu.
 */
class PlayerGestureTest {

    /** Jestin ekrana yayınladığı şey. `scrubbing` bayrağı burada `dragging` olarak duruyor. */
    private class Recorder(var clockMs: Long = 1_000L) : PlayerSeekDrag.Listener {
        var dragging = false
        var armed = false
        var commits = 0
        var committedToMs = -1L
        var targetMs = -1L
        var ticks = 0

        override fun onDragChange(dragging: Boolean) {
            this.dragging = dragging
        }

        override fun onDragUpdate(targetMs: Long, deltaMs: Long) {
            this.targetMs = targetMs
        }

        override fun onCancelArmed(armed: Boolean) {
            this.armed = armed
        }

        override fun onCommit(targetMs: Long) {
            commits++
            committedToMs = targetMs
        }

        override fun onTick() {
            ticks++
        }

        override fun nowMs(): Long = clockMs
    }

    private fun drag(position: () -> Long, recorder: Recorder) =
        PlayerSeekDrag(
            positionProvider = position,
            undoAwayPx = 200f,
            undoBackPx = 60f,
            listener = recorder,
        )

    /**
     * `player-ui.md` #2 — yarıda kesilen sürükleme `scrubbing`'i kalıcı bırakıyordu.
     *
     * Bir sistem devralması (telefon araması, geri jesti) pointer coroutine'ini **doğrudan**
     * iptal eder: ne `onDragEnd` ne `onDragCancel` çalışır (upstream #906). O yüzden jestin
     * `finally`'si [PlayerSeekDrag.abort]'u çağırıyor. Burada kanıtlanan: aborted jest
     * (a) ekranı "sürükleniyor"da bırakmaz, (b) `scrubbing` yüzünden susan konum yoklamasını
     * geri açar, (c) sarmayı **uygulamaz** (bırakılmayan bir parmak sarma yapmamalı) ve
     * (d) bir sonraki jest temiz başlar.
     */
    @Test
    fun `iptal edilen jest oyuncuyu birakmaz`() {
        val recorder = Recorder()
        val gesture = drag({ 60_000L }, recorder)

        gesture.begin()
        assertTrue(recorder.dragging, "jest başladığında ekran sürükleniyor olmalı")
        gesture.update(dx = 300f, widthPx = 1_000f, durationMs = 600_000L)
        assertTrue(gesture.started)
        assertTrue(recorder.targetMs > 60_000L, "sağa sürükleme ileri sarmalı")

        // Coroutine iptal edildi: `finally` bunu çağırıyor.
        gesture.abort()

        assertFalse(gesture.started, "jest bırakılmadı; sonraki sürükleme 'başlamış' sanılır")
        assertFalse(recorder.dragging, "`scrubbing` açık kaldı: konum yoklaması susar, kontroller gizlenmez")
        assertEquals(0, recorder.commits, "iptal edilen jest sarma **uygulamamalı**")
        assertEquals(60_000L, gesture.baseMs)

        // Aynı nesne ikinci kez: toparlanmış mı?
        gesture.begin()
        assertTrue(gesture.started)
        assertTrue(recorder.dragging)
        gesture.end(commit = false)
        assertEquals(0, recorder.commits)
    }

    /** Aynı iptal yolu, "vazgeç" teklifi açıkken: teklif de kapanmalı. */
    @Test
    fun `iptal edilen jest vazgec teklifini de kapatir`() {
        val recorder = Recorder()
        val gesture = drag({ 60_000L }, recorder)

        gesture.begin()
        gesture.update(dx = 300f, widthPx = 1_000f, durationMs = 600_000L)
        gesture.update(dx = -240f, widthPx = 1_000f, durationMs = 600_000L)
        assertTrue(recorder.armed, "başlangıca dönüş vazgeç teklifini açmalı")

        gesture.abort()

        assertFalse(recorder.armed, "iptal edilen jestte teklif ekranda kaldı")
        assertFalse(recorder.dragging)
        assertEquals(0, recorder.commits)
    }

    /**
     * `player-ui.md` #5 — taban 250 ms'lik yoklamadan (en fazla 250 ms eski) okunuyordu.
     *
     * Sürükleme başlarken asıl kaynak `positionMs` değil, oynatıcının o andaki konumu;
     * yavaş bir sürükleme bu yüzden ilk karede sıçrıyordu. Taban **her** jest başlangıcında
     * bir kez okunur ve sürükleme boyunca sabit kalır (canlı konum ilerlese bile hedef
     * tabandan ölçülür, yoksa sarma kendi kendini kovalar).
     */
    @Test
    fun `surukleme canli konumdan devam eder`() {
        var polledMs = 1_000L // 250 ms'de bir yazılan, o an eski olan değer
        var playerMs = 5_000L // oynatıcının o andaki konumu
        val position =
            PlayerPosition(
                playerPosition = { playerMs },
                polledPosition = { polledMs },
            )

        assertEquals(5_000L, position(), "sağlayıcı yoklamayı değil canlı konumu vermeli")

        val recorder = Recorder()
        val gesture = drag(position, recorder)
        gesture.begin()

        assertEquals(5_000L, gesture.baseMs, "taban yoklamadan okundu — ilk kare sıçrar")
        assertEquals(5_000L, recorder.targetMs)

        // Yavaş sürükleme: oynatıcı ilerledi, taban **değişmemeli**.
        playerMs = 6_000L
        gesture.update(dx = 100f, widthPx = 1_000f, durationMs = 600_000L)
        assertEquals(5_000L, gesture.baseMs, "taban jest sırasında kaymamalı")
        assertEquals(14_000L, gesture.targetMs, "hedef tabandan ölçülür: 100/1000 × 90 sn")

        // İkinci jest **yeni** canlı konumdan başlar.
        gesture.end(commit = true)
        assertEquals(14_000L, recorder.committedToMs)
        gesture.begin()
        assertEquals(6_000L, gesture.baseMs)

        // Oynatıcı yokken (henüz bağlanmadı) yoklamaya düşer.
        assertEquals(1_000L, PlayerPosition(playerPosition = { null }, polledPosition = { polledMs })())
    }

    private class FakeWindow(var level: Float = 0.5f) : WindowBrightness {
        var writes = 0

        override fun read(): Float = level

        override fun write(level: Float) {
            this.level = level
            writes++
        }
    }

    /**
     * `player-ui.md` #4 — `screenBrightness` hiç geri verilmiyordu.
     *
     * Parlaklık **pencereye** yazılır ve uygulama tek penceredir: jest ekranı kıstıysa
     * oynatıcıdan çıkınca ana ekran da — veli PIN ekranı dahil — kısık kalıyordu. Kapanışta
     * yazılan değer Android'in "bu pencere karışmıyor" sabitidir (`BRIGHTNESS_OVERRIDE_NONE`,
     * -1), yani sistem parlaklığı geri döner.
     */
    @Test
    fun `cikista parlaklik geri verilir`() {
        val window = FakeWindow()

        // Jest parlaklığı kıstı (`applyBrightnessDrag` → `write`).
        window.write(0.08f)
        assertEquals(0.08f, window.read(), "jest parlaklığı 0.08'e çekmeliydi")
        assertTrue(BRIGHTNESS_OVERRIDE_NONE < 0f, "otomatik = negatif olmalı")

        // Oynatıcıdan çıkış: `EytbPlayerScreen`'in `DisposableEffect` `onDispose`'u.
        window.restore()

        assertEquals(-1f, window.read(), "pencerede -1 kalmadı: parlaklık uygulamada takılı kaldı")
        assertEquals(
            android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE,
            window.read(),
            "geri verilen değer Android'in 'karışmıyor' sabiti olmalı",
        )
        assertEquals(BRIGHTNESS_OVERRIDE_NONE, window.read(), "sabit ile Android sabiti ayrıştı")

        // Yazacak pencere yoksa da ne okuma ne geri verme patlar (oynatıcı ekranı etkinlik
        // çözülürken kapanabilir).
        assertEquals(BRIGHTNESS_OVERRIDE_NONE, ActivityWindowBrightness(null).read(), "pencere yokken okuma otomatiğe düşmeli")
        ActivityWindowBrightness(null).restore()
    }
}
