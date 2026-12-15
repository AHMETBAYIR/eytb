package dev.eytb.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LogRefTest {

    @Test
    fun `ayni kimlik ayni etiketi verir`() {
        assertEquals(LogRef.of("jNQXAC9IVRw"), LogRef.of("jNQXAC9IVRw"))
        assertEquals(LogRef.of("UC_x5XG1OV2P6uZZ5FSM9Ttw"), LogRef.of("UC_x5XG1OV2P6uZZ5FSM9Ttw"))
    }

    @Test
    fun `farkli kimlikler farkli etiket verir`() {
        assertNotEquals(LogRef.of("jNQXAC9IVRw"), LogRef.of("8qQW4LTWgtc"))
        assertNotEquals(LogRef.of("jNQXAC9IVRw"), LogRef.of("jNQXAC9IVRx"))
    }

    @Test
    fun `etiket bicimi kisa ve sabittir`() {
        val tag = LogRef.of("jNQXAC9IVRw")
        assertTrue(tag.matches(Regex("v:[0-9a-f]{8}")), "beklenen v:<8 hex>, gelen: $tag")
    }

    @Test
    fun `etiket ham kimligi icermez`() {
        val id = "UC_x5XG1OV2P6uZZ5FSM9Ttw"
        val tag = LogRef.of(id)
        assertFalse(tag.contains(id), tag)
        assertFalse(tag.contains("UC_x5XG1"), tag)
    }

    @Test
    fun `redact adresi imzayi ve ham video kimligini gizler`() {
        val raw = "streams() düştü: https://rr1.googlevideo.com/videoplayback?expire=1&sig=SECRET jNQXAC9IVRw: ses akışı yok"
        val clean = LogRef.redact(raw)

        assertFalse(clean.contains("https://"), clean)
        assertFalse(clean.contains("SECRET"), clean)
        assertFalse(clean.contains("sig="), clean)
        assertFalse(clean.contains("jNQXAC9IVRw"), clean)
        assertTrue(clean.contains("ses akışı yok"), clean)
    }

    @Test
    fun `redact kanal kimligini de gizler`() {
        val clean = LogRef.redact("kanal UC_x5XG1OV2P6uZZ5FSM9Ttw tazelenemedi")

        assertFalse(clean.contains("UC_x5XG1OV2P6uZZ5FSM9Ttw"), clean)
        assertTrue(clean.contains("tazelenemedi"), clean)
    }

    @Test
    fun `redact semasiz imzali parametreyi de gizler`() {
        val clean = LogRef.redact("/videoplayback?itag=22&sig=SECRET&expire=99")

        assertFalse(clean.contains("sig="), clean)
        assertFalse(clean.contains("expire="), clean)
        assertFalse(clean.contains("SECRET"), clean)
    }
}
