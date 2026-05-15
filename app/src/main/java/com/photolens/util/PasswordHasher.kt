package com.photolens.util

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Minimal secure password hashing for the PhotoLens Vault.
 *
 * We use SHA-256 + a 16-byte random salt stored alongside the hash.
 * The salt and hash are each Base64-encoded and stored separately in
 * DataStore. The plaintext password is NEVER stored.
 *
 * This is not bcrypt, but it is:
 *   - Salted (prevents rainbow table attacks)
 *   - One-way (cannot be reversed)
 *   - Good enough for a local vault pin on a sandboxed Android app
 *
 * For future iterations, consider using Argon2 via a JNI binding if
 * the performance budget allows.
 */
object PasswordHasher {

    private const val ALGORITHM = "SHA-256"
    private const val SALT_LENGTH_BYTES = 16
    private const val ITERATIONS = 10_000

    data class HashedPassword(
        val hash: String,   // Base64-encoded SHA-256 digest
        val salt: String    // Base64-encoded random salt
    )

    /**
     * Hash a plaintext password. Returns a [HashedPassword] containing
     * the Base64 hash and the Base64 salt to be stored separately.
     *
     * Call on a background thread — the iteration loop takes ~5ms on
     * modern hardware but can be slower on low-end devices.
     */
    fun hash(plaintext: String): HashedPassword {
        val saltBytes = ByteArray(SALT_LENGTH_BYTES).also { SecureRandom().nextBytes(it) }
        val hashBytes = digest(plaintext, saltBytes)
        return HashedPassword(
            hash = Base64.encodeToString(hashBytes, Base64.NO_WRAP),
            salt = Base64.encodeToString(saltBytes, Base64.NO_WRAP)
        )
    }

    /**
     * Verify a plaintext password against a stored [HashedPassword].
     * Returns true if the password matches.
     */
    fun verify(plaintext: String, stored: HashedPassword): Boolean {
        val saltBytes = Base64.decode(stored.salt, Base64.NO_WRAP)
        val candidateHash = digest(plaintext, saltBytes)
        val storedHash = Base64.decode(stored.hash, Base64.NO_WRAP)
        // Constant-time comparison to prevent timing attacks.
        return constantTimeEquals(candidateHash, storedHash)
    }

    private fun digest(plaintext: String, salt: ByteArray): ByteArray {
        val md = MessageDigest.getInstance(ALGORITHM)
        // Stretch the hash with repeated iterations to slow brute-force.
        var result = (plaintext.toByteArray(Charsets.UTF_8) + salt)
        repeat(ITERATIONS) {
            md.reset()
            result = md.digest(result)
        }
        return result
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }
}
