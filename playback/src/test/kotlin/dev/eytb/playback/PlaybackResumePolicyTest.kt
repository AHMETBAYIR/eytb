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

    // ---------------------------------------------------------------- hata anı (parity #10)

    /**
     * media3 `onPlayerError` sırasında `playbackState` **IDLE**'dır. Eski yol `write(..., IDLE)`
     * çağırdığı için `Skip` üretiyordu: ağ 14. dakikada kopunca çocuk yerini kaybediyordu.
     */
    @Test
    fun `hata aninda konum kaydedilir`() {
        val konum = 240_000L

        // Hatanın gördüğü durum IDLE; son sağlam durum READY'di.
        assertEquals(
            ResumeWrite.Position(konum),
            PlaybackResumePolicy.writeOnError(konum, sure, Player.STATE_IDLE),
            "hata sırasında IDLE 'oynatıcı boş' değil, 'arızadan sonra' demektir",
        )
        // Tampon boşalırken kopan ağ: aynı karar.
        assertEquals(
            ResumeWrite.Position(konum),
            PlaybackResumePolicy.writeOnError(konum, sure, Player.STATE_BUFFERING),
        )
        // 14. dakika, 20 dakikalık videoda (840 000 ms) — tolerans dışı, olağan ilerleme.
        assertEquals(
            ResumeWrite.Position(840_000L),
            PlaybackResumePolicy.writeOnError(840_000L, 1_200_000L, Player.STATE_IDLE),
        )
    }

    /** Başarısız bir hazırlama (henüz 0 ms) sahte bir 0 yazmamalı — satır silinirdi. */
    @Test
    fun `hata sonrasi konum 0 yazilmaz`() {
        assertEquals(
            ResumeWrite.Skip,
            PlaybackResumePolicy.writeOnError(0L, sure, Player.STATE_IDLE),
            "hazırlama hatası konum değil, hata üretir",
        )
        assertEquals(ResumeWrite.Skip, PlaybackResumePolicy.writeOnError(0L, sure, Player.STATE_READY))
        // Süre hiç çözülemediyse de 0 yazılmaz: "bilinmiyor" ≠ "başlangıç".
        assertEquals(ResumeWrite.Skip, PlaybackResumePolicy.writeOnError(0L, 0L, Player.STATE_IDLE))
    }

    /**
     * Hata dalı kendi kuralını yazmıyor: sonun toleransı ve bilinmeyen süre kuralı aynen
     * işliyor ([ResumeWrite.Finished] / yalnız konum).
     */
    @Test
    fun `hata kaydi devam politikasini atlamaz`() {
        // Sonun toleransı: bitmeye 1 sn kala kopan ağ "bitmiş" yazar, yoksa açılışta anında biter.
        assertEquals(
            ResumeWrite.Finished(sure),
            PlaybackResumePolicy.writeOnError(sure - 1_000L, sure, Player.STATE_IDLE),
        )
        // Süre bilinmiyor: konum yazılır, süre depodan korunur.
        assertEquals(
            ResumeWrite.Position(8_000L),
            PlaybackResumePolicy.writeOnError(8_000L, 0L, Player.STATE_IDLE),
        )
        // Süreyi aşan konum süreye kırpılır.
        assertEquals(
            ResumeWrite.Finished(sure),
            PlaybackResumePolicy.writeOnError(sure + 5_000L, sure, Player.STATE_IDLE),
        )
        // IDLE dışındaki durumlar **birebir** `write` ile aynı: hata dalı politika değil, kapı.
        for (state in listOf(Player.STATE_BUFFERING, Player.STATE_READY, Player.STATE_ENDED)) {
            assertEquals(
                PlaybackResumePolicy.write(90_000L, sure, state),
                PlaybackResumePolicy.writeOnError(90_000L, sure, state),
                "state=$state",
            )
        }
    }
}
