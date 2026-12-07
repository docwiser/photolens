package com.photolens.util

import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Vault password hashing: PBKDF2-HMAC-SHA256 with a 16-byte random salt.
 * Only the hash, salt and iteration count are stored; never the password.
 */
object PasswordHasher {

    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val SALT_LENGTH_BYTES = 16
    /** OWASP (2023) recommendation for PBKDF2-HMAC-SHA256. */
    const val ITERATIONS = 600_000
    /** Iteration count used by versions before 1.3.0, which stored no count. */
    const val LEGACY_ITERATIONS = 10_000
    private const val KEY_LENGTH_BITS = 256

    data class HashedPassword(
        val hash: String,   // Base64-encoded PBKDF2 digest
        val salt: String,   // Base64-encoded random salt
        val iterations: Int = ITERATIONS
    )

    /** Hash a password. Slow by design (hundreds of ms): call off the main thread. */
    fun hash(plaintext: CharArray, iterations: Int = ITERATIONS): HashedPassword {
        val saltBytes = ByteArray(SALT_LENGTH_BYTES).also { SecureRandom().nextBytes(it) }
        val hashBytes = digest(plaintext, saltBytes, iterations)
        return HashedPassword(Base64Codec.encode(hashBytes), Base64Codec.encode(saltBytes), iterations)
    }

    /** Verify a password against a stored hash in constant time. */
    fun verify(plaintext: CharArray, stored: HashedPassword): Boolean {
        val saltBytes = Base64Codec.decode(stored.salt)
        val candidate = digest(plaintext, saltBytes, stored.iterations)
        return constantTimeEquals(candidate, Base64Codec.decode(stored.hash))
    }

    /** True if [stored] should be re-hashed with the current iteration count after a successful verify. */
    fun needsRehash(stored: HashedPassword): Boolean = stored.iterations < ITERATIONS

    private fun digest(plaintext: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(plaintext, salt, iterations, KEY_LENGTH_BITS)
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    internal fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }
}

/** Minimal RFC 4648 Base64 (no wrapping) that works on every API level and in JVM unit tests. */
internal object Base64Codec {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun encode(data: ByteArray): String {
        val sb = StringBuilder((data.size + 2) / 3 * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val b1 = if (i + 1 < data.size) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < data.size) data[i + 2].toInt() and 0xFF else 0
            sb.append(ALPHABET[b0 shr 2])
            sb.append(ALPHABET[((b0 and 0x03) shl 4) or (b1 shr 4)])
            sb.append(if (i + 1 < data.size) ALPHABET[((b1 and 0x0F) shl 2) or (b2 shr 6)] else '=')
            sb.append(if (i + 2 < data.size) ALPHABET[b2 and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    fun decode(text: String): ByteArray {
        val clean = text.trim().trimEnd('=')
        val out = java.io.ByteArrayOutputStream(clean.length * 3 / 4)
        var buffer = 0
        var bits = 0
        for (c in clean) {
            val v = ALPHABET.indexOf(c)
            require(v >= 0) { "Invalid Base64 character" }
            buffer = (buffer shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }
}
