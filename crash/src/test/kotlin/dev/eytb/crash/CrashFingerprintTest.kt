package dev.eytb.crash

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * `CrashFingerprint` kararlılığı: **aynı çökme, farklı satır numarası** → aynı kimlik.
 * (Satır numarası her kod değişikliğinde kayar; hash'e girerse dedupe/×N sayacı sürümde
 * sıfırlanır.) Kimlik yalnız sınıf + ilk uygulama karesi (dosya adı düzeyinde).
 */
class CrashFingerprintTest {

    @Test
    fun `ayni cokme farkli satir numaralariyla ayni parmak izini alir`() {
        val a = CrashFingerprint.of(
            "java.lang.IllegalStateException",
            listOf(
                "at dev.eytb.Foo.bar(Foo.kt:12)",
                "at android.os.Looper.loop(Looper.java:288)",
            ),
        )
        val b = CrashFingerprint.of(
            "java.lang.IllegalStateException",
            listOf(
                "at dev.eytb.Foo.bar(Foo.kt:3456)",
                "at android.os.Looper.loop(Looper.java:999)",
            ),
        )
        assertEquals(a, b)
    }

    @Test
    fun `ilk uygulama karesi sistem karelerinden secilir`() {
        val a = CrashFingerprint.of(
            "java.lang.RuntimeException",
            listOf(
                "at android.os.Handler.dispatchMessage(Handler.java:106)",
                "at dev.eytb.A.b(A.kt:5)",
            ),
        )
        val b = CrashFingerprint.of(
            "java.lang.RuntimeException",
            listOf("at dev.eytb.A.b(A.kt:99)"),
        )
        assertEquals(a, b)
    }

    @Test
    fun `farkli istisna sinifi ya da farkli dosya farkli parmak izi`() {
        val frames = listOf("at dev.eytb.A.b(A.kt:5)")
        assertNotEquals(
            CrashFingerprint.of("java.lang.IllegalStateException", frames),
            CrashFingerprint.of("java.lang.IllegalArgumentException", frames),
        )
        assertNotEquals(
            CrashFingerprint.of("E", frames),
            CrashFingerprint.of("E", listOf("at dev.eytb.A.c(Other.kt:5)")),
        )
    }

    @Test
    fun `uygulama karesi yoksa ilk kare kullanilir ve 8 hex hanesi doner`() {
        val id = CrashFingerprint.of("E", listOf("at javax.crypto.Cipher.doFinal(Cipher.java:1)"))
        assertTrue(Regex("^[0-9a-f]{8}$").matches(id)) { "beklenmeyen biçim: $id" }
        assertEquals(id, CrashFingerprint.of("E", listOf("at javax.crypto.Cipher.doFinal(Cipher.java:1)")))
    }
}
