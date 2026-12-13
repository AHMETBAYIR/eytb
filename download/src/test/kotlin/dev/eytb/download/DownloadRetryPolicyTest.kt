package dev.eytb.download

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Retry politikası — **hangi** hatada, **kaç** kez.
 *
 * İki iddia: (1) geçici hata sınırlı sayıda yeniden denenir (upstream: 3), (2) kararlar/
 * kalıcı hatalar **hiç** denenmez — özellikle izin geri alma (`CANCELLED` burada kullanıcı
 * iptali olarak da geliyor) yeniden denemek, kapıyı atlamaya çalışmak olurdu (ADR-0001).
 */
class DownloadRetryPolicyTest {

    @Test
    fun `ag hatasi uc kez denenir sonra vazgecilir`() {
        assertEquals(
            DownloadRetryPolicy.Decision.Retry(1_000L),
            DownloadRetryPolicy.decide(DownloadFailure.NETWORK, attempts = 1),
        )
        assertEquals(
            DownloadRetryPolicy.Decision.Retry(3_000L),
            DownloadRetryPolicy.decide(DownloadFailure.NETWORK, attempts = 2),
        )
        assertEquals(
            DownloadRetryPolicy.Decision.GiveUp,
            DownloadRetryPolicy.decide(DownloadFailure.NETWORK, attempts = DownloadRetryPolicy.MAX_ATTEMPTS),
        )
    }

    @Test
    fun `gecici sunucu hatasi yeniden denenir`() {
        assertEquals(
            DownloadRetryPolicy.Decision.Retry(1_000L),
            DownloadRetryPolicy.decide(DownloadFailure.HTTP_TRANSIENT, attempts = 1),
        )
        assertTrue(DownloadRetryPolicy.isTransient(DownloadFailure.HTTP_TRANSIENT))
    }

    @Test
    fun `kalici hatalar yeniden denenmez`() {
        listOf(
            DownloadFailure.HTTP_PERMANENT,
            DownloadFailure.CONTAINER,
            DownloadFailure.IO,
        ).forEach { failure ->
            assertEquals(
                DownloadRetryPolicy.Decision.GiveUp,
                DownloadRetryPolicy.decide(failure, attempts = 1),
                "$failure kalıcı: ilk denemede vazgeçilmeli",
            )
            assertFalse(DownloadRetryPolicy.isTransient(failure))
        }
    }

    @Test
    fun `yer yok ve iptal yeniden denenmez`() {
        // Yer açmak kullanıcının işi; iptal bir karar. `.part` ikisinde de korunuyor,
        // yani "Yeniden dene" yine de kaldığı yerden sürer.
        assertEquals(
            DownloadRetryPolicy.Decision.GiveUp,
            DownloadRetryPolicy.decide(DownloadFailure.NO_SPACE, attempts = 1),
        )
        assertEquals(
            DownloadRetryPolicy.Decision.GiveUp,
            DownloadRetryPolicy.decide(DownloadFailure.CANCELLED, attempts = 1),
        )
        assertFalse(DownloadRetryPolicy.isTransient(DownloadFailure.NO_SPACE))
        assertFalse(DownloadRetryPolicy.isTransient(DownloadFailure.CANCELLED))
    }

    @Test
    fun `yer yok yarim dosyayi silmez`() {
        // Parite planı P4: `NO_SPACE` artık `.part` silmiyor — 300 MB indirdikten sonra
        // "disk doldu" demek ve indirileni de atmak, veri + bant kaybının ta kendisiydi.
        assertTrue(DownloadFailure.NO_SPACE.keepsPartial)
        assertTrue(DownloadFailure.CANCELLED.keepsPartial)
        assertFalse(DownloadFailure.HTTP_PERMANENT.keepsPartial)
        assertFalse(DownloadFailure.CONTAINER.keepsPartial)
    }
}
