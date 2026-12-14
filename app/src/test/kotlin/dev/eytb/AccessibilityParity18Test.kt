package dev.eytb

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import dev.eytb.ui.flow.ui.components.shared.card.cardCaption
import dev.eytb.ui.flow.ui.components.videoplayer.controls.SKIP_STEP_SECONDS
import dev.eytb.ui.flow.ui.components.videoplayer.controls.playPauseLabel
import dev.eytb.ui.flow.ui.components.videoplayer.controls.skipLabel
import dev.eytb.ui.flow.ui.components.videoplayer.controls.subtitleToggleableState
import dev.eytb.ui.flow.ui.components.videoplayer.controls.subtitleToggleRole
import dev.eytb.ui.flow.ui.components.videoplayer.controls.transportRole
import dev.eytb.ui.flow.ui.components.videoplayer.gesture.DOUBLE_TAP_SEEK_WINDOW_MS
import dev.eytb.ui.flow.ui.components.videoplayer.gesture.SeekTapAccumulator
import dev.eytb.ui.flow.ui.components.videoplayer.gesture.SeekTapZone
import dev.eytb.ui.flow.ui.components.videoplayer.gesture.seekTapZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Parite #18 — **erişilebilirlik/semantik** (`feed-cards.md` #4 + `player-ui.md` #7, #8, #9).
 *
 * Kanıt **durum düzeyinde**: künye metni, rol ve işaret durumu saf fonksiyonlar olarak
 * çıkabiliyor, çift dokunma birikimi de öyle. Compose semantik ağacını (TalkBack'in gördüğü
 * düğüm sayısı) okumak `androidTest` + cihaz gerektirir; bu depoda o bağımlılık yok, bu yüzden
 * ağacın **içeriğini** üreten yeri kilitliyoruz: aynı bilgi ikinci kez üretilirse metin
 * tekrar eder, düğüm de iki kez okur.
 */
class AccessibilityParity18Test {
    // ---------------------------------------------------------------- kart künyesi

    @Test
    fun `kart kunyesi tek kez okunur`() {
        val caption =
            cardCaption(
                title = "Kediler",
                channel = "Kanal",
                date = "3 gün önce",
                duration = "12:34",
            )

        // Sıra (ticket 68): başlık → kanal → tarih → süre.
        assertEquals("Kediler, Kanal, 3 gün önce, 12:34", caption)
        // Başlık künyede **bir** kez geçer: thumbnail'ın `contentDescription`'ı artık yok,
        // satır da bu tek metni yayıyor. (Bugün: aynı başlık iki kez okunuyordu.)
        assertEquals(1, caption.split("Kediler").size - 1)
        assertEquals(1, caption.split("Kanal").size - 1)
    }

    @Test
    fun `kart kunyesi yinelenen parcayi ikinci kez yazmaz`() {
        // Kanal adı hem ikinci alanda hem tarihte geçerse bir kez kalır.
        assertEquals("Kanal", cardCaption(title = "Kanal", channel = "Kanal"))
        // Bilinmeyen süre (`--:--`) künyeye hiç girmez: "süre yok" diye okunmaz.
        assertEquals("Kediler", cardCaption(title = "Kediler", duration = "--:--"))
        assertEquals("Kediler", cardCaption(title = "Kediler", channel = "  ", date = null, duration = null))
    }

    // ---------------------------------------------------------------- taşıma düğmeleri

    @Test
    fun `tasima dugmeleri rol ve etiket tasir`() {
        // Rol: üç düğme de "düğme" diye anons edilir.
        assertEquals(Role.Button, transportRole())

        // Oynat/duraklat: dört durum, dört **farklı** ad, hiçbiri boş değil.
        val labels =
            listOf(
                playPauseLabel(buffering = true, hasEnded = false, isPlaying = false),
                playPauseLabel(buffering = false, hasEnded = true, isPlaying = false),
                playPauseLabel(buffering = false, hasEnded = false, isPlaying = true),
                playPauseLabel(buffering = false, hasEnded = false, isPlaying = false),
            )
        assertTrue(labels.none { it.isBlank() })
        assertEquals(labels.size, labels.toSet().size)

        // ±10 sn: sayı düğmenin üstünde yazan sayıyla aynı, yön adında.
        assertEquals("10 saniye geri", skipLabel(SKIP_STEP_SECONDS, forward = false))
        assertEquals("10 saniye ileri", skipLabel(SKIP_STEP_SECONDS, forward = true))
        assertNotEquals(skipLabel(SKIP_STEP_SECONDS, forward = true), skipLabel(SKIP_STEP_SECONDS, forward = false))
    }

    // ---------------------------------------------------------------- altyazı anahtarı

    @Test
    fun `altyazi anahtari isaretlenebilir olarak duyurulur`() {
        // İşaret durumu: TalkBack "işaretli" / "işaretli değil" der.
        assertEquals(ToggleableState(true), subtitleToggleableState(enabled = true))
        assertEquals(ToggleableState(false), subtitleToggleableState(enabled = false))
        assertNotEquals(subtitleToggleableState(true), subtitleToggleableState(false))
        // Rol: sıradan düğme değil, aç/kapa anahtarı.
        assertEquals(Role.Switch, subtitleToggleRole())
        assertNotEquals(transportRole(), subtitleToggleRole())
    }

    // ---------------------------------------------------------------- çift dokunma

    @Test
    fun `cift dokunma ayni bolgeye duser`() {
        val width = 300f
        // Geometri: ilk üçte bir geri, son üçte bir ileri, orta oynat/duraklat.
        assertEquals(SeekTapZone.BACK, seekTapZone(x = 20f, width = width))
        assertEquals(SeekTapZone.CENTER, seekTapZone(x = 150f, width = width))
        assertEquals(SeekTapZone.FORWARD, seekTapZone(x = 280f, width = width))

        val taps = SeekTapAccumulator()
        // İlk dokunuş sağ yanda: pencere açılır, bölge FORWARD.
        assertEquals(SeekTapZone.FORWARD, taps.tap(x = 290f, width = width, nowMs = 1_000L))
        // İkinci dokunuş 400 ms sonra, sınırın ÖTE tarafında (geometrisi CENTER):
        // pencere açık olduğu için yine FORWARD — çift dokunma aynı bölgeye düşer.
        assertEquals(SeekTapZone.FORWARD, taps.tap(x = 195f, width = width, nowMs = 1_400L))
        // Pencere dolduktan sonra (800 ms sonra) yeni dokunuş kendi bölgesini açar.
        assertEquals(
            SeekTapZone.CENTER,
            taps.tap(x = 195f, width = width, nowMs = 1_000L + DOUBLE_TAP_SEEK_WINDOW_MS + 1L),
        )

        // Aynı bölgede peş peşe iki dokunuş da aynı bölgede sayılır (birikim).
        val left = SeekTapAccumulator()
        assertEquals(SeekTapZone.BACK, left.tap(x = 30f, width = width, nowMs = 5_000L))
        assertEquals(SeekTapZone.BACK, left.tap(x = 40f, width = width, nowMs = 5_500L))
        // `reset()` pencereyi kapatır: oynatıcıdan çıkıp dönünce eski bölge taşınmaz.
        left.reset()
        assertEquals(SeekTapZone.CENTER, left.tap(x = 150f, width = width, nowMs = 5_600L))
    }
}
