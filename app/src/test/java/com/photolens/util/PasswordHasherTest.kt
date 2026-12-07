package com.photolens.util

import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class PasswordHasherTest {
    @Test fun verifiesCorrectPasswordOnly() {
        val stored = PasswordHasher.hash("secret".toCharArray(), iterations = 1000)
        assertTrue(PasswordHasher.verify("secret".toCharArray(), stored))
        assertFalse(PasswordHasher.verify("Secret".toCharArray(), stored))
        assertFalse(PasswordHasher.verify("".toCharArray(), stored))
    }

    @Test fun saltIsRandom() {
        val a = PasswordHasher.hash("pw".toCharArray(), iterations = 1000)
        val b = PasswordHasher.hash("pw".toCharArray(), iterations = 1000)
        assertNotEquals(a.salt, b.salt)
        assertNotEquals(a.hash, b.hash)
    }

    @Test fun needsRehashForLegacyIterations() {
        assertTrue(PasswordHasher.needsRehash(PasswordHasher.HashedPassword("h", "s", PasswordHasher.LEGACY_ITERATIONS)))
        assertFalse(PasswordHasher.needsRehash(PasswordHasher.HashedPassword("h", "s", PasswordHasher.ITERATIONS)))
    }

    @Test fun constantTimeEqualsComparesContent() {
        assertTrue(PasswordHasher.constantTimeEquals(byteArrayOf(1, 2, 3), byteArrayOf(1, 2, 3)))
        assertFalse(PasswordHasher.constantTimeEquals(byteArrayOf(1, 2, 3), byteArrayOf(1, 2, 4)))
        assertFalse(PasswordHasher.constantTimeEquals(byteArrayOf(1, 2), byteArrayOf(1, 2, 3)))
    }

    @Test fun base64MatchesJdk() {
        for (len in 0..20) {
            val data = ByteArray(len) { (it * 37 + 11).toByte() }
            val expected = Base64.getEncoder().encodeToString(data)
            assertEquals(expected, Base64Codec.encode(data))
            assertArrayEquals(data, Base64Codec.decode(expected))
        }
    }
}
