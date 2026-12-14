/*
 * eytb kendi kodu (test). Ayrıntı: docs/ATTRIBUTION.md — eytb GPL-3.0.
 */
package dev.eytb

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * `GLOSSARY.md` kararı: yarıda kalan videoların şeridinin **UI etiketi** "Kaldığın
 * yerden"dir; kavramın adı **yarıda kalan**. "Tekrar izle" sözlükte o kavramın başlığı
 * olarak geçiyor ama bitmiş bir videoyu yeniden izlemeyi anlatır — şerit başlığı olarak
 * kullanılınca ekranda yanlış şeyi söylüyordu (cihazda görüldü 2026-12-14: feed'in üstünde
 * "Tekrar izle" yazıyordu).
 *
 * Etiket **tek yerde**: [CONTINUE_WATCHING_TITLE]. Feed'de ikinci bir "yeniden izle" satırı
 * yok (tek şerit `ContinueWatchingShelf`); böyle bir satır eklenirse "Tekrar izle" adını o
 * taşır, bu şerit adını değiştirmez — iki kavram birleştirilmez.
 */
class ContinueWatchingShelfTest {

    @Test
    fun `yarida kalan seridi kaldigin yerden yazar`() {
        assertEquals("Kaldığın yerden", CONTINUE_WATCHING_TITLE)
        assertNotEquals(
            "Tekrar izle",
            CONTINUE_WATCHING_TITLE,
            "sözlük 'Tekrar izle'yi bu şeridin etiketi saymıyor (o terim bitmiş videoyu yeniden izlemek)",
        )
    }
}
