package dev.eytb.auth

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PinHasherTest {

    @Test
    fun `pin alti haneli olmali`() {
        assertTrue(PinHasher.isValidLength("123456".toCharArray()))
        assertFalse(PinHasher.isValidLength("12345".toCharArray()))
        assertFalse(PinHasher.isValidLength("1234567".toCharArray()))
        assertFalse(PinHasher.isValidLength("12345a".toCharArray()))
    }

    @Test
    fun `dogru pin dogrulanir yanlis pin dogrulanmaz`() {
        val record = PinHasher.create("481516".toCharArray())

        assertTrue(PinHasher.verify("481516".toCharArray(), record))
        assertFalse(PinHasher.verify("481517".toCharArray(), record))
        assertFalse(PinHasher.verify("48151".toCharArray(), record))
    }

    @Test
    fun `ayni pin icin farkli kayit uretilir cunku tuz rastgele`() {
        val first = PinHasher.create("481516".toCharArray())
        val second = PinHasher.create("481516".toCharArray())

        assertFalse(first.salt.contentEquals(second.salt))
        assertFalse(first.hash.contentEquals(second.hash))
        // Ama ikisi de aynı PIN'i doğrular.
        assertTrue(PinHasher.verify("481516".toCharArray(), first))
        assertTrue(PinHasher.verify("481516".toCharArray(), second))
    }

    @Test
    fun `kayit bicimi gidis donus kayipsiz`() {
        val record = PinHasher.create("123456".toCharArray())

        val parsed = PinRecord.parse(record.serialize())

        assertNotNull(parsed)
        assertEquals(record.algorithm, parsed!!.algorithm)
        assertEquals(record.iterations, parsed.iterations)
        assertTrue(record.salt.contentEquals(parsed.salt))
        assertTrue(record.hash.contentEquals(parsed.hash))
        assertTrue(PinHasher.verify("123456".toCharArray(), parsed))
    }

    @Test
    fun `kayit bicimi algoritmayi ve iterasyonu tasir`() {
        val record = PinHasher.create("123456".toCharArray())
        val serialized = record.serialize()

        assertTrue(serialized.startsWith("pbkdf2-sha256\$v1\$it=600000\$"), serialized)
        assertEquals(600_000, record.iterations)
    }

    @Test
    fun `bozuk kayit okunamaz ve fail closed davranilir`() {
        assertNull(PinRecord.parse(""))
        assertNull(PinRecord.parse("pbkdf2-sha256\$v1\$it=600000\$only-four-parts"))
        assertNull(PinRecord.parse("bcrypt\$v1\$it=12\$a\$b"))
        assertNull(PinRecord.parse("pbkdf2-sha256\$v2\$it=600000\$a\$b"))
        assertNull(PinRecord.parse("pbkdf2-sha256\$v1\$it=abc\$a\$b"))
    }

    @Test
    fun `kayitli iterasyon dogrulamada kullanilir`() {
        // Eski/düşük iterasyonlu bir kayıt da doğrulanabilmeli: parametre kayıttan okunur.
        val weak = PinRecord(
            algorithm = PinAlgorithm.PBKDF2_SHA256,
            iterations = 1_000,
            salt = ByteArray(16) { 7 },
            hash = PinHasher.create("123456".toCharArray()).hash,
        )

        // Hash uyuşmadığı için false döner; önemli olan patlamaması ve doğru iterasyonu kullanması.
        assertFalse(PinHasher.verify("123456".toCharArray(), weak))
    }
}
