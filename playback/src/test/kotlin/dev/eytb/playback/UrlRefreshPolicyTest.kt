package dev.eytb.playback

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Süresi dolmuş akış adresi yenileme kararı (ADR-0016): yalnız HTTP 403/404/410, canlı
 * değil ve aynı hazırlama neslinde ilk kez. Döngü yok — bir nesilde bir yenileme.
 */
class UrlRefreshPolicyTest {

    @Test
    fun `403, 404, 410 yenilenir`() {
        for (status in listOf(403, 404, 410)) {
            assertTrue(
                UrlRefreshPolicy.shouldRefresh(status, isLive = false, generation = 7, refreshedGeneration = null),
                "HTTP $status yenilenmeliydi",
            )
        }
    }

    @Test
    fun `5xx, ag yoklugu ve bilinmeyen durum yenilenmez - kart gosterilir`() {
        for (status in listOf(null, 0, 408, 429, 500, 502, 503)) {
            assertFalse(
                UrlRefreshPolicy.shouldRefresh(status, isLive = false, generation = 7, refreshedGeneration = null),
                "HTTP $status yenilenmemeliydi",
            )
        }
    }

    @Test
    fun `canli yayinda yenileme yok`() {
        assertFalse(
            UrlRefreshPolicy.shouldRefresh(403, isLive = true, generation = 7, refreshedGeneration = null),
        )
    }

    @Test
    fun `ayni hazirlama neslinde ikinci kez yenilenmez - dongu yok`() {
        assertFalse(
            UrlRefreshPolicy.shouldRefresh(403, isLive = false, generation = 7, refreshedGeneration = 7),
        )
        // Yeni hazırlama (yeni nesil) yeni bir yenileme hakkı verir.
        assertTrue(
            UrlRefreshPolicy.shouldRefresh(403, isLive = false, generation = 8, refreshedGeneration = 7),
        )
    }

    @Test
    fun `expired kume yalniz 403 404 410`() {
        assertTrue(UrlRefreshPolicy.EXPIRED_HTTP == setOf(403, 404, 410))
    }
}
