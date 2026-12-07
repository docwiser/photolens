package com.photolens.data.local

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Encrypts vault photos at rest with AES-256-GCM. The key lives in the Android Keystore
 * (hardware-backed where available) and never leaves it.
 *
 * File format: "PLV1" magic (4 bytes) | IV length (1 byte) | IV | ciphertext + GCM tag.
 */
@Singleton
class VaultCrypto @Inject constructor() {

    private val keyStore: KeyStore by lazy { KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) } }

    @Synchronized
    private fun key(): SecretKey {
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    /** Encrypts [input] into [dest]. Returns the number of plaintext bytes written. */
    fun encrypt(input: InputStream, dest: File): Long {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        var total = 0L
        dest.outputStream().buffered().use { raw ->
            raw.write(MAGIC)
            raw.write(cipher.iv.size)
            raw.write(cipher.iv)
            CipherOutputStream(raw, cipher).use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    total += read
                }
            }
        }
        return total
    }

    /** Opens a decrypting stream. Throws [java.io.IOException] if the file is not a vault file. */
    fun openDecrypted(file: File): InputStream {
        val raw = DataInputStream(file.inputStream().buffered())
        try {
            val magic = ByteArray(MAGIC.size).also { raw.readFully(it) }
            if (!magic.contentEquals(MAGIC)) throw java.io.IOException("Not a PhotoLens vault file")
            val iv = ByteArray(raw.readUnsignedByte()).also { raw.readFully(it) }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
            return CipherInputStream(raw, cipher)
        } catch (e: Exception) {
            raw.close()
            throw e
        }
    }

    fun decryptTo(file: File, out: OutputStream) = openDecrypted(file).use { it.copyTo(out) }

    fun isVaultFile(file: File): Boolean = try {
        file.inputStream().use { s ->
            val head = ByteArray(MAGIC.size)
            s.read(head) == MAGIC.size && head.contentEquals(MAGIC)
        }
    } catch (_: Exception) { false }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "photolens_vault_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private val MAGIC = "PLV1".toByteArray()
        const val EXTENSION = ".plv"
    }
}
