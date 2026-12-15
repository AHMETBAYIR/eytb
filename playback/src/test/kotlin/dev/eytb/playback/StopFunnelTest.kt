package dev.eytb.playback

import androidx.media3.common.Player
import com.google.common.util.concurrent.MoreExecutors
import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Durdurma hunisinin **karar tablosu** — "normal çıkış konumu kaydeder" (denetim P1).
 *
 * Cihazdaki kayıp: istemci `ACTION_STOP`'tan **önce** `stop()` çağırıyordu; oynatıcı
 * IDLE'a düşüyor, huninin `recordResume()`'ü `write(IDLE)` → `Skip` üretiyor ve "kaldığı
 * yer" 10 sn'lik döngünün son yazdığına kalıyordu — her normal çıkışta.
 *
 * Tablo, üretimdeki parçaların **dizisi** üzerinde koşar: istemci dizisi ([StopSequence]) →
 * sahte oturum → servis hunisi ([StopFunnel]) → gerçek [PlaybackResumePolicy] → gerçek
 * [WatchStore]. Bir kopya üzerinde değil; hangi adım yanlış sırayla koşarsa satır onu gösterir.
 *
 * Değişmeyen kurallar (parity #3, #10): canlı yayın yazılmaz, IDLE/ENDED dokunmaz, sonun
 * toleransı bitmiş yazar.
 */
class StopFunnelTest {

    private val profil = ProfileId.DEFAULT
    private val kanal = ChannelId("UCkanal")
    private val video = VideoId("video-1")
    private val sure = 600_000L // 10 dakika

    /** Oynatıcı ekranından çıkışın uçtan uca yolu; komutun bittiği de dahil. */
    private fun cikisYap(player: FakePlayer, store: WatchStore): List<String> {
        val events = CopyOnWriteArrayList<String>()
        val service = FakeService(player, store, profil, video, kanal)
        val future = FakeControllerFuture(events)
        val link = FakeControllerLink(events, service)
        future.complete(link)
        StopSequence(future, MoreExecutors.directExecutor()).run()
        link.completeCommand()
        return events
    }

    @Test
    fun `oynarken cikis son konumu yazar`() {
        val store = WatchStore()
        // 10 sn'lik döngünün son yazdığı konum (110 sn); çıkış anında oynatıcı 123 sn'de.
        store.record(profil, video, kanal, "video", sure, 110_000L)
        val player = FakePlayer(positionMs = 123_000L, durationMs = sure, playbackState = Player.STATE_READY)

        val events = cikisYap(player, store)

        assertEquals(
            123_000L,
            store.row(profil, video)?.positionMs,
            "normal çıkış son konumu kaydeder: 10 sn'lik kayıp yok",
        )
        assertEquals(listOf("sendStop", "release"), events, "istemci oynatıcıyı durdurmaz: durduran servisin hunisi")
    }

    @Test
    fun `duraklatilmis videodan cikis konumu yazar`() {
        val store = WatchStore()
        store.record(profil, video, kanal, "video", sure, 100_000L)
        // Duraklatma READY'dir (IDLE değil): kullanıcı videoyu bıraktı, konum gerçek.
        val player = FakePlayer(positionMs = 250_000L, durationMs = sure, playbackState = Player.STATE_READY)

        cikisYap(player, store)

        assertEquals(250_000L, store.row(profil, video)?.positionMs)
    }

    @Test
    fun `bos oynaticidan cikis yazmaz`() {
        val store = WatchStore()
        store.record(profil, video, kanal, "video", sure, 110_000L)
        val player = FakePlayer(positionMs = 0L, durationMs = sure, playbackState = Player.STATE_IDLE)

        cikisYap(player, store)

        assertEquals(110_000L, store.row(profil, video)?.positionMs, "IDLE: dokunma")
    }

    @Test
    fun `canli yayindan cikis yazmaz`() {
        val store = WatchStore()
        val player = FakePlayer(
            positionMs = 45_000L,
            durationMs = 0L,
            playbackState = Player.STATE_READY,
            isLive = true,
        )

        cikisYap(player, store)

        assertNull(store.row(profil, video), "canlı yayının konumu kaydedilmez (ticket 37)")
    }

    @Test
    fun `sonun_toleransinda_cikis_bitmis_yazar`() {
        val store = WatchStore()
        val player = FakePlayer(positionMs = sure - 1_000L, durationMs = sure, playbackState = Player.STATE_READY)

        cikisYap(player, store)

        assertEquals(sure, store.row(profil, video)?.positionMs, "bitmeye 1.5 sn kala çıkış = bitmiş (player-core #6)")
        assertTrue(store.row(profil, video)?.isFinished == true)
    }
}
