/*
 * Kaynak: LibreTube (GPL-3.0), services/AbstractPlayerService.kt (`SET_RESOLUTION`, satır
 * 173-180) ve ui/views/CustomExoPlayerView.kt (`onQualityClicked`, satır 1015-1044).
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.playback

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Kalite değişimi **konumu korur** — mantık testi.
 *
 * Cihazda tap'le doğrulanabilir ama *kanıt* olmaz: "video 12. dakikadaydı, hâlâ 12. dakikada"
 * cümlesi ekran görüntüsünden okunamaz. Kural bu yüzden saf fonksiyon olarak yazıldı ve
 * burada pinlendi.
 */
class QualitySwitchTest {

    @Test
    fun `kalite degisiminde konum aynen gonderilir`() {
        // 12. dakika: yeniden hazırlama 0'dan başlarsa kullanıcı videonun başına düşer.
        assertEquals(720_000L, QualitySwitch.startPositionMs(720_000L))
        assertEquals(0L, QualitySwitch.startPositionMs(0L))
    }

    @Test
    fun `anlamsiz konum sifira cekilir`() {
        // Negatif değer servis tarafında `START_FROM_RESUME` ile karışırdı (aşağıdaki test):
        // o zaman kalite değişimi "devam işaretinden başla" diye yorumlanır ve konum,
        // saniyeler önce yazılmış eski işarete sıçrardı.
        assertEquals(0L, QualitySwitch.startPositionMs(-1L))
        assertEquals(0L, QualitySwitch.startPositionMs(Long.MIN_VALUE))
    }

    @Test
    fun `acik konum devam isaretinden once gelir`() {
        // Kalite değişimi: istek 720000, devam işareti 5000 → 720000 kazanır. Bu satır
        // olmadan "kalite değiştirdim, video 5. saniyeye döndü" hatası geri gelir.
        assertEquals(720_000L, QualitySwitch.effectiveStartMs(requestedMs = 720_000L, resumeMs = 5_000L))
    }

    @Test
    fun `konum verilmezse devam isareti kullanilir`() {
        assertEquals(5_000L, QualitySwitch.effectiveStartMs(requestedMs = -1L, resumeMs = 5_000L))
        // Negatif bir "devam" değeri (yazılmamış kayıt) 0'a çekilir: `seekTo(-1)` yok.
        assertEquals(0L, QualitySwitch.effectiveStartMs(requestedMs = -1L, resumeMs = -1L))
    }

    @Test
    fun `konum sifir ile konum yok ayri sey`() {
        // Videonun başı (0) **açık** bir konumdur: devam işareti 5. saniyeyi gösterse bile
        // 0'dan başlanır. `>= 0` karşılaştırması bu yüzden `> 0` değil.
        assertEquals(0L, QualitySwitch.effectiveStartMs(requestedMs = 0L, resumeMs = 5_000L))
    }
}
