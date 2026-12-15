package dev.eytb.playback

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** HLS → progressive düşüş kararı (ADR-0017): yedek varsa ve aynı nesilde bir kez. */
class StreamFallbackPolicyTest {

    @Test
    fun `yedek kaynak varsa ayni nesilde ilk hatada dusulur`() {
        assertTrue(
            StreamFallbackPolicy.shouldFallbackToProgressive(
                hasFallbackSource = true,
                generation = 3,
                usedGeneration = null,
            ),
        )
    }

    @Test
    fun `yedek yoksa dusulmez - hata karti gosterilir`() {
        assertFalse(
            StreamFallbackPolicy.shouldFallbackToProgressive(
                hasFallbackSource = false,
                generation = 3,
                usedGeneration = null,
            ),
        )
    }

    @Test
    fun `ayni nesilde ikinci kez dusulmez - dongu yok`() {
        assertFalse(
            StreamFallbackPolicy.shouldFallbackToProgressive(
                hasFallbackSource = true,
                generation = 3,
                usedGeneration = 3,
            ),
        )
    }

    @Test
    fun `yeni nesil yeni dusus hakki verir`() {
        assertTrue(
            StreamFallbackPolicy.shouldFallbackToProgressive(
                hasFallbackSource = true,
                generation = 4,
                usedGeneration = 3,
            ),
        )
    }
}
