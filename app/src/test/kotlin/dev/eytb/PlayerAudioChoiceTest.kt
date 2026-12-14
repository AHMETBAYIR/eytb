package dev.eytb

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * Ses parçası seçimi — "menüde satır var ama ses değişmiyor" arızasının kilidi.
 *
 * İki kural da burada pinlendi: (1) menü satırı canlı grupta **bulunuyorsa** seçim o grubun
 * o parçasına yazılır; (2) bulunmuyorsa (grup bayat, video değişti) **hiçbir şey yazılmaz**
 * ve önceki override temizlenir — "seçim tutmuş gibi görünüp tutmaması" bu projede yasak
 * desen.
 */
class PlayerAudioChoiceTest {

    private val mpdAudio =
        PlayerAudioChoice.LiveAudioGroup(
            groupId = "audio/mpd",
            languages = listOf("tr", "en"),
        )

    @Test
    fun `ses parcasi secimi uygulanir`() {
        val decision =
            PlayerAudioChoice.decide(
                live = listOf(mpdAudio),
                wantedIdentity = mpdAudio.identity,
                trackIndex = 1,
            )

        // Tek satır: **canlı** grubun kimliği, seçilen indeks ve yeniden hazırlamaya
        // dayanıklı dil tercihi (`setPreferredAudioLanguage` buradan yazılıyor).
        assertEquals(PlayerAudioChoice.Decision.Apply("audio/mpd", 1, "en"), decision)
    }

    @Test
    fun `bulunamazsa temizlenir`() {
        // 1) Grup bayat: kimlik eşleşmiyor (yeniden hazırlama grubu yeniden üretti).
        val stale =
            PlayerAudioChoice.decide(
                live = listOf(mpdAudio),
                wantedIdentity =
                    PlayerAudioChoice.LiveAudioGroup("audio/eski", listOf("tr", "en")).identity,
                trackIndex = 1,
            )
        assertEquals(PlayerAudioChoice.Decision.Clear, stale)

        // 2) Kimlik eşleşiyor ama parça indeksi grubun dışında: uydurma indeks yazılmaz.
        val outOfRange =
            PlayerAudioChoice.decide(
                live = listOf(mpdAudio),
                wantedIdentity = mpdAudio.identity,
                trackIndex = 7,
            )
        assertEquals(PlayerAudioChoice.Decision.Clear, outOfRange)

        // 3) Hiç ses grubu yok: oynatıcı henüz hazır değil → temizle.
        assertEquals(
            PlayerAudioChoice.Decision.Clear,
            PlayerAudioChoice.decide(emptyList(), mpdAudio.identity, 0),
        )

        // 4) Kimlik yok (menü satırı künyesiz): temizle.
        assertNull(
            (PlayerAudioChoice.decide(listOf(mpdAudio), null, 0) as? PlayerAudioChoice.Decision.Apply),
        )
    }
}
