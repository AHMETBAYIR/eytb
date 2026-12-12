package dev.eytb.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PIN kaydında kullanılan anahtar türetme algoritması.
 *
 * Kayıt biçimi algoritmayı taşır, böylece parametreler ileride değişse bile eski kayıtlar
 * doğrulanabilir. Birincil seçim SHA-256; SHA-1 yalnızca bir cihazda SHA-256 sağlayıcısı
 * bulunmazsa diye var (ADR-0004).
 */
enum class PinAlgorithm(val id: String, val jcaName: String) {
    PBKDF2_SHA256("pbkdf2-sha256", "PBKDF2WithHmacSHA256"),
    PBKDF2_SHA1("pbkdf2-sha1", "PBKDF2WithHmacSHA1"),
    ;

    companion object {
        fun fromId(id: String): PinAlgorithm? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Doğrulanmış PIN kaydı. **Hash bir sır değildir** — düz tercihlerde saklanır (ADR-0004).
 */
class PinRecord(
    val algorithm: PinAlgorithm,
    val iterations: Int,
    val salt: ByteArray,
    val hash: ByteArray,
) {

    /** `pbkdf2-sha256$v1$it=600000$<salt-b64>$<hash-b64>` */
    fun serialize(): String = listOf(
        algorithm.id,
        FORMAT_VERSION,
        "it=$iterations",
        BASE64.encodeToString(salt),
        BASE64.encodeToString(hash),
    ).joinToString(SEPARATOR)

    companion object {
        private const val SEPARATOR = "$"
        private const val FORMAT_VERSION = "v1"

        private val BASE64: Base64.Encoder = Base64.getEncoder()
        private val BASE64_DECODER: Base64.Decoder = Base64.getDecoder()

        /** Bozuk veya tanınmayan kayıt `null` döner — çağıran fail-closed davranmalı. */
        fun parse(serialized: String): PinRecord? {
            val parts = serialized.split(SEPARATOR)
            if (parts.size != 5) return null

            val algorithm = PinAlgorithm.fromId(parts[0]) ?: return null
            if (parts[1] != FORMAT_VERSION) return null

            val iterations = parts[2].removePrefix("it=").toIntOrNull() ?: return null
            if (iterations <= 0) return null

            return runCatching {
                PinRecord(
                    algorithm = algorithm,
                    iterations = iterations,
                    salt = BASE64_DECODER.decode(parts[3]),
                    hash = BASE64_DECODER.decode(parts[4]),
                )
            }.getOrNull()
        }
    }
}

/**
 * PIN türetme ve doğrulama.
 *
 * Tehdit modeli dürüstçe: 6 haneli PIN 1.000.000 olasılık demek. Bir KDF bu uzayı
 * kurtarmaz — kurtaran şey kalıcı deneme merdiveni ([AttemptLimiter]) ve yeniden
 * kilitlenme ([RelockPolicy])'dir. Bu sınıf yalnızca *kayıt biçimini* ve *karşılaştırmayı*
 * doğru yapar.
 */
object PinHasher {

    const val ITERATIONS = 600_000
    private const val SALT_BYTES = 16
    private const val HASH_BYTES = 32

    private val random = SecureRandom()

    /** Yeni kayıt: taze tuz, güncel parametreler. */
    fun create(pin: CharArray): PinRecord {
        val algorithm = preferredAlgorithm()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val hash = derive(pin, salt, ITERATIONS, HASH_BYTES, algorithm)
        return PinRecord(algorithm, ITERATIONS, salt, hash)
    }

    /** Sabit zamanlı karşılaştırma; erken çıkış yok. */
    fun verify(pin: CharArray, record: PinRecord): Boolean {
        val candidate = derive(pin, record.salt, record.iterations, record.hash.size, record.algorithm)
        return MessageDigest.isEqual(candidate, record.hash)
    }

    private fun derive(
        pin: CharArray,
        salt: ByteArray,
        iterations: Int,
        lengthBytes: Int,
        algorithm: PinAlgorithm,
    ): ByteArray {
        val spec = PBEKeySpec(pin, salt, iterations, lengthBytes * 8)
        return try {
            SecretKeyFactory.getInstance(algorithm.jcaName).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun preferredAlgorithm(): PinAlgorithm =
        if (runCatching { SecretKeyFactory.getInstance(PinAlgorithm.PBKDF2_SHA256.jcaName) }.isSuccess) {
            PinAlgorithm.PBKDF2_SHA256
        } else {
            PinAlgorithm.PBKDF2_SHA1
        }

    /** PIN uzunluğu: 6 hane (ADR-0004). 4 hane 10.000 olasılık demekti. */
    const val PIN_LENGTH = 6

    fun isValidLength(pin: CharArray): Boolean = pin.size == PIN_LENGTH && pin.all { it in '0'..'9' }
}
