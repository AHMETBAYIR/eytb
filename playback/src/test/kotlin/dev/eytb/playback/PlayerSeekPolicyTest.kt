package dev.eytb.playback

import androidx.media3.common.C
import androidx.media3.common.Player
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Oynatıcının bitiş ve seek politikası (parite planı P5).
 *
 * Üç iddia:
 * 1. "Bitti" **oynatıcının kendi durumundan** türetilir; konumdan tahmin edilmez.
 * 2. Bitişte oynat/duraklat düğmesi **baştan başlatır** (ölü düğme değil).
 * 3. Süre bilinmiyorken seek isteği **yutulur** — `coerceIn(0, 0)` yüzünden videoyu
 *    başa sarmak, kullanıcının istediğinin tersiydi (denetim `player-core.md` #5).
 */
class PlayerSeekPolicyTest {

    private val duration = 300_000L

    // --------------------------------------------------------------- bitiş

    @Test
    fun `STATE_ENDED bitti demektir`() {
        assertTrue(
            PlayerSeekPolicy.ended(
                playbackState = Player.STATE_ENDED,
                isPlaying = false,
                positionMs = duration,
                durationMs = duration,
            ),
        )
    }

    @Test
    fun `sure bilinmiyorken bitis tahmin edilmez`() {
        // `STATE_ENDED` gelmeden "bitti" demek, yeni açılmış videoda "tekrar oynat"
        // göstermek olurdu (denetim `player-ui.md` #1'in şikâyeti tam buydu).
        assertFalse(
            PlayerSeekPolicy.ended(
                playbackState = Player.STATE_BUFFERING,
                isPlaying = false,
                positionMs = 0L,
                durationMs = C.TIME_UNSET,
            ),
        )
        assertFalse(
            PlayerSeekPolicy.ended(
                playbackState = Player.STATE_READY,
                isPlaying = false,
                positionMs = 1_000L,
                durationMs = 0L,
            ),
        )
    }

    @Test
    fun `son karede duraklatilmis video bitti sayilir`() {
        assertTrue(
            PlayerSeekPolicy.ended(Player.STATE_READY, isPlaying = false, positionMs = duration, durationMs = duration),
        )
        assertTrue(
            PlayerSeekPolicy.ended(Player.STATE_READY, isPlaying = false, positionMs = duration + 5, durationMs = duration),
        )
    }

    @Test
    fun `ortada duraklatilmis video bitmedi`() {
        assertFalse(
            PlayerSeekPolicy.ended(Player.STATE_READY, isPlaying = false, positionMs = duration / 2, durationMs = duration),
        )
    }

    @Test
    fun `sonun toleransinda duraklatma bitti sayilir`() {
        // Yazma politikası da (`PlaybackResumePolicy.write`) bu noktayı "bitmiş" yazıyor,
        // yani oynatmak baştan başlamalı: ikon ile eylem aynı şeyi söylemeli.
        assertTrue(
            PlayerSeekPolicy.ended(
                Player.STATE_READY,
                isPlaying = false,
                positionMs = duration - PlaybackResumePolicy.END_TOLERANCE_MS,
                durationMs = duration,
            ),
        )
    }

    @Test
    fun `oynarken sonun toleransinda bitmedi`() {
        assertFalse(
            PlayerSeekPolicy.ended(
                Player.STATE_READY,
                isPlaying = true,
                positionMs = duration - PlaybackResumePolicy.END_TOLERANCE_MS,
                durationMs = duration,
            ),
        )
    }

    // ------------------------------------------------------- oynat/duraklat

    @Test
    fun `bitiste oynat dugmesi bastan baslatir`() {
        assertEquals(
            PlayAction.Restart,
            PlayerSeekPolicy.playAction(ended = true, isPlaying = false),
        )
    }

    @Test
    fun `bitmemis videoda dugme oynat ve duraklat arasinda gecer`() {
        assertEquals(PlayAction.Pause, PlayerSeekPolicy.playAction(ended = false, isPlaying = true))
        assertEquals(PlayAction.Play, PlayerSeekPolicy.playAction(ended = false, isPlaying = false))
    }

    // ----------------------------------------------------------------- seek

    @Test
    fun `sure bilinmiyorken seek yutulur`() {
        // Denetim `player-core.md` #5: `coerceIn(0, 0)` videoyu başa sarıyordu.
        assertEquals(SeekTarget.Ignore, PlayerSeekPolicy.seekTarget(requestedMs = 60_000, durationMs = 0))
        assertEquals(SeekTarget.Ignore, PlayerSeekPolicy.seekTarget(requestedMs = 60_000, durationMs = C.TIME_UNSET))
        assertEquals(SeekTarget.Ignore, PlayerSeekPolicy.seekTarget(requestedMs = 0, durationMs = 0))
    }

    @Test
    fun `seek sureye kirpilir`() {
        assertEquals(SeekTarget.Position(60_000), PlayerSeekPolicy.seekTarget(60_000, duration))
        assertEquals(SeekTarget.Position(duration), PlayerSeekPolicy.seekTarget(duration + 10_000, duration))
        assertEquals(SeekTarget.Position(0), PlayerSeekPolicy.seekTarget(-10_000, duration))
    }

    @Test
    fun `serit bilinmeyen surada belirsiz cizilir`() {
        assertNull(PlayerSeekPolicy.progressFraction(positionMs = 0, durationMs = 0))
        assertEquals(0.5f, PlayerSeekPolicy.progressFraction(positionMs = duration / 2, durationMs = duration))
        assertEquals(0f, PlayerSeekPolicy.progressFraction(positionMs = 0, durationMs = duration))
        assertEquals(1f, PlayerSeekPolicy.progressFraction(positionMs = duration * 2, durationMs = duration))
    }

    @Test
    fun `sure bilinmiyorken serit suruklenemez`() {
        assertFalse(PlayerSeekPolicy.seekable(0))
        assertFalse(PlayerSeekPolicy.seekable(C.TIME_UNSET))
        assertTrue(PlayerSeekPolicy.seekable(1))
    }
}
