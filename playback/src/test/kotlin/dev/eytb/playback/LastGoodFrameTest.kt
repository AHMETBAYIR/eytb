package dev.eytb.playback

import androidx.media3.common.Player
import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Hata anındaki yazım **başka videoya sızamaz** (denetim P0, yanlış veri).
 *
 * Cihazdaki hata: "son sağlam kare" öğe değişiminde sıfırlanmıyordu. A oynarken (14. dakika)
 * B'ye geçilip B oynamadan hata gelirse `onPlayerError`, A'nın konumunu — ya da A bittiyse
 * `Finished` — **B'nin** geçmiş satırına yazıyordu: çocuk B'yi hiç izmemişken "kaldığı yer"
 * ya da "bitirdi" görüyordu.
 *
 * İki savunma, ikisi de test altında:
 * 1. kare **video kimliğiyle** tutulur ([LastGoodFrame.frameFor]): başka videonun karesi yok sayılır,
 * 2. servis her öğe değişiminde (hazırlama, durdurma hunisi, bitiş) kareyi unutur — servis
 *    JVM'de kurulamadığı için bu çağrılar gövde metniyle kilitlenir (bkz. `ForegroundTeardownTest`).
 *
 * `Skip`/`Position`/`Finished` kuralları değişmez: karar hâlâ [PlaybackResumePolicy.writeOnError].
 */
class LastGoodFrameTest {

    private val profil = ProfileId.DEFAULT
    private val kanal = ChannelId("UCkanal")
    private val a = VideoId("video-A")
    private val b = VideoId("video-B")
    private val sure = 600_000L

    /** `recordResumeOnError`'ün yazma çekirdeği: karar karede, uygulama depoda. */
    private fun WatchStore.hataYaz(frame: LastGoodFrame, video: VideoId, id: String) {
        frame.writeOnError(videoId = id, durationMs = sure)
            .positionOrNull()
            ?.let { record(profil, video, kanal, "video", sure, it) }
    }

    @Test
    fun `A dan B ye geciste B nin hatasi A nin konumunu yazmaz`() {
        val store = WatchStore()
        store.record(profil, b, kanal, "B", sure, 5_000L) // B'yi daha önce 5 sn izlemiş
        val frame = LastGoodFrame()
        frame.remember("video-A", 120_000L, Player.STATE_READY) // A oynarken son sağlam kare

        // A→B: B hazırlandı, henüz oynamadan `onPlayerError` (oynatıcı IDLE).
        store.hataYaz(frame, b, "video-B")

        assertEquals(ResumeWrite.Skip, frame.writeOnError(videoId = "video-B", durationMs = sure), "B'ye ait kare yok: hiç yazma")
        assertEquals(5_000L, store.row(profil, b)?.positionMs, "B'nin satırı dokunulmadan kalmalı")
    }

    @Test
    fun `A nin bitisi B yi bitirilmis yapmaz`() {
        val store = WatchStore()
        store.record(profil, b, kanal, "B", sure, 5_000L)
        val frame = LastGoodFrame()
        frame.remember("video-A", sure - 1_000L, Player.STATE_READY) // A'nın sonu: tolerans içinde

        store.hataYaz(frame, b, "video-B")

        assertFalse(store.row(profil, b)?.isFinished == true, "B bitmiş yazılmamalı")
        assertEquals(5_000L, store.row(profil, b)?.positionMs)
    }

    @Test
    fun `ayni videoda hata konumu yazar`() {
        val store = WatchStore()
        val frame = LastGoodFrame()
        frame.remember("video-A", 240_000L, Player.STATE_READY)

        store.hataYaz(frame, a, "video-A")

        assertEquals(ResumeWrite.Position(240_000L), frame.writeOnError(videoId = "video-A", durationMs = sure), "parity #10: 4. dakikada kopan ağ yerini kaybettirmez")
        assertEquals(240_000L, store.row(profil, a)?.positionMs)
    }

    @Test
    fun `IDLE kare sayilmaz ve unutulan kare yazmaz`() {
        val frame = LastGoodFrame()
        frame.remember("video-A", 7_000L, Player.STATE_IDLE)
        assertEquals(ResumeWrite.Skip, frame.writeOnError(videoId = "video-A", durationMs = sure))

        frame.remember("video-A", 7_000L, Player.STATE_READY)
        frame.forget()
        assertNull(frame.frameFor("video-A"))
        assertEquals(ResumeWrite.Skip, frame.writeOnError(videoId = "video-A", durationMs = sure))
    }

    @Test
    fun `oge degisince servis kareyi unutur`() {
        assertTrue("lastGoodFrame.forget()" in govde("private fun applyResolution("), "hazırlama = öğe değişimi: kare unutulmalı")
        assertTrue("lastGoodFrame.forget()" in govde("private fun stopFunnel("), "durdurma hunisi kareyi unutmalı")
        assertTrue("lastGoodFrame.forget()" in govde("override fun onPlaybackStateChanged("), "bitten sonra kare unutulmalı")
    }

    /** İmzanın gövdesi, süslü parantez sayarak çıkarılır (bkz. `ForegroundTeardownTest`). */
    private fun govde(imza: String): String {
        val metin = kaynak()
        val at = metin.indexOf(imza)
        assertTrue(at >= 0, "imza bulunamadı: $imza")
        val acilis = metin.indexOf('{', at)
        var derinlik = 0
        for (i in acilis until metin.length) {
            when (metin[i]) {
                '{' -> derinlik++
                '}' -> {
                    derinlik--
                    if (derinlik == 0) return metin.substring(acilis, i + 1)
                }
            }
        }
        error("gövde kapanmadı: $imza")
    }

    /** Gradle testleri modül dizininden koşar; kök `settings.gradle.kts` ile bulunur. */
    private fun kaynak(): String {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        val dosya = dir?.let { File(it, "playback/src/main/kotlin/dev/eytb/playback/PlaybackService.kt") }
        assertTrue(dosya?.isFile == true, "kaynak bulunamadı: ${dosya?.absolutePath}")
        return dosya!!.readText()
    }
}
