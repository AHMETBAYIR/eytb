package dev.eytb.download

import java.io.IOException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Yerel yazma hatasının **errno**'dan sınıflanması ([DownloadErrors]).
 *
 * Eski davranış `freeBytes() < reserveBytes` **tahminine** dayanıyordu: yer varken düşen bir
 * izin hatası "yer yok" diye raporlanıyordu. Artık sınıfı hata kendisi söylüyor.
 */
class DownloadErrorsTest {

    /**
     * `errno 28` = `ENOSPC`. Gerekçe metni **mevcut Türkçe satır** ("yer yok: …") olmalı:
     * arayüz ve ebeveyn ekranı aynı metni gösteriyor (`DownloadPreflight`).
     */
    @Test
    fun `yer yok hatasi errno'dan gelir`() {
        val mapped = DownloadErrors.fromWrite(IOException("write failed: errno 28"))

        assertEquals(DownloadFailure.NO_SPACE, mapped.failure)
        assertTrue(mapped.detail.contains("yer yok"), "gerekçe Türkçe olmalı: ${mapped.detail}")
        // `.part` korunur: yer açılınca kaldığı yerden sürer.
        assertTrue(mapped.failure.keepsPartial)

        // Platformun kendi mesajı da aynı sınıfa düşer (ENOSPC'nin İngilizce karşılığı).
        assertEquals(
            DownloadFailure.NO_SPACE,
            DownloadErrors.classify("No space left on device").failure,
        )
        // Kota taşması (`EDQUOT`, errno 122) kullanıcı için "yer yok"tur.
        assertEquals(DownloadFailure.NO_SPACE, DownloadErrors.classify("EDQUOT").failure)
    }

    /** `EACCES` (errno 13) **yer yok değil**: izin hatası, farklı gerekçe. */
    @Test
    fun `izin hatasi errno'dan gelir`() {
        val mapped = DownloadErrors.fromWrite(IOException("open failed: errno 13"))

        assertEquals(DownloadFailure.IO, mapped.failure)
        assertTrue(mapped.detail.contains("izin yok"), "gerekçe: ${mapped.detail}")
        assertEquals(
            DownloadFailure.IO,
            DownloadErrors.classify("Permission denied").failure,
        )
    }
}
