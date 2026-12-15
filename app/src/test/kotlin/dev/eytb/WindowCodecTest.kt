package dev.eytb

import dev.eytb.policy.TimeOfDay
import dev.eytb.policy.Window
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Pencere depo kodlaması (ADR-0029) — saf JVM. */
class WindowCodecTest {

    @Test
    fun `encode-decode turu coklu pencereyi korur`() {
        val list = listOf(
            Window(TimeOfDay(7, 0), TimeOfDay(9, 0)),
            Window(TimeOfDay(16, 30), TimeOfDay(21, 0)),
        )
        val text = WindowCodec.encode(list)
        assertEquals("07:00-09:00,16:30-21:00", text)
        assertEquals(list, WindowCodec.decode(text))
    }

    @Test
    fun `bos ya da bozuk parca atlanir, tamami bozuksa bos liste`() {
        assertTrue(WindowCodec.decode(null).isEmpty())
        assertTrue(WindowCodec.decode("").isEmpty())
        assertTrue(WindowCodec.decode("saçma,25:00-99:00").isEmpty())
        val ok = WindowCodec.decode("08:00-22:00,bozuk")
        assertEquals(1, ok.size)
        assertEquals(Window(TimeOfDay(8, 0), TimeOfDay(22, 0)), ok.single())
    }
}
