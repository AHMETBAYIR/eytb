package dev.eytb.playback

import androidx.media3.common.C
import androidx.media3.common.Player
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * "Kaldığı yer" yazma/okuma sözleşmesi (denetim `docs/parity/PLAN.md` P3).
 *
 * Sınanan değişmezler — her biri cihazda/veride görülmüş bir kayıp:
 * - **süre bilinmiyorken 0 yazılmaz**: canlı yayında süre 0 gelirse satırın ölçüsü silinir
 *   ve satır "Devam et"ten sessizce düşer (`library.md` #3),
 * - **IDLE / ENDED oynatıcıdan konum yazılmaz**: `stop()` + `clearMediaItems()` sonrası
 *   çalışan son yazma 0'ı kaydediyordu (`lifecycle.md` #2),
 * - **sonun toleransı**: bitmeye 1.5 sn kala / %98'de bırakılan video "bitmiş" sayılır,
 *   yoksa açılır açılmaz bitiyordu (`player-core.md` #6),
 * - **konum süreyi aşmaz**, ve okuma tarafı da aynı politikadan geçer.
 */
class PlaybackResumePolicyTest {

    private val sure = 600_000L // 10 dakika

    // ---------------------------------------------------------------- yazma: süre 0

    @Test
    fun `sure_bilinmiyorken_konum_sifirsa_yazilmaz`() {
        val write = PlaybackResumePolicy.write(
            positionMs = 0L,
            durationMs = 0L,
            playbackState = Player.STATE_READY,
        )

        assertEquals(ResumeWrite.Skip, write, "0 konum 'bilinmiyor'dur: satırı silmemeli")
    }

    @Test
    fun `sure_bilinmiyorken_konum_varsa_yalniz_konum_yazilir`() {
        val write = PlaybackResumePolicy.write(
            positionMs = 8_000L,
            durationMs = 0L,
            playbackState = Player.STATE_READY,
        )

        // Süreyi `WatchStore.record` sakladığını koruyarak çözer (`library.md` #3).
        assertEquals(ResumeWrite.Position(8_000L), write)
    }

    @Test
    fun `TIME_UNSET_sure_bilinmiyor_sayilir`() {
        val write = PlaybackResumePolicy.write(
            positionMs = 3_000L,
            durationMs = C.TIME_UNSET,
            playbackState = Player.STATE_BUFFERING,
        )

        assertEquals(ResumeWrite.Position(3_000L), write)
    }

    // ---------------------------------------------------------------- yazma: IDLE / ENDED

    @Test
    fun `IDLE_oynaticidan_konum_yazilmaz`() {
        val write = PlaybackResumePolicy.write(
            positionMs = 42_000L,
            durationMs = sure,
            playbackState = Player.STATE_IDLE,
        )

        assertEquals(
            ResumeWrite.Skip,
            write,
            "boşaltılmış oynatıcının konumu yoktur; yazmak son gerçek değeri 0'a çekerdi",
        )
    }

    @Test
    fun `ENDED_oynaticidan_konum_yazilmaz`() {
        val write = PlaybackResumePolicy.write(
            positionMs = sure,
            durationMs = sure,
            playbackState = Player.STATE_ENDED,
        )

        assertEquals(ResumeWrite.Skip, write, "biten satırı `markFinished` yazar, konum yazımı değil")
    }

    @Test
    fun `duraklatilmis_oynaticidan_konum_yazilir`() {
        // Duraklama IDLE değil: kullanıcı videoyu bıraktı, konum gerçek.
        val write = PlaybackResumePolicy.write(
            positionMs = 120_000L,
            durationMs = sure,
            playbackState = Player.STATE_READY,
        )

        assertEquals(ResumeWrite.Position(120_000L), write)
    }

    // ---------------------------------------------------------------- yazma: normal + son

    @Test
    fun `normal_ilerleme_konum_olarak_yazilir`() {
        val write = PlaybackResumePolicy.write(
            positionMs = 123_000L,
            durationMs = sure,
            playbackState = Player.STATE_READY,
        )

        assertEquals(ResumeWrite.Position(123_000L), write)
    }

    @Test
    fun `sureyi_asan_konum_bitmis_olarak_yazilir`() {
        // Bozuk/gecikmiş bir konum raporu: 11 dakika, 10 dakikalık videoda.
        val write = PlaybackResumePolicy.write(
            positionMs = sure + 60_000L,
            durationMs = sure,
            playbackState = Player.STATE_READY,
        )

        assertEquals(ResumeWrite.Finished(sure), write, "konum süreyi aşamaz: satır bitmiş olur")
    }

    @Test
    fun `bitise_bir_bucuk_saniye_kala_bitmis_yazilir`() {
        val write = PlaybackResumePolicy.write(
            positionMs = sure - 1_000L,
            durationMs = sure,
            playbackState = Player.STATE_READY,
        )

        assertEquals(
            ResumeWrite.Finished(sure),
            write,
            "yoksa video yeniden açıldığında 1 saniye oynayıp bitiyordu (player-core #6)",
        )
    }

    @Test
    fun `yuzde_doksan_sekizde_bitmis_yazilir`() {
        val uzun = 3_600_000L // 1 saat: 1.5 sn'lik tolerans burada çok küçük
        val write = PlaybackResumePolicy.write(
            positionMs = (uzun * 0.985).toLong(),
            durationMs = uzun,
            playbackState = Player.STATE_READY,
        )

        assertEquals(ResumeWrite.Finished(uzun), write)
    }

    @Test
    fun `yuzde_doksan_sekizin_altinda_konum_yazilir`() {
        val uzun = 3_600_000L
        val write = PlaybackResumePolicy.write(
            positionMs = (uzun * 0.95).toLong(),
            durationMs = uzun,
            playbackState = Player.STATE_READY,
        )

        assertEquals(ResumeWrite.Position((uzun * 0.95).toLong()), write, "%95 hâlâ yarıda")
    }

    // ---------------------------------------------------------------- okuma (başlangıç)

    @Test
    fun `okumada_da_sonun_toleransi_uygulanir`() {
        // Bu satır politikadan **önce** yazılmış olabilir: yazma tarafı düzeltilse de
        // diskte kalan eski satırlar için okuma tarafı da toleransı bilmeli.
        assertEquals(0L, PlaybackResumePolicy.resumeStart(sure - 1_000L, sure))
        assertEquals(0L, PlaybackResumePolicy.resumeStart(sure, sure))
        // %95 (bitişten 30 sn) **tolerans dışı**: Flow'un eşiği de bunu baştan başlatmıyor.
        assertEquals(sure - 30_000L, PlaybackResumePolicy.resumeStart(sure - 30_000L, sure))
    }

    @Test
    fun `yarim_saniyelik_bakis_bastan_baslar`() {
        assertEquals(0L, PlaybackResumePolicy.resumeStart(300L, sure))
        assertEquals(30_000L, PlaybackResumePolicy.resumeStart(30_000L, sure))
    }

    @Test
    fun `sure_bilinmiyorsa_dort_saatten_ileri_konum_bastan_baslar`() {
        val dortSaat = 4L * 60L * 60L * 1000L

        assertEquals(0L, PlaybackResumePolicy.resumeStart(dortSaat + 1L, 0L))
        assertEquals(90_000L, PlaybackResumePolicy.resumeStart(90_000L, 0L))
    }

    @Test
    fun `okumada_konum_sureye_kirpilir`() {
        assertEquals(55_000L, PlaybackResumePolicy.resumeStart(55_000L, sure))
        assertEquals(0L, PlaybackResumePolicy.resumeStart(sure + 5_000L, sure), "aşan konum = bitmiş")
    }
}
