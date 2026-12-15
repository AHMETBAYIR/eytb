package dev.eytb.data

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Extractor'ın "oturum aç" mesajı ayrımı (saha raporu: LOGIN_REQUIRED). */
class SignInRequiredTest {

    @Test
    fun `LOGIN_REQUIRED mesaji oturum dogrulamasi sayilir`() {
        assertTrue(isSignInRequired("Got error LOGIN_REQUIRED: \"Please sign in\""))
    }

    @Test
    fun `baska icerik yoklugu mesaji oturum degildir`() {
        assertFalse(isSignInRequired("This video is unavailable"))
        assertFalse(isSignInRequired(null))
    }
}
